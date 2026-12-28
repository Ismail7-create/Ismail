#!/usr/bin/env bash
# Screenshots of the main screens, straight from the same HTML/CSS/JS that the
# APK carries, at a 412x915 phone viewport (2x). Needs google-chrome.
#
#   ./screenshots/shoot.sh [outdir]
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="${1:-/tmp/mandoub-shots}"
SHOTS="${OUT}-png"
PORT="${PORT:-8931}"

python3 "$HERE/seed.py" "$OUT"
mkdir -p "$SHOTS"
( cd "$OUT" && python3 -m http.server "$PORT" --bind 127.0.0.1 >/dev/null 2>&1 & echo $! > /tmp/mandoub-shots-server.pid )
sleep 1
trap 'kill "$(cat /tmp/mandoub-shots-server.pid)" 2>/dev/null || true' EXIT

THEMES="${THEMES:-light dark}"
for theme in $THEMES; do
  for shot in splash home add add-photo ocr edit-photo month expenses expense-add settings whatsnew privacy update split; do
    google-chrome --headless=new --no-sandbox --disable-gpu --hide-scrollbars \
      --force-device-scale-factor=2 --window-size=412,915 --virtual-time-budget=5000 \
      --screenshot="$SHOTS/$shot-$theme.png" "http://127.0.0.1:$PORT/index.html?shot=$shot&theme=$theme" >/dev/null 2>&1
  done
done
echo "shots in $SHOTS"
ls -l "$SHOTS"
