#!/usr/bin/env bash
# Runs apicheck over every module's compiled classes (build first). Used by CI; run.ps1 is the Windows twin.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
min_sdk=29
bt="$(ls -d "$sdk"/build-tools/*/ | sort -V | tail -1)"
platform=""
for d in $(ls -d "$sdk"/platforms/*/ | sort -V); do
  [ -f "$d/data/api-versions.xml" ] && platform="$d"
done
mkdir -p "$root/build"
java -cp "${bt}lib/d8.jar" com.android.tools.r8.BackportedMethodList --min-api "$min_sdk" > "$root/build/backports-$min_sdk.txt"
dirs=()
for d in "$root"/core/*/build/classes/kotlin/main \
         "$root"/app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes \
         "$root"/core/*/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes; do
  [ -d "$d" ] && dirs+=("$d")
done
python3 "$root/tools/apicheck/apicheck.py" --api-xml "${platform}data/api-versions.xml" --min-sdk "$min_sdk" \
  --backports "$root/build/backports-$min_sdk.txt" --allow "$root/tools/apicheck/allow.txt" "${dirs[@]}"
