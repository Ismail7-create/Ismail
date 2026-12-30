#!/bin/sh
# Full pass over the app in a real browser: boots the seeded app, taps every
# tab and button, adds/edits/deletes an order, adds an expense, changes the
# rate, opens every sheet, runs the photo -> reading -> form path, and prints
# PASS/FAIL plus any JS error. Run from the mandoub folder:
#   sh screenshots/fullpass.sh
set -e
OUT=${1:-/tmp/mandoub-fullpass}
PORT=${PORT:-8971}
rm -rf "$OUT"
python3 screenshots/seed.py "$OUT" >/dev/null
python3 - "$OUT" <<'PY'
import io, sys
d = sys.argv[1]
h = io.open(d + "/index.html", encoding="utf-8").read()
js = io.open("screenshots/fullpass.js", encoding="utf-8").read()
io.open(d + "/index.html", "w", encoding="utf-8").write(h.replace("</body>", "<script>\n" + js + "\n</script>\n</body>"))
PY
cd "$OUT"
python3 -m http.server "$PORT" >/dev/null 2>&1 &
SRV=$!
sleep 1
google-chrome --headless=new --disable-gpu --virtual-time-budget=20000 \
  --dump-dom "http://localhost:$PORT/index.html" 2>/dev/null \
  | python3 -c 'import sys,re; h=sys.stdin.read(); m=re.search(r"<pre id=\"t-out\">(.*?)</pre>", h, re.S); print(m.group(1) if m else "NO OUTPUT")'
kill $SRV 2>/dev/null || true
