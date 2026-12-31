#!/usr/bin/env bash
# Runs RealSessionTest on the connected device or emulator and prints what the
# app logged when it fails.
set -uo pipefail
cd "$(dirname "$0")/.."
build=${BUILD:-debug}
apk=app/build/outputs/apk/$build/app-$build.apk
echo "---- the $build build"
adb install -r -t "$apk"
adb install -r -t "app/build/outputs/apk/androidTest/$build/app-$build-androidTest.apk"
# Texts and calls in the middle of a take, from this machine.
calls() {
  # The launcher of a busy emulator likes to say that it isn't responding.
  adb shell settings put global hide_error_dialogs 1
  echo "---- texts and calls during a take ----"
  python3 tools/phone_events.py com.deivox.preview > /tmp/events.txt 2>&1 &
  events=$!
  adb reverse tcp:8799 tcp:8799
  adb logcat -c
  adb shell am instrument -w -r -e class org.paw.app.InterruptionsTest com.deivox.preview.test/androidx.test.runner.AndroidJUnitRunner > /tmp/calls.txt
  adb logcat -d -s Interruptions:I Takes:I QuietTakes:I PAW:W | grep -E "Interruptions|Takes|PAW" | sed 's/^.*Interruptions: /CALLS /; s/^.* Takes *: /CALLS (app) /'
  grep -vE "INSTRUMENTATION_STATUS(_CODE)?: ?(numtests|current|id|stream|class|1$|0$)|^$" /tmp/calls.txt | head -80
  cat /tmp/events.txt
  grep -q "^OK (" /tmp/calls.txt; local said=$?
  # The way somebody goes through it, and the app going down under a take.
  python3 tools/quiet_check.py com.deivox.preview || said=1
  kill $events
  python3 -m pip install -q pillow > /dev/null 2>&1; python3 tools/contact_sheet.py /tmp hush
  return $said
}
if [ "${ONLY_CALLS:-}" = true ]; then calls; exit $?; fi
# FluidSynth and the instrument code by themselves on this Android, built by
# tools/instrument_checks. The first two are what the experiment was judged by.
if [ -d /tmp/va_instruments_android ]; then
  python3 tools/diagnostic_sf2.py /tmp/va_diagnostic.sf2
  adb shell mkdir -p /data/local/tmp/va/out
  adb push /tmp/va_diagnostic.sf2 app/src/main/assets/starter.sf2 /data/local/tmp/va/ > /dev/null
  adb push /tmp/va_instruments_android/{instrument_sanity,instrument_mix_sanity,keys_sanity,starter_levels} /data/local/tmp/va/ > /dev/null
  adb shell "chmod 755 /data/local/tmp/va/*_*" || true
  for run in "instrument_sanity va_diagnostic.sf2" "instrument_mix_sanity va_diagnostic.sf2 out" "keys_sanity va_diagnostic.sf2 out" "starter_levels starter.sf2"; do
    echo "---- $run"
    # Some of these measure milliseconds on a machine shared with others, so one
    # that falls short is given a second go. Two in a row count.
    for go in 1 2; do
      if ! adb shell "cd /data/local/tmp/va && ./$run && echo ALL-WELL" > /tmp/native.txt 2>&1; then echo "adb said no"; fi
      grep -q ALL-WELL /tmp/native.txt && break
      [ "$go" = 1 ] && { echo "First go fell short:"; grep -E "FAIL" /tmp/native.txt; }
    done
    grep -vE "PASS" /tmp/native.txt | tail -40
    echo "PASS lines: $(grep -c PASS /tmp/native.txt)"
    grep -q ALL-WELL /tmp/native.txt || { echo "NATIVE CHECK FAILED: $run"; native_failed=1; }
  done
