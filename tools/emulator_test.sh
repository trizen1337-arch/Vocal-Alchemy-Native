#!/usr/bin/env bash
# Runs RealSessionTest on the connected device or emulator and prints what the
# app logged when it fails.
set -uo pipefail
cd "$(dirname "$0")/.."
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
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
app=com.vocalalchemy.nativealpha.preview
runner=$app.test/androidx.test.runner.AndroidJUnitRunner
back=org.paw.app.SongsBackTest
adb shell am instrument -w -r -e notClass $back $runner | tee /tmp/instrument.txt
grep -h "TEST" <(adb logcat -d) | tail -20
# The app removed and put back: its songs stay on the phone, and Android locks
# them. The second half brings them back through the system's folder picker.
echo "---- songs after a reinstall ----"
adb shell am instrument -w -r -e class "$back#leavesSongsBehind" $runner | tee /tmp/leave.txt
adb uninstall $app
adb install -t app/build/outputs/apk/debug/app-debug.apk
adb shell ls -laR "/sdcard/Documents/VocalAlchemyPreview/South\ Wicked" | head -20
adb shell am instrument -w -r -e class "$back#bringsThemBack" $runner | tee /tmp/back.txt
grep -h "SongsBack" <(adb logcat -d) | tail -30
adb shell ls -R /sdcard/Documents/VocalAlchemyPreview | head -60
if grep -q "^OK (" /tmp/instrument.txt && grep -q "^OK (" /tmp/leave.txt && grep -q "^OK (" /tmp/back.txt; then exit "${native_failed:-0}"; fi
echo "---- app log ----"
adb logcat -d | grep -E "paw|AndroidRuntime|FATAL|DEBUG  |libc |vocalalchemy" | tail -150
exit 1
