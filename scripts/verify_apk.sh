#!/usr/bin/env bash
# Checks that a built APK really carries the voices it claims to carry.
# Used by .github/workflows/build.yml; run it locally after a build:
#   LEAN=0 bash scripts/verify_apk.sh app/build/outputs/apk/release/app-release.apk
set -uo pipefail

APK="${1:-app/build/outputs/apk/release/app-release.apk}"
LEAN="${LEAN:-0}"
E=0
say()  { echo "$*"; }
ok()   { echo "✓ $*"; }
bad()  { echo "✗ $*"; E=1; }

[ -f "$APK" ] || { echo "missing $APK"; exit 1; }
say "APK size: $(stat -c %s "$APK") bytes (lean=$LEAN)"
LIST=$(unzip -l "$APK")
chk() { grep -qE "$1" <<< "$LIST" && ok "$2" || bad "MISSING: $2"; }

chk ' assets/tts/libmap\.tsv$'            'lib manifest (lang/relpath/lib)'
chk ' lib/arm64-v8a/libonnxruntime\.so$'  'ONNX Runtime (arm64)'

libs=$(grep -cE ' lib/arm64-v8a/libv[0-9]{4}\.so$' <<< "$LIST" || true)
want=$(grep -c . app/src/main/assets/tts/libmap.tsv 2>/dev/null || echo 0)
say "model libs in APK: $libs (manifest: $want)"
if [ "$LEAN" = "1" ]; then
  [ "$libs" -gt 500 ] || bad "only $libs model libs — jniLibs packaging failed"
else
  [ "$libs" -gt 1000 ] || bad "only $libs model libs — jniLibs packaging failed"
fi

# languages present in the manifest
for lang in bn en hi; do
  n=$(grep -c "^$lang	" app/src/main/assets/tts/libmap.tsv 2>/dev/null || echo 0)
  [ "$n" -gt 0 ] && ok "$lang: $n files in the manifest" || bad "$lang missing from the manifest"
done

if [ "$libs" -eq "$want" ] && [ "$want" -gt 0 ]; then
  ok "manifest lines match APK entries ($want)"
else
  bad "manifest/APK mismatch: $want vs $libs"
fi

if grep -q ' assets/tts/extracted/' <<< "$LIST"; then
  bad "extracted tree still in assets — models must live in jniLibs only"
else
  ok "assets carry no model bytes (the installer places them)"
fi

if grep -qE '\.tar\.bz2$' <<< "$LIST"; then
  bad ".tar.bz2 archives are still inside the APK"
else
  ok "no bzip2 archives inside the APK"
fi

# Universal build: all four ABIs must be there
abis=$(awk '{print $4}' <<< "$LIST" | grep '^lib/' | cut -d/ -f2 | sort -u | tr '\n' ' ')
say "ABIs: $abis"
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  grep -q " lib/$abi/" <<< "$LIST" && ok "abi $abi" || bad "abi $abi missing"
done

bytes=$(stat -c %s "$APK")
min=300000000
[ "$LEAN" = "1" ] && min=180000000
[ "$bytes" -gt "$min" ] && ok "size above the $min floor" \
  || bad "APK is only $bytes bytes — models were not bundled"

if unzip -l "$APK" | grep -qE 'META-INF/[^/]+\.(SF|RSA|EC)'; then
  ok "v1 (JAR) signature present"
else
  bad "no v1 signature"
fi

keytool -printcert -jarfile "$APK" 2>/dev/null | grep -E 'Owner|Valid|SHA256:' | head -4 || true

[ "$E" -eq 0 ] && { echo; echo "ALL CHECKS PASSED"; exit 0; }
echo; echo "VOICE ASSET CHECKS FAILED"; exit 1
