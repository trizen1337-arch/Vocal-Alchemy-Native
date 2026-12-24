#!/usr/bin/env bash
# Compile actual adapter, native renderer and tests into ARM64 and x86_64
# Android executables. No APK, signing, release, or sample-bank distribution.
set -euo pipefail
if [ "$#" != 2 ]; then echo "Usage: $0 NDK_ROOT BUILD_DIR" >&2; exit 2; fi
ndk=$(realpath "$1"); dest=$2
mkdir -p "$dest"; dest=$(realpath "$dest")
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
c="$root/app/src/main/cpp"
tool="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -x "$tool/aarch64-linux-android31-clang++" ]
asset=https://github.com/FluidSynth/fluidsynth/releases/download/v2.4.4/fluidsynth-2.4.4-android24.zip
# The official 2.4.4 asset predates GitHub's reported SHA256 digests; record
# the downloaded checksum for this test run, do NOT assert a pre-known digest.
curl --fail --location --retry 3 --retry-all-errors --max-time 180 "$asset" -o "$dest/upstream.zip"
# Compare against the observed first qualification-run SHA-256; upstream
# metadata had no published digest, so this pins reproducibility, not upstream
# signature verification.
echo 'ceb6e508b30757d3058013677e540555ecec858c495480e4e26e911a72240147  '"$dest/upstream.zip" | sha256sum -c
"$here/fetch-headers.sh" "$dest/headers"
# Extract ONLY native shared libraries and print their archive paths.
python3 - "$dest" <<'PY'
import pathlib, re, sys, zipfile
d=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(d/'upstream.zip') as z:
    for abi,aliases in [('arm64-v8a',{'arm64-v8a','arm64','aarch64'}),('x86_64',{'x86_64','x86-64'})]:
        out=d/abi;out.mkdir(exist_ok=True)
        for rel in z.infolist():
            p=pathlib.PurePosixPath(rel.filename)
            if not aliases.intersection(p.parts[:-1]) or not re.match(r'^lib[A-Za-z0-9_.+-]+\.so(?:\.\d+)*$',p.name):continue
            if rel.file_size>128*1024*1024: raise ValueError("Unexpected library size")
            target=out/p.name
            data=z.read(rel)
            if target.exists() and target.read_bytes()!=data: raise ValueError("Conflicting ABI library "+str(target))
            target.write_bytes(data)
            print(abi,rel.filename,rel.file_size)
        if not (out/'libfluidsynth.so').exists():raise ValueError("Missing libfluidsynth.so "+abi)
PY
for abi in arm64-v8a x86_64; do
    if [ "$abi" = arm64-v8a ]; then triple=aarch64-linux-android; machine=AArch64; else triple=x86_64-linux-android; machine='Advanced Micro Devices X86-64'; fi
    cc="$tool/${triple}31-clang"; cxx="$tool/${triple}31-clang++"
    out="$dest/$abi"
    lib="$out/libfluidsynth.so"
    "$tool/llvm-readelf" -h "$lib" | grep -F "$machine"
    "$tool/llvm-readelf" -d "$lib" | grep -E 'NEEDED|SONAME' || true
    # Use the NDK runtime matching our compiled code; any archive runtime is
    # superseded here, only for test. Final app must audit all shipped libraries.
    cp "$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$triple/libc++_shared.so" "$out/"
    # Official FluidSynth binary also has a dynamic OpenMP dependency which
    # is not in its release ZIP. Match architecture against NDK runtime.
    omp=""
    while IFS= read -r candidate; do
        if "$tool/llvm-readelf" -h "$candidate" | grep -Fq "$machine"; then omp="$candidate"; break; fi
    done < <(find "$ndk/toolchains/llvm/prebuilt/linux-x86_64/lib" -name libomp.so -type f)
    test -n "$omp"
    cp "$omp" "$out/libomp.so"
    "$tool/llvm-readelf" -h "$out/libomp.so" | grep -F "$machine"
    "$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$out/deess.o"
    "$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$out/warm.o"
    ebu="$c/mastering/libebur128/ebur128"
    "$cc" -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o "$out/ebu.o"
    common=(-std=c++17 -O2 -I"$dest/headers/include" -I"$c" -L"$out" "-Wl,-rpath-link,$out" -Wl,--no-undefined)
    "$cxx" "${common[@]}" "$here/Instrument.cpp" "$here/test.cpp" -lfluidsynth -o "$out/test_instrument"
    "$cxx" "${common[@]}" -DVA_OFFLINE_ONLY "$here"/{Instrument,FrozenInstrument,mix_session_test}.cpp \
        "$c"/{MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp \
        "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "$out"/{deess,warm,ebu}.o -lfluidsynth -ldl -lm -o "$out/test_mix"
    for exe in test_instrument test_mix; do "$tool/llvm-readelf" -h "$out/$exe" | grep -F "$machine"; done
    python3 "$here/diagnostic_sf2.py" "$out/diagnostic.sf2"
done
