#!/usr/bin/env bash
# Same as upload-to-gofile.ps1, for macOS / Linux / Git Bash.
#   bash scripts/upload-to-gofile.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CATALOG="$ROOT/scripts/voice-catalog.json"
OUTDIR="${TMPDIR:-/tmp}/balaspeak-models"
LINKS="$ROOT/gofile-links.txt"
mkdir -p "$OUTDIR"

python3 - "$CATALOG" <<'PY' > "$OUTDIR/files.tsv"
import json,sys
d=json.load(open(sys.argv[1]))
for p in d["packs"]:
    for f in p["files"]:
        print(f["url"], f["name"], sep="\t")
for e in d["engine"]:
    print(e["url"], e["name"], sep="\t")
PY

while IFS=$'\t' read -r url name; do
  [ -s "$OUTDIR/$name" ] && { echo "have $name"; continue; }
  echo "downloading $name"
  curl -fL --retry 3 -o "$OUTDIR/$name" "$url"
done < "$OUTDIR/files.tsv"

# Current gofile API uploads through this endpoint; the old per-server host still works as a fallback.
UPLOAD="https://upload.gofile.io/uploadfile"
echo "uploading through upload.gofile.io"
: > "$LINKS"
FOLDER=""
while IFS=$'\t' read -r _ name; do
  echo "uploading $name"
  ARGS=(-F "file=@$OUTDIR/$name")
  [ -n "$FOLDER" ] && ARGS+=(-F "folderId=$FOLDER")
  [ -n "${TOKEN:-}" ] && ARGS+=(-F "token=$TOKEN")
  RESP=$(curl -s -X POST "${ARGS[@]}" "$UPLOAD")
  PAGE=$(printf '%s' "$RESP" | python3 -c 'import json,sys;d=json.load(sys.stdin);print(d.get("data",{}).get("downloadPage",""))' 2>/dev/null || true)
  if [ -z "$PAGE" ]; then echo "  failed: $RESP" >&2; continue; fi
  if [ -z "$FOLDER" ]; then
    FOLDER=$(printf '%s' "$RESP" | python3 -c 'import json,sys;print(json.load(sys.stdin).get("data",{}).get("parentFolder",""))' 2>/dev/null || true)
  fi
  if [ -z "${TOKEN:-}" ]; then
    TOKEN=$(printf '%s' "$RESP" | python3 -c 'import json,sys;print(json.load(sys.stdin).get("data",{}).get("guestToken",""))' 2>/dev/null || true)
  fi
  printf '%s\t%s\n' "$name" "$PAGE" >> "$LINKS"
done < "$OUTDIR/files.tsv"

echo
echo "folder: https://gofile.io/d/$FOLDER"
echo "links:  $LINKS"
