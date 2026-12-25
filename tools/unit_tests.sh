#!/usr/bin/env bash
# Runs the JVM and Compose tests. When they hang, says what every thread is
# waiting for and ends them, instead of leaving a time limit and no reason.
#   tools/unit_tests.sh [gradle arguments]
set -uo pipefail
cd "$(dirname "$0")/.."
(
  sleep "${STUCK_AFTER:-840}"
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
