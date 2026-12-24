#!/usr/bin/env bash
# Download the exact upstream header source, not a random binary.
# This is optional: prefer installing a matching FluidSynth 2.4.4 dev package.
set -euo pipefail
if [ "$#" -ne 1 ]; then echo "Usage: $0 EMPTY_DEPENDENCY_DIR" >&2; exit 2; fi
dir=$1
if [ -e "$dir" ]; then echo "Choose a new dependency directory" >&2; exit 2; fi
mkdir -p "$dir"
dir=$(cd "$dir" && pwd)
ref=8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff
git init -q "$dir/source"
git -C "$dir/source" remote add origin https://github.com/FluidSynth/fluidsynth.git
git -C "$dir/source" fetch --depth 1 origin "$ref"
git -C "$dir/source" checkout --detach FETCH_HEAD
test "$(git -C "$dir/source" rev-parse HEAD)" = "$ref"
mkdir -p "$dir/include/fluidsynth"
cp "$dir/source"/include/fluidsynth/*.h "$dir/include/fluidsynth/"
sed 's/#cmakedefine01 BUILD_SHARED_LIBS/#define BUILD_SHARED_LIBS 1/' "$dir/source/include/fluidsynth.cmake" > "$dir/include/fluidsynth.h"
sed -e 's/@FLUIDSYNTH_VERSION@/2.4.4/g' -e 's/@FLUIDSYNTH_VERSION_MAJOR@/2/g' -e 's/@FLUIDSYNTH_VERSION_MINOR@/4/g' -e 's/@FLUIDSYNTH_VERSION_MICRO@/4/g' "$dir/source/include/fluidsynth/version.h.in" > "$dir/include/fluidsynth/version.h"
echo "Headers ready at $dir/include; this does not build or install a library."
