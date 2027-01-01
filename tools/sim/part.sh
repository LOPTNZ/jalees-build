#!/usr/bin/env bash
# One part of the full check, on a Mac of its own, with the app already built (sim.yml's «build» job made it):
#   bash tools/sim/part.sh pictures | unit | walk-1 | walk-2 | walk-3 | walk-4 | ipad | only-<number>+<number>
# The parts ran one after another on one Mac for two hours; beside each other they take a third of that.
set -uo pipefail
PART=$1
mkdir -p out-sim
[ "$PART" = pictures ] && exec bash tools/sim/shots.sh
# some pictures alone, by how their names begin: pics-page+nb
case "$PART" in
  pics-*) SHOTS_ONLY=$(echo "${PART#pics-}" | tr + ' ') exec bash tools/sim/shots.sh;;
  # the lines that begin with pad-, on an iPad
  padpics) SHOTS_DEVICE=$(xcrun simctl list devicetypes -j | python3 -c "import json,sys;t=[x for x in json.load(sys.stdin)['devicetypes'] if x['name'].startswith('iPad Pro 11') or x['name'].startswith('iPad Air 11')];print(t[-1]['identifier'])") SHOTS_NAME=JaleesPad exec bash tools/sim/shots.sh;;
esac

W=WirdUITests/FlowTests
case "$PART" in
  unit) T="WirdTests";;
  walk-1) T="$W/test01Tabs $W/test02AddBookByHand $W/test03BookPage $W/test04Session $W/test05NotebookQuote $W/test05bNotebookFab $W/test05cCardAndPDF $W/test06Progress $W/test07Settings $W/test08aPageOpensReader $W/test08ReaderAloud $W/test09Transitions";;
  walk-2) T="$W/test10ReaderChapters $W/test11SelectionKeepsChapter $W/test12ReplaceRuleLive $W/test13NumberFieldShowsDigits $W/test14BrowseSites $W/test14bSourceStaysPut $W/test15GlobalSearch $W/test16HeaderMenus $W/test17WordReview $W/test18OpenPlaceFromNote $W/test19ReaderNotebook $W/test20EnglishDevice";;
  walk-3) T="$W/test40JourneyBrowsingTheLibrary $W/test41JourneyRemovingAndUndoing $W/test42JourneyKeepingAQuote $W/test43RandomUse $W/test44JourneySelectingWords $W/test45JourneyFaceCircle $W/test46JourneyPictureFromTheWeb";;
  # (what is in no list above, so a new walk is never forgotten)
  walk-4) T="WirdUITests";;
  # the real notebook alone, on an iPad
  ipad-nb) T="$W/test22bRealNotebook";;
  ipad) T="$W/test22bRealNotebook $W/test01Tabs $W/test03BookPage $W/test05NotebookQuote $W/test10ReaderChapters $W/test14BrowseSites $W/test19ReaderNotebook $W/test20EnglishDevice $W/test23RulesBack $W/test24PadShell $W/test40JourneyBrowsingTheLibrary";;
  # some walks alone, by their numbers: only-08a+21 (whole names made the run's name longer than GitHub takes)
  only-*) T=""; for t in $(echo "${PART#only-}" | tr + ' '); do
    n=$(grep -rhoE "func test$t[A-Z][A-Za-z0-9]*\(" WirdUITests | sed -E 's/func (.*)\(/\1/' | head -1)
    [ -n "$n" ] || { echo "no walk numbered $t"; exit 1; }; T="$T $W/$n"; done;;
  *) echo "no part called $PART"; exit 1;;
esac
ONLY=(); for t in $T; do ONLY+=("-only-testing:$t"); done
if [ "$PART" = walk-4 ]; then
  for t in $(sed -n 's/^  walk-[123]) T="\(.*\)";;$/\1/p' "$0"); do ONLY+=("-skip-testing:$(eval echo "$t")"); done
  ONLY+=("-skip-testing:WirdUITests/LiveDriver")
fi

