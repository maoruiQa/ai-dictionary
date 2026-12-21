"""Static file server for E2E tests, like `python -m http.server` but with HTTP Range (206) support,
so the app's resume path behaves as it does against GitHub Releases / Hugging Face / ModelScope.

    python serve.py --dir ..\\packbuilder\\out --bind 127.0.0.1 --port 8765

The emulator reaches it at http://10.0.2.2:8765/.

With --flat, every request is answered with the file of the same *basename*, so the server can act as a
download mirror template such as http://10.0.2.2:8765/{url} (the app appends the full GitHub URL).
"""
import argparse
import os
import re
import shutil
import urllib.parse
from functools import partial
from http import HTTPStatus
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

RANGE = re.compile(r"bytes=(\d*)-(\d*)$")


class RangeHandler(SimpleHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    flat = False

    def translate_path(self, path):
        if self.flat:
            name = os.path.basename(urllib.parse.unquote(urllib.parse.urlsplit(path).path.rstrip("/")))
            return os.path.join(self.directory, name) if name else self.directory
        return super().translate_path(path)

    def send_head(self):
        self._range = None
        header = self.headers.get("Range")
        path = self.translate_path(self.path)
        if not header or os.path.isdir(path):
            return super().send_head()
        m = RANGE.match(header.strip())
        if not m or not os.path.isfile(path):
            return super().send_head()
        size = os.path.getsize(path)
        first, last = m.group(1), m.group(2)
        if first == "":  # suffix range: last N bytes
            n = int(last or 0)
            start, end = max(0, size - n), size - 1
        else:
            start = int(first)
            end = min(int(last), size - 1) if last else size - 1
        if start >= size or start > end:
            self.send_response(HTTPStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
            self.send_header("Content-Range", f"bytes */{size}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return None
        f = open(path, "rb")
        f.seek(start)
        self._range = end - start + 1
        self.send_response(HTTPStatus.PARTIAL_CONTENT)
        self.send_header("Content-Type", self.guess_type(path))
        self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.send_header("Content-Length", str(self._range))
        self.end_headers()
        return f

    def end_headers(self):
        self.send_header("Accept-Ranges", "bytes")
        super().end_headers()

    def copyfile(self, source, outputfile):
        n = getattr(self, "_range", None)
        if n is None:
            return shutil.copyfileobj(source, outputfile)
        while n > 0:
            buf = source.read(min(1 << 16, n))
            if not buf:
                break
            outputfile.write(buf)
            n -= len(buf)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=".")
    ap.add_argument("--bind", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--flat", action="store_true", help="serve files by basename (mirror-template mode)")
    a = ap.parse_args()
    RangeHandler.flat = a.flat
    handler = partial(RangeHandler, directory=os.path.abspath(a.dir))
    with ThreadingHTTPServer((a.bind, a.port), handler) as httpd:
        print(f"serving {os.path.abspath(a.dir)} on http://{a.bind}:{a.port}/ (Range supported)", flush=True)
        httpd.serve_forever()


if __name__ == "__main__":
    main()