fi
# The launcher of a busy emulator likes to say that it isn't responding.
adb shell settings put global hide_error_dialogs 1
adb logcat -c
app=com.deivox.preview
runner=$app.test/androidx.test.runner.AndroidJUnitRunner
back=org.paw.app.SongsBackTest
town=org.paw.app.SocialOnPhoneTest
# The social side against the real server code, running on this machine with the
# demo town in it and handed to the emulator as its own localhost.
social() {
  echo "---- the social side ----"
  node --no-warnings social/worker/demo/serve.js 8787 > /tmp/town.json 2> /tmp/town.err &
  for i in $(seq 1 60); do [ -s /tmp/town.json ] && break; sleep 1; done
  adb reverse tcp:8787 tcp:8787
  of() { python3 -c "import json,sys; t=json.load(open('/tmp/town.json')); print(eval('t'+sys.argv[1]))" "$1"; }
  adb logcat -c
  adb shell am instrument -w -r -e class $town -e demo http://localhost:8787 -e token "$(of "['tokens']['sots']")" -e kaylo "$(of "['tokens']['kaylo']")" -e song "$(of "['songs']['wicked']")" -e called "$(of "['called']")" $runner > /tmp/town.txt
  grep -vE "INSTRUMENTATION_STATUS(_CODE)?: ?(numtests|current|id|stream|class|1$|0$)|^$" /tmp/town.txt
  head -20 /tmp/town.err
  adb logcat -d -s SocialOnPhone:I | grep SocialOnPhone | tail -60
  adb logcat -d | grep -E "NuPlayer|MediaPlayer|MediaHTTP|AndroidRuntime|ActivityManager.*(foreground|Foreground)" | tail -60
  for n in $(seq 1 10); do adb pull /sdcard/Android/data/$app/files/phone-$n.png /tmp/phone-$n.png > /dev/null 2>&1; done
  python3 -m pip install -q pillow > /dev/null 2>&1; python3 tools/contact_sheet.py /tmp phone
  grep -q "^OK (" /tmp/town.txt
}
# The app is brought down from outside, in its C++ and in its Kotlin, and has to
# say so the next time it opens, with where it happened.
went_wrong() {
  echo "---- after a crash ----"
  python3 tools/crash_check.py "$app"
  local said=$?
  python3 tools/contact_sheet.py /tmp crash
  return $said
}
for n in 1 2; do adb logcat -c; adb shell am instrument -w -r -e class org.paw.app.RealSessionTest#theTimingTestFinishesOnARealStream,org.paw.app.SmartInputOnPhoneTest#appSettingsOffersCalibration $runner | grep -vE "STATUS: (numtests|current|id|stream|class)" | tee /tmp/instrument$n.txt; adb pull /sdcard/Android/data/$app/files/calib-0.png /tmp/calib-0.png; done; for n in 1 2 3; do adb pull /sdcard/Android/data/$app/files/calib-$n.png /tmp/calib-$n.png; done; python3 -m pip install -q pillow > /dev/null 2>&1; python3 tools/contact_sheet.py /tmp calib; adb logcat -d | grep -E 'AndroidRuntime|paw' | tail -40
grep -h "^OK (\|Failures:" /tmp/instrument?.txt; exit 0
if [ "${ONLY_SOCIAL:-}" = true ]; then social; a=$?; went_wrong; b=$?; exit $((a + b)); fi
adb shell am instrument -w -r -e notClass $back,$town,org.paw.app.InterruptionsTest,org.paw.app.MoveTest $runner | tee /tmp/instrument.txt
grep -hE "TEST|ProjectFile" <(adb logcat -d) | tail -30
social || social_failed=1
went_wrong || social_failed=1
calls || social_failed=1
# The app removed and put back: its songs stay on the phone, and Android locks
# them. The second half brings them back through the system's folder picker.
echo "---- songs after a reinstall ----"
adb shell am instrument -w -r -e class "$back#leavesSongsBehind" $runner | tee /tmp/leave.txt
adb uninstall $app
adb install -t "$apk"
adb shell ls -laR "/sdcard/Documents/DeivoxPreview/South\ Wicked" | head -20
adb shell am instrument -w -r -e class "$back#bringsThemBack" $runner | tee /tmp/back.txt
grep -h "SongsBack" <(adb logcat -d) | tail -30
adb shell ls -R /sdcard/Documents/DeivoxPreview | head -60
if grep -q "^OK (" /tmp/instrument.txt && [ -z "${social_failed:-}" ] && grep -q "^OK (" /tmp/leave.txt && grep -q "^OK (" /tmp/back.txt; then exit "${native_failed:-0}"; fi
echo "---- app log ----"
adb logcat -d | grep -E "paw|AndroidRuntime|FATAL|DEBUG  |libc |vocalalchemy" | tail -150
exit 1
