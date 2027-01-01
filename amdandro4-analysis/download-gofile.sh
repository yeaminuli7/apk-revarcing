#!/usr/bin/env bash
# download-gofile.sh — AmdAndro4.iso ডাউনলোড করার জন্য (তোমার নিজের PC-তে চালাও)
#
# কেন আলাদা স্ক্রিপ্ট? এই এজেন্টের স্যান্ডবক্স থেকে gofile.io ব্লক করা,
# তাই ISO-টা তোমার PC থেকে ডাউনলোড করে এই চ্যাটে অ্যাটাচ / GitHub Release-এ
# দিতে হবে (বিস্তারিত ISO-MANIFEST.txt Option A/B/C)।
#
# ব্যবহার:  ./download-gofile.sh [output-dir]
# দরকার:   curl, python3, sha256sum (Linux/macOS)। Windows-এ Git-Bash বা WSL।
#           yt-dlp থাকলে সেটাই আগে ব্যবহার করা হবে (সবচেয়ে নির্ভরযোগ্য)।
set -u

URL="https://gofile.io/d/HnmwnzaP"
OUT_DIR="${1:-iso}"
FILE="AmdAndro4.iso"
mkdir -p "$OUT_DIR"
cd "$OUT_DIR" || exit 1

echo "==> Target: $URL  ->  $PWD/$FILE"

if command -v yt-dlp >/dev/null 2>&1; then
    echo "==> yt-dlp পাওয়া গেছে, সেটা দিয়ে ডাউনলোড করছি..."
    yt-dlp -c -o "$FILE" "$URL" || { echo "yt-dlp ফেইল করেছে; নিচের ফলব্যাক চেষ্টা করছি"; }
fi

if [ ! -s "$FILE" ]; then
    # ফলব্যাক: Gofile API (guest token + cookie accountToken, resumable)
    # NOTE: Gofile তাদের websiteToken ঘনঘন বদলায়; নিচের পদ্ধতি কাজ না করলে
    # ব্রাউজার দিয়ে https://gofile.io/d/HnmwnzaP খুলে সরাসরি ডাউনলোডই নিশ্চিত উপায়।
    echo "==> Gofile API ফলব্যাক ব্যবহার করছি..."
    TOKEN=$(curl -s 'https://api.gofile.io/createAccount' | python3 -c 'import sys,json;print(json.load(sys.stdin)["data"]["token"])' 2>/dev/null)
    if [ -z "${TOKEN:-}" ]; then
        echo "!! guest token পাওয়া যায়নি। ব্রাউজার দিয়ে ম্যানুয়ালি ডাউনলোড করো:"
        echo "   $URL"
        exit 1
    fi
    WT=$(curl -s 'https://gofile.io/dist/js/alljs.js' | grep -o 'fetchData\.wt[^,]*' | head -1 | grep -o '"[^"]*"' | tr -d '"' | head -1)
    [ -z "${WT:-}" ] && WT="12345"
    RESP=$(curl -s "https://api.gofile.io/getContent?contentId=HnmwnzaP&token=$TOKEN&wt=$WT&cache=true")
    LINK=$(printf '%s' "$RESP" | python3 -c '
import sys, json
d = json.load(sys.stdin)
for c in d.get("data", {}).get("contents", {}).values():
    if c.get("name") == "AmdAndro4.iso":
        print(c.get("directLink") or c.get("link") or "")
        break
' 2>/dev/null)
    if [ -z "${LINK:-}" ]; then
        echo "!! direct link পাওয়া যায়নি (Gofile API বদলে গেছে হতে পারে)।"
        echo "   ব্রাউজার দিয়ে ম্যানুয়ালি ডাউনলোড করো: $URL"
        printf 'API response: %s\n' "$RESP" | head -c 500; echo
        exit 1
    fi
    # -C - = resumable, --retry = মাঝপথে কানেকশন কাটলে আবার চেষ্টা
    curl -L -C - --retry 10 --retry-delay 5 -H "Cookie: accountToken=$TOKEN" -o "$FILE" "$LINK" || exit 1
fi

echo
echo "==> Done. যাচাই:"
ls -lh "$FILE"
SIZE=$(stat -c %s "$FILE" 2>/dev/null || stat -f %z "$FILE")
echo "Size (bytes): $SIZE   (Gofile পেজে দেখাচ্ছে 2.1 GB)"
if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$FILE" | tee "$FILE.sha256"
else
    shasum -a 256 "$FILE" | tee "$FILE.sha256"
fi
echo
echo "==> এবার এই ফাইলটা এই চ্যাটে অ্যাটাচ করে দাও, অথবা 95MB করে ভাগ করো:"
echo "    split -b 95M -d $FILE ${FILE}.part-   # তারপর part গুলো একে একে পাঠাও"
echo "    জোড়া লাগানো: cat ${FILE}.part-* > $FILE"
