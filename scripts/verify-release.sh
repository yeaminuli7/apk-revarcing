#!/usr/bin/env bash
# Print the size and SHA-256 of the built APKs next to what the GitHub release
# actually serves, so a mismatch is obvious before anything is announced.
#
#   scripts/verify-release.sh [tag]      # default tag: v1.1.0-ym
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

TAG="${1:-v1.1.0-ym}"
# The tag can carry an extra suffix (v1.1.0-ym -> 1.1.0); the APK name uses the version only.
VERSION=$(printf "%s" "${TAG#v}" | grep -oE "^[0-9]+(\.[0-9]+)+" || true)
APK="artifacts/BalaSpeak-${VERSION:-${TAG#v}}-release-universal.apk"

if [ ! -f "$APK" ]; then
  echo "missing $APK (run the build first, then pull the branch)" >&2
  exit 1
fi

LOCAL_SIZE=$(wc -c < "$APK" | tr -d ' ')
LOCAL_SHA=$(sha256sum "$APK" | cut -d' ' -f1)
echo "local   $APK"
echo "        size   $LOCAL_SIZE"
echo "        sha256 $LOCAL_SHA"

if ! command -v gh > /dev/null 2>&1; then
  exit 0
fi

gh release view "$TAG" --json assets --jq '.assets[] | "\(.name)\t\(.size)"' 2>/dev/null |
while IFS="$(printf '\t')" read -r name size; do
  echo "release $name ($size B)"
done

echo
if grep -q "$LOCAL_SHA" artifacts/SHA256SUMS.txt; then
  echo "SHA256SUMS.txt matches the local APK"
else
  echo "SHA256SUMS.txt does NOT match the local APK" >&2
  exit 1
fi
