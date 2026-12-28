#!/usr/bin/env bash
# The songs, by the earlier build, and then both of them timed (measure.yml).
set -uo pipefail
cd "$(dirname "$0")/../.."
adb install -r -t /tmp/apk/before.apk
adb install -r -t /tmp/before/app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb shell am instrument -w -r -e class org.paw.app.MeasureSong com.deivox.preview.test/androidx.test.runner.AndroidJUnitRunner > /tmp/songs.txt
grep -q "^OK (" /tmp/songs.txt || { cat /tmp/songs.txt; exit 1; }
python3 tools/measure/measure.py before=/tmp/apk/before.apk after=/tmp/apk/after.apk
said=$?
# What the time to open goes into.
echo "---- opening ----"
adb shell "am force-stop com.deivox.preview; echo 3 > /proc/sys/vm/drop_caches; (simpleperf record -a -e cpu-clock -f 2000 -g --duration 5 -o /data/local/tmp/open.data > /dev/null 2>&1 &) ; sleep 1; am start -W -n com.deivox.preview/org.paw.app.MainActivity; sleep 5"
adb shell "simpleperf report -i /data/local/tmp/open.data --sort comm --percent-limit 1 2>/dev/null" | head -30 | sed 's/^/OPEN /'
adb shell "simpleperf report -i /data/local/tmp/open.data --comms .deivox.preview --children --sort symbol -g caller --max-stack 1 --percent-limit 0.6 2>/dev/null" | grep -E "^ *[0-9]" | cut -c1-200 | head -150 | sed 's/^/OPEN /'
adb logcat -d -s ActivityTaskManager:I | grep Displayed | tail -3
# Thousands of taps wherever they land, on the build people get: whatever was
# left out of it by mistake comes down here. Offline, so nothing reaches the server.
echo "---- taps without a plan ----"
adb install -r -t /tmp/apk/after.apk > /dev/null
adb shell "svc wifi disable; svc data disable"
for seed in 4 11 28; do
  adb logcat -c
  adb shell am force-stop com.deivox.preview
  adb shell monkey -p com.deivox.preview -s $seed --throttle 90 --pct-syskeys 0 --pct-appswitch 1 --pct-anyevent 0 --kill-process-after-error 2500 > /tmp/monkey.txt 2>&1
  grep -E "CRASH|NOT RESPONDING|Events injected|aborted|// (Short|Long) Msg" /tmp/monkey.txt | head -8 | sed "s/^/TAPS $seed: /"
  if grep -qE "// CRASH|Fatal signal" <(cat /tmp/monkey.txt; adb logcat -d); then said=1; adb logcat -d | grep -E "AndroidRuntime|Fatal signal|DEBUG  " | head -60; fi
done
adb logcat -d | grep -E "AndroidRuntime|FATAL" | tail -40
python3 -m pip install -q pillow > /dev/null 2>&1; python3 tools/contact_sheet.py /tmp measure
exit $said
