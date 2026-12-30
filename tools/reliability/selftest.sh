#!/usr/bin/env bash
# Does the suite notice? Breaks copies of this checkout's engine in four ways and
# expects each to be caught. About a minute.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
python3 - "$here/../../app/src/main/cpp" "$t" <<'PY'
import shutil, sys
take = 'if (mRecRing->write(mInBuf.data(), frames * mInBytesPerFrame)) {'
hear = '    mMonitor.push(mInFloat.data(), got);'
lost = 'void AudioEngine::noteStreamLoss() {'
for name, a, b in (
    ('doubled', take, 'static int n = 0; if (++n % 20000 == 0 && frames > 48) std::memmove(mInBuf.data() + 48 * mInBytesPerFrame, mInBuf.data() + 47 * mInBytesPerFrame, mInBytesPerFrame);\n    ' + take),
    ('lost', take, 'static int n = 0; if (++n % 20000 == 0) mRecFramesCaptured.fetch_add(frames); else ' + take),
    ('allocates', lost, lost + '\n    { auto* p = new char[65536]; std::memset(p, 1, 65536); asm volatile("" : : "r"(p)); }'),
    ('slow', hear, hear + '\n    { volatile double x = 1; for (int i = 0; i < 700000; ++i) x = x * 1.0000001; }')):
    to = f'{sys.argv[2]}/{name}/app/src/main/cpp'
    shutil.copytree(sys.argv[1], to)
    s = open(to + '/AudioEngine.cpp').read()
    assert s.count(a) == 1, f'{name}: the place to break has moved'
    open(to + '/AudioEngine.cpp', 'w').write(s.replace(a, b))
PY
one() { "$here/build.sh" "$t/$1" "$t/$1/b" > /dev/null 2>&1; local n=$1; shift
  if "$t/$n/b/reliability" "$@" "dir=$t" > "$t/$n.txt" 2>&1; then echo "MISSED $n"; else echo "caught $n: $(grep -m1 -E 'RESULT FAIL|RT|realtime|callback' "$t/$n.txt" | cut -c1-200)"; fi; }
{ one doubled long minutes=3 speed=12 & one lost long minutes=3 speed=12 & one allocates unplug rounds=20 & one slow long minutes=0.5 speed=1 & wait; } | tee "$t/all.txt"
[ "$(grep -c ^caught "$t/all.txt")" = 4 ]
