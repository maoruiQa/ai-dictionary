"""Find JDK/Android API calls in compiled classes that don't exist on the app's minSdk.

The core/* modules are plain Kotlin/JVM modules compiled against the JDK, so Android lint's NewApi
check never sees them: a call like ByteArrayOutputStream.toString(Charset) (API 33) compiles fine and
crashes on Android 10-12 with NoSuchMethodError. This script reads every class file's constant pool,
resolves each method/field reference against the SDK's api-versions.xml (walking superclasses and
interfaces), and reports references that need a higher API level, minus the methods D8 backports.

    java -cp %SDK%\\build-tools\\36.0.0\\lib\\d8.jar com.android.tools.r8.BackportedMethodList --min-api 29 > backports.txt
    python apicheck.py --api-xml %SDK%\\platforms\\android-37.2\\data\\api-versions.xml --min-sdk 29 \\
        --backports backports.txt core\\dict\\build\\classes\\kotlin\\main app\\build\\tmp\\kotlin-classes\\debug ...

Exit code 1 if anything is found.
"""
import argparse
import os
import struct
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

CHECKED_PREFIXES = ("java/", "javax/", "android/", "org/json/", "org/xml/", "org/w3c/", "dalvik/")
# invokedynamic bootstraps that D8 rewrites away (lambdas, string concatenation, records)
DESUGARED = {"java/lang/invoke/LambdaMetafactory", "java/lang/invoke/StringConcatFactory", "java/lang/runtime/ObjectMethods"}


class Api:
    def __init__(self, path):
        self.classes = {}  # name -> dict(since, supers, members{sig: since})
        for _, el in ET.iterparse(path, events=("end",)):
            if el.tag != "class":
                continue
            since = float(el.get("since", "1"))
            supers = [c.get("name") for c in el if c.tag in ("extends", "implements")]
            members = {}
            for c in el:
                if c.tag in ("method", "field") and not c.get("removed"):
                    members[c.get("name")] = float(c.get("since", str(since)))
            self.classes[el.get("name")] = {"since": since, "supers": supers, "members": members}
            el.clear()

    def resolve(self, owner, sig, seen=None):
        """API level at which owner.sig becomes available, or None if not found."""
        seen = seen if seen is not None else set()
        if owner in seen:
            return None
        seen.add(owner)
        c = self.classes.get(owner)
        if c is None:
            return None
        if sig in c["members"]:
            return max(c["since"], c["members"][sig])
        best = None
        for s in c["supers"]:
            r = self.resolve(s, sig, seen)
            if r is not None:
                best = r if best is None else min(best, r)
        return None if best is None else max(c["since"], best)


def refs(path):
    """Yield (kind, owner, name, descriptor) for every member reference in a class file."""
    with open(path, "rb") as f:
        data = f.read()
    if data[:4] != b"\xca\xfe\xba\xbe":
        return
    count = struct.unpack(">H", data[8:10])[0]
    pool = [None] * count
    i, off = 1, 10
    while i < count:
        tag = data[off]
        if tag == 1:
            n = struct.unpack(">H", data[off + 1:off + 3])[0]
            pool[i] = ("utf8", data[off + 3:off + 3 + n].decode("utf-8", "replace"))
            off += 3 + n
        elif tag in (3, 4):
            off += 5
        elif tag in (5, 6):
            off += 9
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            pool[i] = (tag, struct.unpack(">H", data[off + 1:off + 3])[0])
            off += 3
        elif tag in (9, 10, 11, 12, 17, 18):
            pool[i] = (tag,) + struct.unpack(">HH", data[off + 1:off + 5])
            off += 5
        elif tag == 15:
            off += 4
        else:
            raise ValueError(f"{path}: bad constant pool tag {tag}")
        i += 1

    def utf(k):
        return pool[k][1]

    for e in pool:
        if e and e[0] in (9, 10, 11):
            owner = utf(pool[e[1]][1])
            nt = pool[e[2]]
            yield ("field" if e[0] == 9 else "method", owner, utf(nt[1]), utf(nt[2]))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--api-xml", required=True)
    ap.add_argument("--min-sdk", type=int, required=True)
    ap.add_argument("--backports")
    ap.add_argument("--allow", help="file of reviewed owner#member entries (SDK_INT-guarded uses)")
    ap.add_argument("dirs", nargs="+")
    a = ap.parse_args()

    api = Api(a.api_xml)
    backported = set()
    if a.backports:
        raw = open(a.backports, "rb").read()  # PowerShell's ">" writes UTF-16
        text = raw.decode("utf-16") if raw[:2] in (b"\xff\xfe", b"\xfe\xff") else raw.decode("utf-8-sig")
        for line in text.splitlines():
            line = line.strip()
            if "#" in line:
                owner, rest = line.split("#", 1)
                backported.add((owner, rest))
    allowed = set()
    if a.allow:
        for line in open(a.allow, encoding="utf-8"):
            line = line.split("#", 2)
            if len(line) >= 2 and line[0].strip() and not line[0].lstrip().startswith("#"):
                allowed.add((line[0].strip(), line[1].split()[0]))
    problems = defaultdict(set)
    scanned = 0
    for d in a.dirs:
        for root, _, files in os.walk(d):
            for fn in files:
                if not fn.endswith(".class"):
                    continue
                p = os.path.join(root, fn)
                scanned += 1
                for kind, owner, name, desc in refs(p):
                    if owner.startswith("[") or owner in DESUGARED or not owner.startswith(CHECKED_PREFIXES):
                        continue
                    sig = name + desc if kind == "method" else name
                    if (owner, name + desc) in backported or (owner, sig) in allowed:
                        continue
                    if owner not in api.classes:
                        problems[(owner, sig, "class not in Android SDK")].add(os.path.relpath(p, d))
                        continue
                    since = api.resolve(owner, sig)
                    if since is None:
                        if kind == "field":  # fields are listed without descriptors; inherited constants etc.
                            continue
                        problems[(owner, sig, "not in Android SDK")].add(os.path.relpath(p, d))
                    elif since > a.min_sdk:
                        problems[(owner, sig, f"API {since:g}")].add(os.path.relpath(p, d))
    for (owner, sig, why), users in sorted(problems.items()):
        print(f"{why:28s} {owner.replace('/', '.')}#{sig}")
        for u in sorted(users)[:5]:
            print(f"{'':30s}used in {u}")
    print(f"scanned {scanned} classes; {len(problems)} problem reference(s) for minSdk {a.min_sdk}")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
