#!/usr/bin/env bash
# The Android that Robolectric runs the screen tests on, about 200 MB. Fetched
# here and checked, because Robolectric's own download fails whole test classes
# when it is turned away, and has no time limit when it stands still.
set -eu
v=15-robolectric-12650502-i7
p=org/robolectric/android-all-instrumented/$v
mkdir -p ~/.m2/repository/$p
cd ~/.m2/repository/$p
get() {
  curl -fsSL --retry 10 --retry-all-errors --retry-delay 15 --speed-limit 20000 --speed-time 30 -o "$1" "https://repo1.maven.org/maven2/$p/$1" \
    || curl -fsSL --retry 10 --retry-all-errors --retry-delay 15 --speed-limit 20000 --speed-time 30 -o "$1" "https://repo.maven.apache.org/maven2/$p/$1"
}
for f in android-all-instrumented-$v.pom android-all-instrumented-$v.jar; do
  get "$f.sha512"
  get "$f"
  echo "$(cut -d' ' -f1 "$f.sha512")  $f" | sha512sum -c -
done
