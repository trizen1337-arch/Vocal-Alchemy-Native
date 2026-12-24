#!/usr/bin/env bash
set -euo pipefail
abi=$1
remote=/data/local/tmp/va-instrument-test
# Fresh per-run emulator; no existing user/app data or APK involved.
adb shell "mkdir -p $remote/output"
for f in "$abi"/*.so* "$abi/test_instrument" "$abi/test_mix" "$abi/diagnostic.sf2"; do adb push "$f" "$remote/"; done
adb shell "cd $remote && chmod 700 test_instrument test_mix && LD_LIBRARY_PATH=$remote ./test_instrument diagnostic.sf2"
if ! adb shell "cd $remote && LD_LIBRARY_PATH=$remote ./test_mix diagnostic.sf2 output"; then
  adb logcat -d -s libc DEBUG | tail -150 || true
  exit 1
fi
