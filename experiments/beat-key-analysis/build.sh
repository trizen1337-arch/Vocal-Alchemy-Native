#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
root="${1:?usage: build.sh dependency-directory [build-directory]}"
out="${2:-$root/va-beat-build}"
mkdir -p "$out"
root="$(cd "$root" && pwd)"
out="$(cd "$out" && pwd)"
a="$root/aubio"
k="$root/libkeyfinder"
f="$root/fftw-source"
test "$(git -C "$a" rev-parse HEAD)" = 90bd27a23123fcc524c31787c9c8fc0ae4c79378
test "$(git -C "$k" rev-parse HEAD)" = 941e517ebf853c2153a8b9d6efcc0c729199aa0b
test "$(git -C "$f" rev-parse HEAD)" = 7184fc796279cfa70e4ba62519ac2938054584e6
for dir in "$a" "$k" "$f"; do
  test -z "$(git -C "$dir" status --porcelain --untracked-files=no)" || {
    echo "dependency has modified tracked files: $dir" >&2; exit 1;
  }
done
engine="$repo/app/src/main/cpp"
cc="${CC:-cc}"
cxx="${CXX:-c++}"
fftw="${FFTW_LIB:--l:libfftw3.so.3}"
cflags=(-O2 -std=gnu99 -fPIC "-I$a/src" -DHAVE_STDLIB_H -DHAVE_STDIO_H -DHAVE_MATH_H -DHAVE_STRING_H -DHAVE_ERRNO_H -DHAVE_LIMITS_H -DHAVE_STDARG_H -DHAVE_C99_VARARGS_MACROS)
objects=()
# Let aubio use its included Ooura FFT (no ffmpeg/ALSA or other optional codecs).
for src in "$a"/src/*.c "$a"/src/{spectral,tempo,onset,utils,temporal}/*.c; do
  obj="$out/a-$(basename "$src" .c).o"
  "$cc" "${cflags[@]}" -c "$src" -o "$obj"
  objects+=("$obj")
done
# Build KeyFinder's original DSP unchanged. System FFTW 3 ABI for this host.
for src in "$k"/src/*.cpp; do
  obj="$out/k-$(basename "$src" .cpp).o"
  "$cxx" -O2 -std=c++17 -I"$f/api" -c "$src" -o "$obj"
  objects+=("$obj")
done
common=( -O2 -std=c++17 -Wall -Wextra -Werror "-I$engine" "-I$a/src" "-I$k/src" "$here/BeatKeyAnalysis.cpp" "$engine/WavFile.cpp" )
"$cxx" "${common[@]}" "$here/cli.cpp" "${objects[@]}" "$fftw" -pthread -lm -o "$out/va-beat-key"
if [[ -f "$here/test.cpp" ]]; then
  "$cxx" "${common[@]}" "$here/test.cpp" "${objects[@]}" "$fftw" -pthread -lm -o "$out/va-beat-key-test"
fi
