#!/usr/bin/env bash
# Runs the JVM and Compose tests. When they hang, says what every thread is
# waiting for and ends them, instead of leaving a time limit and no reason.
#   tools/unit_tests.sh [gradle arguments]
set -uo pipefail
cd "$(dirname "$0")/.."
# All of them took 13 min 40 s on January 1, 2027, compiling included, and 840 seconds here ended
# run 53186087327 while it was still drawing. The limit is for a run that hangs, so it stands well past that.
(
  sleep "${STUCK_AFTER:-1500}"
  echo "---- the tests are stuck; where every thread is ----"
  for p in $(jps -l | awk '/GradleWorkerMain/ {print $1}'); do
    jstack -l "$p" | grep -vE "^\s+at (java|jdk|sun)\.(base/)?(java\.util\.concurrent|jdk\.internal)" | head -600
    kill -9 "$p"
  done
) &
watch=$!
./gradlew --no-daemon --max-workers=2 "$@" :app:testDebugUnitTest
code=$?
pkill -P $watch 2>/dev/null; kill $watch 2>/dev/null
exit $code
