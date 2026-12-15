#!/bin/bash
# Usage: compose-screenshot.sh <shot.png (2400x1184)> <title> <subtitle> <out.png>
# Frames one 2x IDE capture (2400x1184) with the title band defined in
# doc/marketplace-screenshot-standard.md and writes a 325 px wide thumbnail beside it.
set -eu
shot=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
title=$2; sub=$3; out=$4
[ ${#title} -le 32 ] || { echo "title over 32 chars: $title" >&2; exit 1; }
[ ${#sub} -le 70 ] || { echo "subtitle over 70 chars: $sub" >&2; exit 1; }
w=$(sips -g pixelWidth "$shot" | awk '/pixelWidth/{print $2}')
h=$(sips -g pixelHeight "$shot" | awk '/pixelHeight/{print $2}')
[ "$w" = 2400 ] && [ "$h" = 1184 ] || { echo "shot must be 2400x1184, got ${w}x${h}" >&2; exit 1; }
tmp=$(mktemp -d "$(dirname "$out")/.compose.XXXXXX")
esc() { printf '%s' "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g'; }
cat > "$tmp/frame.html" <<HTML
<!doctype html><html><head><meta charset="utf-8"><style>
html,body{margin:0;width:2400px;height:1520px;background:#1e1f22;overflow:hidden}
.band{height:336px;background:#1f5f8b;color:#fff;font-family:Inter,sans-serif;display:flex;flex-direction:column;justify-content:center;padding:0 120px;box-sizing:border-box}
h1{margin:0;font-weight:600;font-size:104px;letter-spacing:-1px;line-height:1.1;white-space:nowrap}
p{margin:18px 0 0;font-size:52px;font-weight:400;color:#d6e6f2;white-space:nowrap}
img{display:block;width:2400px;height:1184px}
</style></head><body><div class="band"><h1>$(esc "$title")</h1><p>$(esc "$sub")</p></div><img src="file://$shot"></body></html>
HTML
"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --hide-scrollbars \
  --force-device-scale-factor=1 --window-size=2400,1520 --allow-file-access-from-files \
  --screenshot="$out" "file://$tmp/frame.html" 2>/dev/null || true  # Chrome may exit non-zero on teardown after writing the file
[ -s "$out" ] || { echo "Chrome wrote no $out" >&2; exit 1; }
rm -rf "$tmp"
sips -Z 325 "$out" --out "${out%.png}-325.png" >/dev/null
echo "$out"
