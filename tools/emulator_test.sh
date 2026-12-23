#!/usr/bin/env bash
# Runs RealSessionTest on the connected device or emulator and prints what the
# app logged when it fails.
set -uo pipefail
cd "$(dirname "$0")/.."
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w -r com.vocalalchemy.nativealpha.preview.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/instrument.txt
if grep -q "^OK (" /tmp/instrument.txt; then exit 0; fi
echo "---- app log ----"
adb logcat -d | grep -E "paw|AndroidRuntime|FATAL|DEBUG  |libc |vocalalchemy" | tail -150
exit 1
