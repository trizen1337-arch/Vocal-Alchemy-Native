#!/usr/bin/env bash
# The Android that Robolectric runs the screen tests on, about 200 MB. Fetched
# here and checked, because Robolectric's own download fails whole test classes
# when it is turned away, and has no time limit when it stands still.
set -eu
v=15-robolectric-12650502-i7
p=org/robolectric/android-all-instrumented/$v
mkdir -p ~/.m2/repository/$p
cd ~/.m2/repository/$p
# Maven Central turns busy addresses away for a while (429), and a build machine
# shares its address. Google keeps an official copy of it.
get() {
  for from in https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2 https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2; do
    curl -fsSL --retry 2 --retry-all-errors --retry-delay 5 --retry-max-time 60 --speed-limit 20000 --speed-time 30 --max-time 300 -o "$1" "$from/$p/$1" && return 0
    echo "Not from $from"
  done
  return 1
}
fits() { [ -s "$1" ] && [ -s "$1.sha512" ] && echo "$(cut -d' ' -f1 "$1.sha512")  $1" | sha512sum -c - ; }
for f in android-all-instrumented-$v.pom android-all-instrumented-$v.jar; do
  fits "$f" && continue  # from the last build
  get "$f.sha512"
  get "$f"
  fits "$f"
done
