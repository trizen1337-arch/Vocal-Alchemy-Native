#!/usr/bin/env bash
# Driver-free source build: do not ship the official binary's private Oboe.
# This is a build qualification only, no binaries/artifacts/public release.
set -euo pipefail
if [ "$#" != 3 ]; then echo "Usage: $0 NDK_ROOT BUILD_DIR arm64-v8a|x86_64" >&2; exit 2; fi
ndk=$(realpath "$1"); dest=$2; abi=$3
mkdir -p "$dest"; dest=$(realpath "$dest")
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd); c="$root/app/src/main/cpp"
tool="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
case "$abi" in
 arm64-v8a) triplet=arm64-android; triple=aarch64-linux-android; machine=AArch64 ;;
 x86_64) triplet=x64-android; triple=x86_64-linux-android; machine='Advanced Micro Devices X86-64' ;;
 *) exit 2 ;;
esac
export ANDROID_NDK_HOME="$ndk" ANDROID_NDK_ROOT="$ndk"
export VCPKG_MAX_CONCURRENCY=2
# Pinned stable GLib 2.84.2 port and dependency recipes. Static target
# libraries for this test; redistribution requires corresponding source and
# relink/notice review. No binary cache upload.
vref=dd3097e305afa53f7b4312371f62058d2e665320
git init -q "$dest/vcpkg"
git -C "$dest/vcpkg" remote add origin https://github.com/microsoft/vcpkg.git
git -C "$dest/vcpkg" fetch --depth 1 origin "$vref"
git -C "$dest/vcpkg" checkout --detach FETCH_HEAD
test "$(git -C "$dest/vcpkg" rev-parse HEAD)" = "$vref"
"$dest/vcpkg/bootstrap-vcpkg.sh" -disableMetrics
export VCPKG_ROOT="$dest/vcpkg"
"$VCPKG_ROOT/vcpkg" install "glib:$triplet" --classic --clean-after-build --disable-metrics --binarysource=clear
prefix="$VCPKG_ROOT/installed/$triplet"
export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig:$prefix/share/pkgconfig"
export PKG_CONFIG_PATH="$PKG_CONFIG_LIBDIR"
# Retrieve source code, NOT upstream bundled SoundFonts, MIDI or test audio.
# Partial sparse checkout only source/build/docs. No test music is needed.
fref=8a76c4f8c1cfa1476bbb3106dbfae5a6fc047fff
git init -q "$dest/fluidsynth"
git -C "$dest/fluidsynth" remote add origin https://github.com/FluidSynth/fluidsynth.git
git -C "$dest/fluidsynth" config remote.origin.promisor true
git -C "$dest/fluidsynth" config remote.origin.partialclonefilter blob:none
git -C "$dest/fluidsynth" sparse-checkout init --no-cone
git -C "$dest/fluidsynth" sparse-checkout set --no-cone '/*' '!/sf2/' '!/test/' '!/test-android/' '!/doc/android/' '!*.mid' '!*.midi' '!*.sf2' '!*.sf3' '!*.wav' '!*.mp3' '!*.ogg' '!*.flac'
git -C "$dest/fluidsynth" fetch --depth 1 --filter=blob:none origin "$fref"
git -C "$dest/fluidsynth" checkout --detach FETCH_HEAD
test "$(git -C "$dest/fluidsynth" rev-parse HEAD)" = "$fref"
# v2.4.4 unconditionally includes upstream tests even with BUILD_TESTING=OFF.
# We deliberately omit upstream media fixtures. Patch only that configure
# entry; our independent instrument and mixer checks below still run.
python3 - "$dest/fluidsynth/CMakeLists.txt" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
s = p.read_text()
old = "add_subdirectory ( test )"
assert s.count(old) == 1, "Upstream test target changed"
p.write_text(s.replace(old, "# Upstream fixture tests excluded from this media-free qualification"))
PY
cmake -S "$dest/fluidsynth" -B "$dest/build" -G Ninja \
 -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$VCPKG_ROOT/scripts/buildsystems/vcpkg.cmake" \
 -DVCPKG_CHAINLOAD_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
 -DVCPKG_TARGET_TRIPLET="$triplet" -DVCPKG_HOST_TRIPLET=x64-linux \
 -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_shared \
 -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
 -DBUILD_SHARED_LIBS=ON -DBUILD_TESTING=OFF -Denable-floats=ON \
 -Denable-oboe=OFF -Denable-opensles=OFF -Denable-openmp=OFF -Denable-network=OFF \
 -Denable-alsa=OFF -Denable-jack=OFF -Denable-oss=OFF -Denable-pulseaudio=OFF \
 -Denable-pipewire=OFF -Denable-portaudio=OFF -Denable-aufile=OFF \
 -Denable-sdl2=OFF -Denable-sdl3=OFF -Denable-ladspa=OFF -Denable-midishare=OFF \
 -Denable-libinstpatch=OFF -Denable-libsndfile=OFF -Denable-dbus=OFF -Denable-readline=OFF \
 -Denable-systemd=OFF -Denable-threads=OFF
