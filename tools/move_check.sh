#!/usr/bin/env bash
# Songs out of the released alpha 26 into this version, which has another ID,
# with both on the phone. The old one is built from its tag for the emulator's
# processor; its code is untouched, and its test adds nothing but the songs.
#   tools/move_check.sh <folder with the old version's source>
set -uo pipefail
cd "$(dirname "$0")/.."
old=$1
run=androidx.test.runner.AndroidJUnitRunner
was=com.vocalalchemy.nativealpha
is=com.deivox
failed=0
half() { # package, test, file
  adb shell am instrument -w -r -e class "$2" "$1.test/$run" > "$3"
  grep -vE "INSTRUMENTATION_STATUS(_CODE)?: ?(numtests|current|id|stream|class|1$|0$)|^$" "$3" | head -40
  grep -q "^OK (" "$3" || failed=1
}
adb shell settings put global hide_error_dialogs 1
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
echo "---- a song with everything in it, by today's code ----"
half $is org.paw.app.MoveTest#makesOneWithEverything /tmp/move-1.txt
adb shell "rm -rf /data/local/tmp/moving; cp -r /sdcard/Android/data/$is/files/moving /data/local/tmp/moving; chmod -R a+rX /data/local/tmp/moving; ls -R /data/local/tmp/moving | head -20"
python3 tools/diagnostic_sf2.py /tmp/moving-font.sf2
adb push /tmp/moving-font.sf2 /data/local/tmp/moving-font.sf2 > /dev/null; adb shell chmod a+r /data/local/tmp/moving-font.sf2
echo "---- the app people have, with two songs ----"
adb install -r -t "$old/app/build/outputs/apk/debug/app-debug.apk"
adb install -r -t "$old/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
half $was org.paw.app.OldSongs#makesSongs /tmp/move-2.txt
sums() { adb shell "cd /sdcard/Documents/$1 && find . -type f ! -name .nomedia -exec sha256sum {} +" | tr -d '\r' | sort -k 2; }
sums VocalAlchemyAlpha > /tmp/before.txt
cat /tmp/before.txt
[ "$(grep -c '\.wav' /tmp/before.txt)" -ge 9 ] || { echo "There is nothing to compare"; failed=1; }
echo "---- the new one beside it ----"
for p in RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $is android.permission.$p; done
# More than once: what goes wrong one time in five goes wrong on somebody's phone.
for round in $(seq 1 "${ROUNDS:-6}"); do
  # Only its songs go. Taken off and put back, or emptied by Android, it would no
  # longer own what it writes: Android tidies up after that in its own time.
  adb shell am force-stop $is; adb shell rm -rf /sdcard/Documents/Deivox; sleep 1
  adb logcat -c
  echo "round $round"
  before=$failed
  half $is org.paw.app.MoveTest#bringsThemOver /tmp/move-3.txt
  adb logcat -d | grep -E "MoveTest|SongRescue|AndroidRuntime: (FATAL|java)|FATAL" | cut -c1-260 | tail -70
  if [ "$failed" != "$before" ]; then adb logcat -d | grep -iE "MediaProvider|ExternalStorage|fuse|anr|slow|StrictMode|lowmemory|vold" | cut -c1-220 | tail -60; break; fi
done
echo "---- every file, there and here ----"
sums Deivox > /tmp/after.txt
sums VocalAlchemyAlpha > /tmp/still.txt
diff /tmp/before.txt /tmp/still.txt && echo "The old app's files are as they were" || failed=1
# What was opened since may have been saved again, so the songs' own lists are compared by the test and everything else here.
if diff <(grep -vE "project\.json|vocal-racks|\.peaks|/cache/" /tmp/before.txt) <(grep -vE "project\.json|vocal-racks|\.peaks|/cache/" /tmp/after.txt); then echo "Every recording came over whole: $(grep -c "\.wav" /tmp/after.txt) of $(grep -c "\.wav" /tmp/before.txt)"; else failed=1; fi
echo "---- and the old app still has its own ----"
half $was org.paw.app.OldSongs#stillHasThem /tmp/move-4.txt
for n in 1-offer 2-folder 3-here 4-south-wicked 4-everything-in-it lost; do adb pull "/sdcard/Android/data/$is/files/move-$n.png" "/tmp/move-$n.png" > /dev/null 2>&1; done
python3 -m pip install -q pillow > /dev/null 2>&1; python3 tools/contact_sheet.py /tmp move
exit $failed
