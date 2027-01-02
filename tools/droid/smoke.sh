#!/usr/bin/env bash
# The demo app on GitHub's emulator: opened dark and light, a few things pressed by their words, a picture of each, and no crash.
set -uo pipefail
O=out-droid; mkdir -p $O; P=com.abdullah.jalees.demo
adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb install -r app.apk
# the phone just made is busy with itself for a minute: nothing is asked of the app until it has calmed down
for i in $(seq 1 24); do L=$(adb shell cat /proc/loadavg | cut -d' ' -f1); echo "load $L"; python3 -c "import sys; sys.exit(0 if float('$L' or 9) < 2.5 else 1)" && break; sleep 5; done
# once, cold, so the first picture is not of an app still being put in its place
adb shell am start -W -n $P/com.abdullah.jalees.MainActivity > /dev/null; sleep 12
shot(){ adb exec-out screencap -p > "$O/$1.png"; echo "shot $1"; }
where(){ adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml | python3 -c "
import re,sys; x=sys.stdin.read(); w=sys.argv[1]
for m in re.finditer(r'<node [^>]*>',x):
    n=m.group(0)
    if 'text=\"'+w+'\"' in n or 'content-desc=\"'+w+'\"' in n:
        a=[int(v) for v in re.findall(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',n)[0]]; print((a[0]+a[2])//2,(a[1]+a[3])//2); break" "$1"; }
tap(){ local at; at=$(where "$1"); if [ -z "$at" ]; then echo "::error::not found: $1"; FAIL=1; else adb shell input tap $at; sleep 1.5; fi; }
FAIL=0
for mode in yes no; do
  n=$([ $mode = yes ] && echo dark || echo light); adb shell cmd uimode night $mode; adb shell am force-stop $P; adb logcat -c
  adb shell am start -W -n $P/com.abdullah.jalees.MainActivity | grep -E "TotalTime|Status"; sleep 4; shot "$n-1-library"
  adb shell input swipe 300 900 800 900 180; sleep 1.5; shot "$n-2-swiped"
  tap "كل الكتب"; shot "$n-3-menu"; adb shell input keyevent BACK; sleep 1
  tap "طريقة العرض"; tap "رفوف"; shot "$n-4-shelf"; tap "طريقة العرض"; tap "شبكة"; shot "$n-5-grid"; tap "طريقة العرض"; tap "دائري"
  tap "تحديث التقدم"; shot "$n-6-progress"; adb shell input keyevent BACK; sleep 1; tap "دفتري"; shot "$n-7-tab"; adb shell input keyevent BACK; sleep 1; shot "$n-8-back"
  # the middle book: opened by a pull up, closed by the phone's back, opened again and removed, and brought back
  adb shell input swipe 540 1300 540 500 220; sleep 2; shot "$n-9-book"; adb shell input keyevent BACK; sleep 1.5
  adb shell input tap 540 900; sleep 2; adb shell input swipe 540 1700 540 500 300; sleep 1; shot "$n-10-book-lower"; tap "حذف الكتاب"; shot "$n-11-ask"; tap "حذف"; shot "$n-12-removed"; tap "تراجع"; sleep 1; shot "$n-13-back-again"
  adb logcat -d -b crash | grep -A25 "$P" > $O/$n-crash.txt; adb logcat -d | grep -E "ANR in|isn't responding" | head -5; adb logcat -d | grep -iE "jalees|AndroidRuntime" | tail -60 > $O/$n-log.txt
  if [ -s $O/$n-crash.txt ]; then echo "::error::the app stopped ($n)"; head -30 $O/$n-crash.txt; FAIL=1; fi
done
adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky|percentile" | head -8 | tee $O/frames.txt
exit $FAIL
