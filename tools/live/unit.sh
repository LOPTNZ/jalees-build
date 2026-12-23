#!/usr/bin/env bash
# The unit tests named (WirdTests/KinTests …) on the live simulator: the finger steps aside for them and comes back after.
# (A second simulator beside it buried the machine: load 226 on three cores.)
set -uo pipefail
DEV=$(cat /tmp/live-dev)
only=(); for t in "$@"; do only+=("-only-testing:$t"); done
while ! mkdir /tmp/live-lock 2>/dev/null; do sleep 2; done; trap "rmdir /tmp/live-lock" EXIT
now=$(find Wird Shared WirdWidget WirdShare WirdTests WirdUITests -name '*.swift' | sort | shasum; shasum project.yml)
if [ "$now" != "$(cat /tmp/live-gen 2>/dev/null)" ]; then xcodegen generate > /dev/null && printf '%s' "$now" > /tmp/live-gen; fi
pkill -f /tmp/live-finger.sh 2>/dev/null; pkill -f "only-testing:WirdUITests/LiveDriver" 2>/dev/null; sleep 1
xcodebuild test -project Wird.xcodeproj -scheme Wird -configuration Debug -destination "id=$DEV" -derivedDataPath build ARCHS=$(uname -m) ONLY_ACTIVE_ARCH=YES \
  CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY=- DEVELOPMENT_TEAM= COMPILER_INDEX_STORE_ENABLE=NO "${only[@]}" > /tmp/live-unit.log 2>&1
code=$?
grep -E "error:|Test Case .*failed|Executed" /tmp/live-unit.log | sed -E "s/.*WirdTests\///" | sort -u | head -60
echo "code $code"
nohup bash /tmp/live-finger.sh > /dev/null 2>&1 &
for i in $(seq 1 40); do nc -z 127.0.0.1 7788 2>/dev/null && { echo "the finger is back"; exit 0; }; sleep 1; done
