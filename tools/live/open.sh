#!/bin/bash
# A live Mac, asked for until there is one: GitHub gives up on a Mac after fifteen minutes when it has none free.
# Prints when the app is built there and the simulator is on.   bash tools/live/open.sh [tries]
cd "$(dirname "$0")/../.."
export MSYS_NO_PATHCONV=1
R=LOPTNZ/jalees-build
for n in $(seq 1 "${1:-8}"); do
  # an Apple one and an Intel one in turn
  M=macos-26; [ $((n % 2)) = 1 ] && M=${FIRST:-macos-26}
  python tools/live/live.py start $M | tail -1
  ID=$(python -c "import json;print(json.load(open('build/live.json'))['run'])")
  for i in $(seq 1 60); do
    S=$(gh run view -R $R "$ID" --json status --jq .status 2>/dev/null)
    [ "$S" = in_progress ] && break 2
    [ "$S" = completed ] && break
    sleep 20
  done
  echo "none free: asked again ($n)"
done
for i in $(seq 1 25); do
  O=$(python tools/live/live.py up 2>&1 | tail -4)
  case "$O" in *Debug-iphonesimulator*) echo "$O"; exit 0;; esac
  S=$(gh run view -R $R "$ID" --json status --jq .status 2>/dev/null)
  [ "$S" = completed ] && echo "it ended before it was ready" && exit 1
  sleep 15
done
echo "$O"; exit 1
