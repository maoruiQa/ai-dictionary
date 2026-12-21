#!/usr/bin/env bash
# 检查 APK 里所有 arm64-v8a / x86_64 原生库是否满足 Android 15+ 的 16KB 页对齐要求。
# 用法: scripts/check_16kb.sh app/build/outputs/apk/debug/app-debug.apk
set -euo pipefail
APK="$1"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
"$BT/zipalign" -c -P 16 -v 4 "$APK" > /dev/null && echo "zipalign: 16KB OK"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
unzip -q "$APK" 'lib/*' -d "$TMP" 2>/dev/null || { echo "no native libs"; exit 0; }
READELF=$(ls "$SDK"/ndk/*/toolchains/llvm/prebuilt/*/bin/llvm-readelf 2>/dev/null | sort -V | tail -1)
fail=0
for so in "$TMP"/lib/arm64-v8a/*.so "$TMP"/lib/x86_64/*.so; do
  [ -e "$so" ] || continue
  # 所有 LOAD 段的对齐必须 >= 2**14
  bad=$("$READELF" -lW "$so" | awk '$1=="LOAD" { if (strtonum($NF) < 16384) print $NF }')
  if [ -n "$bad" ]; then echo "NOT 16KB aligned: ${so#$TMP/} ($bad)"; fail=1; fi
done
[ $fail -eq 0 ] && echo "ELF LOAD segments: all 16KB aligned"
exit $fail
