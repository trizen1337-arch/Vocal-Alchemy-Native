#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
b="$(mktemp -d)"
trap 'rm -rf "$b"' EXIT
v=third_party/speexdsp
cflags=(-std=c99 -O2 -g -DFLOATING_POINT -DUSE_SMALLFT -DEXPORT= -I"$v/include" -I"$v/libspeexdsp")
cppflags=(-std=c++17 -O2 -g -Wall -Wextra -Werror -I"$v/include" -I"$v/libspeexdsp")
if [[ "${SANITIZE:-0}" == 1 ]]; then
    extra=(-fsanitize=address,undefined -fno-omit-frame-pointer)
    cflags+=("${extra[@]}")
    cppflags+=("${extra[@]}")
fi
for f in mdf fftwrap smallft; do
    "${CC:-cc}" "${cflags[@]}" -c "$v/libspeexdsp/$f.c" -o "$b/$f.o"
done
"${CXX:-c++}" "${cppflags[@]}" speaker_cleanup.cpp calibrated_fir.cpp test_speaker_cleanup.cpp "$b/"*.o -lm -o "$b/tests"
"$b/tests"
