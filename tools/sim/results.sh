#!/usr/bin/env bash
# A full check's results brought here:  bash tools/sim/results.sh <run> [part ...]   → build/chk/<part>/
# Its failures in words, and its pictures joined in sheets of ten (build/chk/sheet-N.jpg) with tools/sim/sheets.py.
cd "$(dirname "$0")/../.."
R=LOPTNZ/jalees-build ID=$1; shift
P=("$@"); [ ${#P[@]} = 0 ] && P=(pictures unit walk-1 walk-2 walk-3 walk-4 ipad)
mkdir -p build/chk
for p in "${P[@]}"; do ( rm -rf "build/chk/$p"; mkdir -p "build/chk/$p"; gh run download -R $R "$ID" -n "sim-$p" -D "build/chk/$p" > /dev/null 2>&1 || echo "$p: nothing yet" ) & done; wait
for p in "${P[@]}"; do
  L="build/chk/$p/test-$p.log"; [ -f "$L" ] || continue
  echo "== $p: $(grep -cE "Test Case .*passed" "$L") passed, $(grep -cE "Test Case .*failed" "$L") failed"
  grep -E "error: -\[|: error: " "$L" | sed -E 's#^/Users/runner/work/[^/]*/[^/]*/##' | sort -u | cut -c1-330 | head -40
done
