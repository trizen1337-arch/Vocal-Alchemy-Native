#!/usr/bin/env bash
# The old app makes songs; the Play one, installed beside it, brings them over.
set -uo pipefail
adb shell settings put global hide_error_dialogs 1
old=com.vocalalchemy.nativealpha.preview; new=com.deivox.app.preview; back=org.paw.app.SongsBackTest
adb install -t /tmp/old/app-debug.apk && adb install -t /tmp/old/app-debug-androidTest.apk || exit 1
adb install -t /tmp/new/app-debug.apk && adb install -t /tmp/new/app-debug-androidTest.apk || exit 1
adb shell pm list packages | grep -E "deivox|vocalalchemy"
adb shell am instrument -w -r -e class "$back#leavesSongsBehind" $old.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/leave.txt
adb logcat -c
adb shell am instrument -w -r -e class "$back#bringsThemBack" $new.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/back.txt
adb logcat -d | grep SongsBack | tail -20
adb shell ls -R /sdcard/Documents/VocalAlchemyPreview | head -50
grep -q "^OK (" /tmp/leave.txt && grep -q "^OK (" /tmp/back.txt && echo "The songs came across" && exit 0
adb logcat -d | grep -E "AndroidRuntime|FATAL" | tail -40; exit 1