RT=$(xcrun simctl list runtimes -j | python3 -c "import json,sys;r=[x for x in json.load(sys.stdin)['runtimes'] if x.get('isAvailable') and x['platform']=='iOS'];r.sort(key=lambda x:[int(p) for p in x['version'].split('.')]);print(r[-1]['identifier'])")
KIND="iPhone 13" OUT=out-sim/ui
if [ "${PART#ipad}" != "$PART" ]; then
  KIND=$(xcrun simctl list devicetypes -j | python3 -c "import json,sys;t=[x for x in json.load(sys.stdin)['devicetypes'] if x['name'].startswith('iPad Pro 11') or x['name'].startswith('iPad Air 11')];print(t[-1]['identifier'])")
  OUT=out-sim/ipad
fi
DEV=$(xcrun simctl create Jalees13 "$KIND" "$RT") || exit 1
echo "$KIND on $RT: $DEV"
xcrun simctl boot "$DEV"; xcrun simctl bootstatus "$DEV" -b > /dev/null
mkdir -p "$OUT/samples"

if [ "$PART" = unit ]; then
  # the owner's server is plain http on 100.x (Tailscale): WirdTests/NetworkTests reaches this one from inside the app
  sudo ifconfig lo0 alias 100.64.0.1 up || true
  nohup python3 tools/sim/testserver.py 100.64.0.1 8790 > /tmp/srv.log 2>&1 &
  sleep 1; curl -s -m 5 http://100.64.0.1:8790/health || echo "test server not reachable"
fi
REC=
if [ "$PART" = walk-1 ]; then
  # the screen is recorded, so the animations can be looked at frame by frame (tools/sim/frames.swift)
  xcrun simctl io "$DEV" recordVideo --codec=h264 --force walk.mp4 2> rec.log &
  REC=$!
  for i in $(seq 1 60); do grep -q "Recording started" rec.log && break; sleep 0.1; done
  python3 -c 'import time; print(time.time())' > out-sim/rec-start
fi
# the app sampled every 30 s: a long freeze shows what its threads were doing
( while true; do sleep 30; for pid in $(pgrep -f "Wird.app/Wird"); do sample "$pid" 1 -file "$OUT/samples/$(date +%H%M%S)-$pid.txt" > /dev/null 2>&1; done; done ) &
SAMPLER=$!
RUN=$(ls build/Build/Products/*.xctestrun | head -1)
# (a walk stuck for good is ended at 40 minutes and the next goes on: the simulator's graphics bridge, MTLSimDriver, once never
# answered, and one walk took the 80 minutes of all the others)
for try in 1 2 3; do
  TEST_RUNNER_SHOTS="$PWD/$OUT" xcodebuild test-without-building -xctestrun "$RUN" -destination "id=$DEV" "${ONLY[@]}" \
    -test-timeouts-enabled YES -default-test-execution-time-allowance 2400 -maximum-test-execution-time-allowance 2700 2>&1 \
    | tee "out-sim/test-$PART.log" | grep -E "error:|Test Case .*(passed|failed)|: error|XCTAssert|not found|TEST (EXECUTE )?(SUCCEEDED|FAILED)" || true
  # (a machine too busy to begin: «Timed out while loading Accessibility», and not one test was started. Asked again; a test
  # that began and failed is never run again)
  grep -q "Test Case .*started" "out-sim/test-$PART.log" && break
  echo "no test began (try $try)"; sleep 30
done
kill $SAMPLER 2>/dev/null || true
if [ -n "$REC" ]; then
  kill -INT $REC 2>/dev/null; wait $REC 2>/dev/null || true
  swift tools/sim/frames.swift walk.mp4 out-sim/rec-start "$OUT/marks.txt" out-sim/frames || true
fi
# what the sites' lists asked for during the walk (a list must not keep loading by itself)
[ "$PART" = walk-2 ] && xcrun simctl spawn "$DEV" log show --last 60m --predicate 'process == "Wird"' --style compact 2>/dev/null | grep -i "jalees browse" | tail -300 > "$OUT/browse.log"
mkdir -p "out-sim/crash-$PART"
find "$HOME/Library/Logs/DiagnosticReports" -name "Wird*" -mmin -90 -exec cp {} "out-sim/crash-$PART/" \; 2>/dev/null || true
# a failed walk fails the run, and so does one that never ran
L="out-sim/test-$PART.log"
if grep -qE "Test Case .*failed|TEST EXECUTE FAILED|TEST FAILED" "$L" || ! grep -qE "Test Case .*passed" "$L"; then grep -E "error: -\[" "$L" | head -20; echo "::error::$PART failed"; exit 1; fi
