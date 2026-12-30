#!/usr/bin/env bash
# Are the fixes really held by the branch's own checks? Takes each engine fix out
# of a copy of the checkout and expects tools/smart_input_verification.cpp to fail.
#   tools/reliability/remediation_mutants.sh <checkout with the fixes>
set -euo pipefail
app="$(cd "$1" && pwd)"; t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
c="$app/app/src/main/cpp"; e="$c/mastering/libebur128/ebur128"
gcc -std=gnu11 -O2 "-I$c/effects" -c "$c/effects/tap/TapDeEsserAdapter.c" -o "$t/1.o"; gcc -std=gnu11 -O2 "-I$c/effects" -c "$c/effects/tap/TapTubeWarmthAdapter.c" -o "$t/2.o"; gcc -std=gnu11 -O2 "-I$e/queue" -c "$e/ebur128.c" -o "$t/3.o"
python3 - "$c" "$t" <<'PY'
import shutil, sys
H, D, E = 'InputCalibration.h', 'AudioDiagnostics.h', 'AudioEngine.cpp'
for name, file, a, b in (
    ('none', H, 'namespace InputCalibration', 'namespace InputCalibration'),
    ('SI-1', H, ' && out.signal.headroomDb() >= 12)', ')'),
    ('SI-2', E, 'mCalibrationLostVersion.store(inputCalibrationVersion(), std::memory_order_release);', ';'),
    ('SI-3', D, ' || f == oboe::AudioFormat::Float || f == oboe::AudioFormat::I32)', ')'),
    ('SI-4', H, 'if (!out.selected) continue;', ''),
    ('SI-5', E, '[&](const auto& track) { return hearsLive(*track.second); }', '[&](const auto&) { return false; }'),
    ('SI-6', E, 'mInputXrunsTrustworthy = mInStream->reportsInputXruns();', 'mInputXrunsTrustworthy = true;'),
    ('SI-7', H, 'if (window.bytes / stride < size_t(rate) * 2) return total.acRms;', 'return total.acRms;'),
    ('SI-9', H, 'out.quiet.peak > 0 ? Advice::RetryPerformance : Advice::CheckInput', 'Advice::CheckInput')):
    shutil.copytree(sys.argv[1], f'{sys.argv[2]}/{name}')
    p = f'{sys.argv[2]}/{name}/{file}'; s = open(p).read()
    assert a in s, f'{name}: the fix has moved'
    open(p, 'w').write(s.replace(a, b, 1))
PY
one() { local d="$t/$1"
  g++ -std=c++17 -O1 -w -pthread "-I$app/tools/fakes" "-I$d" "$app/tools/smart_input_verification.cpp" "$d"/{AudioEngine,LatencyProbe,RtCheck,Peaks,MasteringMeter,WavFile,Timeline,EffectHost,Mixdown,Sampler}.cpp "$d/effects/BuiltinEffects.cpp" "$d/effects/tap/VocalTapEffects.cpp" "$t"/[123].o -ldl -lm -o "$d/run" || { echo "$1: didn't build"; return; } }
# One after the other: they keep their takes under the same names in /tmp.
try() { local d="$t/$1"; [ -x "$d/run" ] || return 0
  if (cd "$d" && timeout 60 ./run > out.txt 2> err.txt); then echo "$1 taken out: the checks still pass"; else echo "$1 taken out: caught by \"$(grep -m1 FAIL "$d/err.txt" | sed 's/FAIL *//')\""; fi; }
all="none SI-1 SI-2 SI-3 SI-4 SI-5 SI-6 SI-7 SI-9"
for m in $all; do while [ "$(jobs -rp | wc -l)" -ge "$(nproc)" ]; do wait -n; done; one $m & done; wait
for m in $all; do try $m; done