cmake --build "$dest/build" --target libfluidsynth --parallel 2
out="$dest/run";mkdir -p "$out"
lib="$(find "$dest/build" -type f -name 'libfluidsynth.so*' | head -1)"
test -n "$lib"; cp "$lib" "$out/libfluidsynth.so"
"$tool/llvm-readelf" -h "$out/libfluidsynth.so" | grep -F "$machine"
"$tool/llvm-readelf" -d "$out/libfluidsynth.so"
# Refuse a second driver, network/media dependency, libomp, or other
# dynamic dependency that was supposed to be removed. This is the key gate.
if "$tool/llvm-readelf" -d "$out/libfluidsynth.so" | grep NEEDED | grep -Ei 'oboe|OpenSLES|libomp|sndfile|instpatch|alsa|jack|pulse|pipewire'; then
  echo "Forbidden backend dependency in the driver-free library" >&2; exit 1
fi
# Android may embed a versioned SONAME; normalize packaging using the
# actual runtime name for this test rather than assuming it.
soname=$("$tool/llvm-readelf" -d "$out/libfluidsynth.so" | sed -n 's/.*Library soname: \[\(.*\)\]/\1/p')
if [ -n "$soname" ] && [ "$soname" != libfluidsynth.so ]; then cp "$out/libfluidsynth.so" "$out/$soname"; fi
cp "$ndk/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$triple/libc++_shared.so" "$out/"
"$tool/llvm-readelf" -lW "$out/libfluidsynth.so" | grep LOAD
# Use configured source headers.
includes=(-I"$dest/build/include" -I"$dest/fluidsynth/include")
cc="$tool/${triple}31-clang";cxx="$tool/${triple}31-clang++"
"$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$out/deess.o"
"$cc" -std=gnu11 -O2 -I"$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$out/warm.o"
ebu="$c/mastering/libebur128/ebur128"
"$cc" -std=gnu11 -O2 -I"$ebu/queue" -c "$ebu/ebur128.c" -o "$out/ebu.o"
common=(-std=c++17 -O2 "${includes[@]}" -I"$c" -L"$out" "-Wl,-rpath-link,$out" -Wl,--no-undefined)
"$cxx" "${common[@]}" "$here/Instrument.cpp" "$here/test.cpp" -lfluidsynth -o "$out/test_instrument"
"$cxx" "${common[@]}" -DVA_OFFLINE_ONLY "$here"/{Instrument,FrozenInstrument,mix_session_test}.cpp \
 "$c"/{MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp \
 "$c/effects/BuiltinEffects.cpp" "$c/effects/tap/VocalTapEffects.cpp" "$out"/{deess,warm,ebu}.o -lfluidsynth -ldl -lm -o "$out/test_mix"
for exe in test_instrument test_mix; do "$tool/llvm-readelf" -h "$out/$exe" | grep -F "$machine"; done
python3 "$here/diagnostic_sf2.py" "$out/diagnostic.sf2"
