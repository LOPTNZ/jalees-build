#!/usr/bin/env bash
# Builds what changed and installs it on the live simulator; with «ui» the driver (WirdUITests/LiveDriver.swift) too.
set -uo pipefail
DEV=$(cat /tmp/live-dev)
# a file added or taken away changes the project; an edited one does not
now=$(find Wird Shared WirdWidget WirdShare WirdTests WirdUITests -name '*.swift' | sort | shasum; shasum project.yml)
if [ "$now" != "$(cat /tmp/live-gen 2>/dev/null)" ]; then xcodegen generate > /dev/null && printf '%s' "$now" > /tmp/live-gen; fi
FLAGS=(-project Wird.xcodeproj -scheme Wird -configuration Debug -destination "id=$DEV" -derivedDataPath build ARCHS=arm64 ONLY_ACTIVE_ARCH=YES
  CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY=- DEVELOPMENT_TEAM= COMPILER_INDEX_STORE_ENABLE=NO)
t0=$(date +%s)
what=build; [ "${1:-}" = ui ] && what=build-for-testing
xcodebuild "$what" "${FLAGS[@]}" > /tmp/live-build.log 2>&1
code=$?
grep -E "error:|warning: (var|unused|unre|will never|imm|init)" /tmp/live-build.log | grep -v "^ld:" | sort -u | head -40
echo "built in $(( $(date +%s) - t0 )) s, code $code"
[ $code = 0 ] || exit $code
xcrun simctl install "$DEV" build/Build/Products/Debug-iphonesimulator/Wird.app && echo installed
if [ "${1:-}" = ui ]; then
  pkill -f "only-testing:WirdUITests/LiveDriver" 2>/dev/null; sleep 1
  RUN=$(ls -t build/Build/Products/*.xctestrun | head -1)
  TEST_RUNNER_LIVE=1 nohup xcodebuild test-without-building -xctestrun "$RUN" -destination "id=$DEV" -only-testing:WirdUITests/LiveDriver > /tmp/live-ui.log 2>&1 &
  for i in $(seq 1 60); do nc -z 127.0.0.1 7788 2>/dev/null && { echo "the finger is ready"; exit 0; }; sleep 1; done
  echo "the driver did not start"; tail -20 /tmp/live-ui.log; exit 1
fi
