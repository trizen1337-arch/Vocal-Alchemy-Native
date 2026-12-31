"""Made-up music for the test server: drums from the app's own kits, a bass, chords
and a tune, all counted out here, so that the songs of the invented town can be heard.
  python3 -I sounds.py jobs.json   [{file, ms, bpm, seed, from?, like?, wav?}] -> prints {file: {bytes, peaks}}
Needs numpy and ffmpeg."""
import json, os, subprocess, sys, wave
import numpy as np
R = 48000
KITS = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../../../app/src/main/assets/kits')
NAMES = ['trap-1', 'boom-bap-1', 'lofi-1', 'drill-1', 'rnb-1', 'heavy-1', 'club-1', 'beatbox-1', 'human-body-1']
CHORDS = [[0, 3, 7], [8, 12, 15], [3, 7, 10], [10, 14, 17]], [[0, 3, 7], [5, 8, 12], [8, 12, 15], [7, 10, 14]], [[0, 3, 7], [10, 14, 17], [8, 12, 15], [10, 14, 17]]

def sound(kit, i):
    with wave.open(f'{KITS}/{kit}/{i:02}.wav') as w:
        a = np.frombuffer(w.readframes(w.getnframes()), np.int16).reshape(-1, w.getnchannels()).mean(1)
    return a / 32768

def tone(f, n, shape, rise=0.01, fall=0.2):
    t = np.arange(n) / R
    a = sum(np.sin(2 * np.pi * f * k * t) * v for k, v in shape)
    env = np.minimum(1, t / rise) * np.minimum(1, (n / R - t).clip(0) / fall)
    return a * env

def song(ms, bpm, seed):
    r, beat = np.random.default_rng(seed), 60 / bpm * R
    n = int(ms * R / 1000); out = np.zeros(n + 4 * R)
    def put(a, at, v):
        at = int(at)
        if at < n: out[at:at + len(a)] += a[:len(out) - at] * v
    kick, clap, hat = (sound(NAMES[seed % len(NAMES)], i) for i in (0, 1, 3))
    root, chords = 33 + int(r.integers(0, 8)), CHORDS[seed % 3]
    hz = lambda m: 440 * 2 ** ((m - 69) / 12)
    kicks = sorted({0, 10, *r.choice([3, 6, 7, 11, 14], 2, replace=False)})
    tune = [int(r.integers(0, 3)) if r.random() < 0.55 else None for _ in range(16)]
    for bar in range(int(n / (4 * beat)) + 1):
        at, c = bar * 4 * beat, chords[bar % 4]
        part = (bar // 8) % 4                       # opening, verse, hook, verse
        for m in c: put(tone(hz(root + 24 + m), int(4 * beat), [(1, 1), (2, .3), (3, .1)], .08, .5), at, .055)
        if bar >= 4:
            for s in kicks: put(kick, at + s * beat / 4, .75); put(tone(hz(root + c[0] % 12), int(beat * .9), [(1, 1), (2, .25)], .005, .25), at + s * beat / 4, .3)
            for s in (4, 12): put(clap, at + s * beat / 4, .55)
            for s in range(0, 16, 1 if part == 2 else 2): put(hat, at + s * beat / 4, .16 + .1 * (s % 4 == 0))
        if part in (0, 2):
            for s, x in enumerate(tune):
                if x is not None: put(tone(hz(root + 36 + c[x]), int(beat * .5), [(1, 1), (3, .2)], .005, .3), at + s * beat / 4, .12)
    out = out[:n]; out[-2 * R:] *= np.linspace(1, 0, min(2 * R, n))
    return np.tanh(out * 1.3) * .85

def main(jobs):
    said, made = {}, {}
    for j in jobs:
        like = (j['ms'], j['bpm'], j['seed']) if 'like' not in j else tuple(j['like'])
        if like not in made: made[like] = song(*like)
        a = made[like]
        if 'like' in j: a = a[int(j.get('from', 0) * R / 1000):][:int(j['ms'] * R / 1000)]
        pcm = (a * 32000).astype('<i2').tobytes()
        os.makedirs(os.path.dirname(j['file']), exist_ok=True)
        how = ['-c:a', 'pcm_s16le', '-ar', '48000', '-f', 'wav'] if j.get('wav') else ['-c:a', 'libopus', '-b:a', '64k', '-f', 'ogg']
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 's16le', '-ar', str(R), '-ac', '1', '-i', '-', '-map_metadata', '-1', *how, j['file']], input=pcm, check=True)
        loud = np.array([np.sqrt((x ** 2).mean()) for x in np.array_split(a, 120)])
        said[j['file']] = {'bytes': os.path.getsize(j['file']), 'peaks': ''.join('0123456789abcdefghijklmnopqrstuvwxyz'[int(v)] for v in (loud / loud.max() * 35))}
    print(json.dumps(said))
main(json.load(open(sys.argv[1])))
