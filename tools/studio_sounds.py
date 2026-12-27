#!/usr/bin/env python3
"""Adds the third set to the starter font, behind the recorded ones: what trap, drill, lo-fi and slow jams are made of.

Recorded, all CC0 1.0 (public domain):
  VCSL, Versilian Studios           github.com/sgossner/VCSL        Steinway B, concert harp, hand chimes, kalimbas,
                                                                    ocarina, vibraphone, TX81Z electric piano
  VSCO 2 Community Edition          github.com/sgossner/VSCO-2-CE   flute, short and plucked strings, brass
Computed here from sines, saws and noise: the 808s, the bass, the pluck, the pads, the top of the bells, the vinyl.

  python3 tools/studio_sounds.py <folder with the clones> app/src/main/assets/starter.sf2

Songs name a sound by its number: these come after the 70 of tools/starter_sounds.py and tools/recorded_sounds.py, in the
order below, and what comes later goes to the end. Run again, it puts its own in anew and leaves the others byte for byte;
after tools/recorded_sounds.py it has to be run again. The clones need the files checked out. numpy, scipy, soundfile.

Two sounds whose name starts with "Slide 808" are played by the synth as one voice: a note that starts before the last one
has ended doesn't strike again, the pitch goes there (Instrument.cpp)."""
import glob, json, os, re, struct, sys
import numpy as np, soundfile as sf
from math import log2
from scipy import signal
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from starter_sounds import gen, value, name20, chunk, listchunk, G
from recorded_sounds import note_of, chunks, NOTES
BEFORE = 70
SRC, FONT = sys.argv[1], sys.argv[2]
VCSL, VSCO = f'{SRC}/VCSL', f'{SRC}/VSCO-2-CE'
R = 48000
rng = np.random.default_rng(2027)
hz = lambda m: 440 * 2 ** ((m - 69) / 12)

# ---------------------------------------------------------------- tools --
def two(x): return x if x.ndim == 2 else np.stack([x, x], 1)
def sos(x, kind, f, order=2): return signal.sosfilt(signal.butter(order, np.minimum(np.array(f) / (R / 2), .98), kind, output='sos'), x, axis=0)
def shelf(x, f, db, high=True):
    y = sos(x, 'high' if high else 'low', f, 1); return x + y * (10 ** (db / 20) - 1)
def rms(x): return np.sqrt(np.mean(x ** 2) + 1e-20)
def load(path):
    x, r = sf.read(path, always_2d=True)
    return signal.resample_poly(x, 160, 147, axis=0) if r == 44100 else x
def start(x, held=False):
    """From where the note speaks."""
    n = R // 250; e = np.sqrt(np.convolve((x ** 2).mean(1), np.ones(n) / n, 'same')); top = np.percentile(e[:R * 3], 98)
    i = int(np.argmax(e > top * (.25 if held else .06))); return x[max(0, i - int(R * (.010 if held else .003))):]
def heard(x, near, wide=1.6, held=False):
    m = x.mean(1); m = m if len(m) > R * 1.2 else np.concatenate([m, np.zeros(int(R * 1.2) - len(m))])
    return note_of(m, R, near - wide, near + wide, *((.27, .3) if held else (.02, .35)))
def strongest(x, near, wide=1.6):
    """For what is struck and rings with tones that fit nothing: the strongest one around where the note should be."""
    m = x[:R].mean(1); s = np.abs(np.fft.rfft(m * np.hanning(len(m)), 1 << 18)); f = np.fft.rfftfreq(1 << 18, 1 / R); k = (f > hz(near - wide)) & (f < hz(near + wide)); return 69 + 12 * log2(f[k][np.argmax(s[k])] / 440)
def stop(x, part=.45): n = int(len(x) * part); x = x.copy(); x[-n:] *= (np.linspace(1, 0, n) ** 1.5)[:, None]; return x
def rise(x, ms=1.5): n = int(R * ms / 1000); x = x.copy(); x[:n] *= np.linspace(0, 1, n)[:, None]; return x
def wide(x, by):
    m = x.mean(1, keepdims=True); return m + (x - m) * by

class Zone:
    """One recorded or computed note: stereo at 48 kHz, its pitch, and a loop in seconds if it is held."""
    def __init__(self, root, pitch, x, loop=None): self.root, self.pitch, self.x, self.loop = root, pitch, two(x), loop

# ------------------------------------------------------------- recorded --
def named(path):
    m = re.search(r'(?:^|_)([A-Ga-g])([#b]?)(-?\d)(?:_|\.|v)', os.path.basename(path)); return NOTES[m[1].lower()] + (m[2] == '#') - (m[2] == 'b') + 12 * int(m[3]) + 12
def choose(files, up, every, low, high):
    out = {}
    for f in sorted(files): out.setdefault(named(f) + 12 * up, f)
    keep, last = [], -99
    for m in sorted(out):
        if low <= m <= high and m - last >= every: keep.append((m, out[m])); last = m
    return keep
def notes(pattern, up, every, low, high, do=lambda x, m: x, held=False, struck=False):
    out = []
    files = glob.glob(pattern.replace('[', '[[]') if '[[' in pattern else pattern); assert files, pattern
    for m, f in choose(files, up, every, low, high):
        x = start(load(f), held); at = strongest(x, m) if struck else heard(x, m, held=held); assert at is not None and abs(at - m) < 1.3, (f, m, at)
        out.append(Zone(m, at, do(x[:R * 6] / (np.abs(x).max() + 1e-9), m)))
    return out
def also(zones, others, much, late=0):
    """Another player on each note, tuned to the first."""
    for z in zones:
        o = min(others, key=lambda q: abs(q.root - z.root)); y = signal.resample(o.x, int(len(o.x) * 2 ** ((o.pitch - z.pitch) / 12)))
        y = np.concatenate([np.zeros((int(late * R), 2)), y]); y = y / rms(y[:R // 3]) * rms(z.x[:R // 3]) * much; n = max(len(y), len(z.x))
        z.x = np.pad(z.x, ((0, n - len(z.x)), (0, 0))) + np.pad(y, ((0, n - len(y)), (0, 0)))
    return zones
def grand():
    # Two strokes on top of each other: the softer one has the body, the harder one the edge.
    S = f'{VCSL}/Chordophones/Zithers/Grand Piano, Steinway B/Sus/*'
    # Miked from inside it is wider than any piano is from a chair.
    both = also(notes(S + '_vl2_rr1.wav', 0, 6, 33, 92, struck=True), notes(S + '_vl3_rr1.wav', 0, 6, 33, 92, struck=True), .55)
    for z in both: z.x = wide(z.x, .62)
    return both
def harp(): return notes(f'{VCSL}/Chordophones/Composite Chordophones/Concert Harp/*_mf*.wav', 0, 5, 36, 92)
def thumb():
    # Its overtones fit nothing: the note is the strongest tone. The keys of a kalimba are where its maker liked them, so
    # each is put on the nearest note, and there are plenty of them.
    out = {}
    for f in sorted(glob.glob(f'{VCSL}/Idiophones/Plucked Idiophones/Kalimba, Tanzania/*.wav')):
        x = start(load(f)); at = strongest(x, 66, 20)
        if abs(at - named(f) - 12) < 1.6: out[round(at)] = Zone(round(at), at, shelf(x, 3000, -3) / np.abs(x).max())
    keep = []
    for m in sorted(out):
        if not keep or m - keep[-1].root >= 3: keep.append(out[m])
    return keep
def ocarina(): return notes(f'{VCSL}/Aerophones/Edge-blown Aerophones/Ocarina, Typical/Sustains/SusVib/*.wav', OCARINA_UP, 4, 55, 90, held=True)
def vibes(): return notes(f'{VCSL}/Idiophones/Struck Idiophones/Vibraphone/Soft Mallets/*_v2_*.wav', VIBES_UP, 5, 48, 90, struck=True)
def tines(): return notes(f'{VCSL}/Electrophones/TX81Z/FM Piano/*_vl2.wav', TINES_UP, 6, 34, 92)
def flute(): return notes(f'{VSCO}/Woodwinds/Flute/susvib/*_v1_1.wav', 1, 4, 58, 92, lambda x, m: shelf(x, 5000, -2), held=True)
def chimes(): return notes(f'{VCSL}/Idiophones/Struck Idiophones/Hand Chimes/*.wav', CHIMES_UP, 4, 48, 90, struck=True)
def short(what, v, hold):
    """A whole section: violins over violas over cellos over a bass, each where it plays."""
    V = f'{VSCO}/Strings'
    if what == 'spic': sets = [(f'{V}/Violin Section/Spic/*_v2_rr1.wav', 1, 67, 90), (f'{V}/Viola Section/spic/*_v2_rr1.wav', 1, 55, 66), (f'{V}/Cello Section/spic/*_v2_RR1.wav', 1, 38, 54)]
    else: sets = [(f'{V}/Violin Section/Pizz/*_v2_rr1.wav', 1, 67, 90), (f'{V}/Viola Section/pizz/*_v2_rr1.wav', 1, 55, 66), (f'{V}/Cello Section/pizzT/*_v2_RR1.wav', 1, 38, 54)]
    out = [z for p, up, lo, hi in sets for z in notes(p, up, 5, lo, hi, lambda x, m: shelf(wide(x, 1.15), 3500, v), struck=True)]
    return sorted(out, key=lambda z: z.root)
def hits():
    low = notes(f'{VSCO}/Brass/Tuba/stac/*_v2_rr1_Sum.wav', 1, 4, 34, 50, struck=True); mid = notes(f'{VSCO}/Brass/Tenor Trombone/stac/*_v4_rr1.wav', 1, 4, 40, 66, struck=True); horn = notes(f'{VSCO}/Brass/F Horn/stac/*_v3_rr1.wav', 1, 4, 40, 74, struck=True)
    top = also([z for z in mid], horn, .7); bottom = also([z for z in low if z.root < top[0].root - 2], mid, .6)
    return bottom + top

# ------------------------------------------------------------- computed --
def T(sec): return np.arange(int(sec * R)) / R
def ex(t, tau): return np.exp(-t / tau)
def over(x, f):
    """Bent at four times the rate, so that nothing folds back."""
    return signal.resample_poly(f(signal.resample_poly(x, 4, 1, axis=0)), 1, 4, axis=0)[:len(x)]
def saw(f, t, phase, width=None):
    """A band-limited saw, or with [width] a pulse, of a pitch that may move."""
    dt = np.broadcast_to(f, t.shape) / R; p = (phase + np.cumsum(dt)) % 1.0
    def edge(p):
        y = np.zeros_like(p); a = p < dt; b = p > 1 - dt; u = p[a] / dt[a]; y[a] = u + u - u * u - 1; u = (p[b] - 1) / dt[b]; y[b] = u * u + u + u + 1; return y
    x = 2 * p - 1 - edge(p)
    if width is None: return x
    q = (p + width) % 1.0; return x - (2 * q - 1 - edge(q))
def ladder(x, cut, q=.0):
    """A low-pass of 24 dB whose corner moves: [cut] in Hz for every sample."""
    y = np.empty_like(x); B = 32; zi = [np.zeros((1, 2, x.shape[1])) for _ in range(2)]
    for i in range(0, len(x), B):
        c = float(np.clip(cut[i], 30, 18000)); part = x[i:i + B]
        for k, res in enumerate((.54, 1.31 + q)):
            w = 2 * np.pi * c / R; a = np.sin(w) / (2 * res); cs = np.cos(w); s = np.array([[(1 - cs) / 2, 1 - cs, (1 - cs) / 2, 1 + a, -2 * cs, 1 - a]]) / (1 + a); part, zi[k] = signal.sosfilt(s, part, axis=0, zi=zi[k])
        y[i:i + B] = part
    return y
def eight08(dirty):
    """Long and round, with enough over the sub for a phone to say which note it is."""
    out = []
    for m in (30, 38, 46):
        t = T(3.3); f = hz(m) * (1 + 1.9 * ex(t, .009) + .22 * ex(t, .045)); p = 2 * np.pi * np.cumsum(f) / R
        a = np.where(t < .07, 1, ex(t - .07, 1.25)) * np.minimum(1, t / .0008)
        if dirty: x = over(np.sin(p) * a, lambda v: .75 * np.tanh(5.5 * v + .5) - .75 * np.tanh(.5) + .25 * np.sin(2.6 * np.tanh(3 * v))); x = sos(x, 'low', 2600, 2) * (.35 + .65 * a ** .5)
        else: x = over(np.sin(p) * a, lambda v: np.tanh(2.3 * v + .22) - np.tanh(.22)); x = sos(x, 'low', 1500, 1)
        n = int(.012 * R); x[:n] += .22 * sos(rng.normal(size=n), 'band', [900, 4200], 1) * ex(T(.012), .0022)[:n]
        out.append(Zone(m, m, stop(two(sos(x, 'high', 24)), .4)))
    return out
def round_bass():
    out = []
    for m in (29, 36, 43):
        t = T(2.3); f = hz(m); x = .6 * saw(f, t, .1) + .5 * saw(f * 2 ** (6 / 1200), t, .55, .5) + .55 * np.sin(2 * np.pi * f * t); y = ladder(x[:, None], 170 + f * 2 + 1300 * ex(t, .11), .5)[:, 0]
        out.append(Zone(m, m, stop(two(over(y * ex(t, 1.5) * np.minimum(1, t / .002), lambda v: np.tanh(1.6 * v))), .35)))
    return out
def pluck():
    out = []
    for m in range(45, 88, 8):
        t = T(1.35); f = hz(m); sides = []
        for side in (0, 1):
            x = sum(saw(f * 2 ** (c / 1200), t, rng.uniform(), None if k % 2 else .37) for k, c in enumerate((-9, -4, 0, 5, 10))) / 5 + .35 * saw(f / 2, t, rng.uniform(), .5); sides.append(x)
        x = ladder(np.stack(sides, 1), f * .9 + 5200 * ex(t, .055) + 900 * ex(t, .3), .7) * (ex(t, .42) * np.minimum(1, t / .0012))[:, None]
        out.append(Zone(m, m, stop(wide(over(x, lambda v: np.tanh(1.3 * v)), .8), .4)))
    return out
def drift(t, slow, cents): return cents * np.interp(t, np.arange(0, t[-1] + slow * 2, slow), rng.normal(size=int(t[-1] / slow) + 3)[:len(np.arange(0, t[-1] + slow * 2, slow))])
def pad():
    out = []
    for m in range(40, 85, 11):
        t = T(4.3); f = hz(m); sides = []
        for side in (0, 1): sides.append(sum(saw(f * 2 ** ((c + drift(t, .7, 2.5)) / 1200), t, rng.uniform()) for c in (-13, -6, 1, 8, 14)) / 5 + .3 * np.sin(2 * np.pi * f / 2 * t + side))
        x = np.stack(sides, 1); x = ladder(x, (500 + f * 1.6) * (1 + .35 * np.sin(2 * np.pi * t / 3.1)), .1); air = sos(rng.normal(size=x.shape), 'band', [1800, 6000], 1) * .012
        out.append(Zone(m, m, wide(x + air, .62), (1.0, 2.9)))
    return out
def choir():
    """Sixteen voices that nobody is: a buzz each, with a sway and a breath of its own, through the mouth of an open 'oh'."""
    out = []
    for m in range(43, 80, 9):
        t = T(4.3); f = hz(m); sides = []
        for side in (0, 1):
            y = np.zeros(len(t))
            for v in range(8):
                sway = 17 * np.sin(2 * np.pi * rng.uniform(4.7, 5.9) * t + rng.uniform(0, 6)) * (.5 + .5 * np.sin(2 * np.pi * rng.uniform(.2, .5) * t + rng.uniform(0, 6))); x = saw(f * 2 ** ((rng.uniform(-11, 11) + sway + drift(t, .4, 4)) / 1200), t, rng.uniform())
                x = sos(x, 'low', 1100, 1); size = rng.uniform(.93, 1.08)
                for c, w, g in ((430, 90, 1), (820, 110, .75), (2550, 220, .16), (3300, 300, .09)): y += g * signal.lfilter(*signal.iirpeak(c * size, c / w, fs=R), x) / 8
            sides.append(y + .03 * rms(y) * sos(rng.normal(size=len(t)), 'band', [900, 7000], 1))
        out.append(Zone(m, m, wide(np.stack(sides, 1), .62), (1.0, 2.9)))
    return out
def night():
    """Hand chimes, which are nearly sines, under a struck glass that isn't there: two strikes a little apart for each ear."""
    out = []
    for z in chimes():
        t = T(2.5); f = hz(z.pitch); x = np.zeros((len(t), 2)); body = z.x[:len(t)]; x[:len(body)] += body / rms(body[:R // 2]) * .5
        for side in (0, 1):
            d = 2 ** ((-5 if side else 5) / 1200)
            i = 1.8 * ex(t, .22) + .25; x[:, side] += .30 * np.sin(2 * np.pi * f * d * t + i * np.sin(2 * np.pi * f * 3.503 * d * t)) * ex(t, .9)
            for k, g, tau in ((2.756, .10, .30), (5.404, .06, .14), (8.93, .025, .07)):
                if f * k < 14000: x[:, side] += g * np.sin(2 * np.pi * f * k * d * t + side * 1.3) * ex(t, tau)
        out.append(Zone(z.root, z.pitch, stop(rise(wide(x, .8), 1), .4)))
    return out
def vinyl():
    """A needle in a groove nobody cut: hiss, a rumble, small ticks all the time and a pop now and then."""
    t = T(6.4); x = sos(rng.normal(size=len(t)), 'band', [500, 7000], 1) * .05 + sos(rng.normal(size=len(t)), 'low', 90) * .10
    at = rng.uniform(0, 6.3, 520)
    for a in at:
        i = int(a * R); n = int(rng.uniform(.0004, .0018) * R); g = min(3.2, .16 * rng.pareto(1.7) + .05); x[i:i + n] += g * rng.choice([-1, 1]) * np.hanning(n + 2)[1:-1] * rng.normal(1, .4, n)
    return [Zone(60, 60, sos(sos(x, 'low', 6500, 1), 'high', 60), (.6, 5.6))]

# name, notes, seconds, samples a second, in stereo, what all notes share
SOUNDS = [
    ('Slide 808', lambda: eight08(False), 3.3, 16000, False, dict(release=.09)),
    ('Slide 808 dirty', lambda: eight08(True), 3.3, 16000, False, dict(release=.09)),
    ('Round bass', round_bass, 2.3, 16000, False, dict(release=.07)),
    ('Grand piano', grand, 2.7, 24000, True, dict(release=.28)),
    # The same piano with a cloth between hammers and strings.
    ('Felt piano', 'Grand piano', 2.7, 24000, True, dict(attack=.006, release=.35, cutoff=1500, q=0)),
    ('FM keys', tines, 2.5, 24000, False, dict(release=.2)),
    ('Vibraphone', vibes, 2.5, 22050, False, dict(release=.5, lfo2_vol=22, lfo2_delay=.001, lfo2_rate=4.6)),
    ('Night bells', night, 2.4, 26000, True, dict(release=.9)),
    ('Thumb piano', thumb, 1.2, 26000, False, dict(release=.35)),
    ('Concert harp', harp, 2.1, 24000, False, dict(release=.6)),
    ('Analog pluck', pluck, 1.3, 26000, True, dict(release=.25)),
    ('Real flute', flute, 2.1, 24000, False, dict(attack=.01, release=.14)),
    ('Ocarina', ocarina, 1.9, 24000, False, dict(attack=.01, release=.14)),
    ('Spiccato', lambda: short('spic', 1, 0), .55, 28000, True, dict(release=.14)),
    ('Plucked strings', lambda: short('pizz', 0, 0), .85, 26000, False, dict(release=.2)),
    ('Brass hits', hits, .85, 24000, False, dict(release=.16)),
    ('Night pad', pad, 3.0, 20000, True, dict(attack=.18, release=.9)),
    ('Dark choir', choir, 3.0, 20000, True, dict(attack=.16, release=.8)),
    ('Vinyl', vinyl, 5.7, 18000, False, dict(release=.2)),
]
HELD = {'Real flute': (.8, 2.1), 'Ocarina': (.75, 1.9)}
OCARINA_UP, VIBES_UP, TINES_UP, CHIMES_UP = 1, 1, 0, 1  # what an octave is called differs from box to box

def turned(x, a, b, fade=.18):
    """From [a] to [b] seconds it goes round, its seam laid over itself where it fits best."""
    a, b, n = int(a * R), int(b * R), int(fade * R); assert len(x) > b + 8 and a > n + 600, (len(x) / R, a, b); m = x.mean(1)
    best = max(range(-500, 500, 2), key=lambda k: float(np.dot(m[b - n:b], m[a - n + k:a + k]))); a += best; w = np.linspace(0, 1, n)[:, None]
    together = float(np.dot(m[b - n:b], m[a - n:a]) / (np.linalg.norm(m[b - n:b]) * np.linalg.norm(m[a - n:a]) + 1e-9)); law = (lambda v: v) if together > .6 else np.sqrt
    x = x.copy(); x[b - n:b] = x[b - n:b] * law(1 - w) + x[a - n:a] * law(w); return x[:b], a, b
def loud(x, m): y = sos(x[:int(.45 * R)].mean(1), 'band', [110, 4200], 1); return rms(y) + rms(x[:int(.45 * R)]) * .15

def make():
    done = {}
    for name, how, long, r, stereo, sets in SOUNDS:
        if isinstance(how, str): yield (name, *done[how], sets, how); continue
        out = []
        for z in how():
            x = rise(sos(z.x, 'high', 30)); loop = z.loop or HELD.get(name)
            if loop: x, a, b = turned(x, *loop)
            else: x = x[:int(long * R)]; x = stop(x) if len(x) > R * .3 else x; a = b = 0
            x = x if stereo else x.mean(1, keepdims=True); x = x / loud(two(x), z.root)
            # At its own rate, and the loop ends on whole samples.
            n = int(round(len(x) * r / R)); y = signal.resample_poly(x, r, R, axis=0)[:n]; a2, b2 = int(round(a * r / R)), int(round(b * r / R))
            if loop: b2 = min(b2, len(y)); y = np.concatenate([y[:b2], y[a2:a2 + 8]])
            out.append([z.root, z.pitch, y, a2, b2])
        high = max(np.abs(o[2]).max() for o in out); size = sum(o[2].size for o in out) * 2 / 1e6
        print(f'  {name}: ' + ', '.join(f'{o[0]}{o[1] - o[0]:+.2f}' for o in out) + f'; {size:.2f} MB'); done[name] = (out, high, r, stereo); yield name, out, high, r, stereo, sets, None

def add(path):
    top = chunks(open(path, 'rb').read())[0][1]; info, sdta, pdta = (c[1][4:] for c in chunks(top[4:]))
    smpl = chunks(sdta)[0][1]; p = dict(chunks(pdta))
    at_bag = struct.unpack('<H', p[b'inst'][BEFORE * 22 + 20:][:2])[0]; at_gen = struct.unpack('<H', p[b'ibag'][at_bag * 4:][:2])[0]
    igen = p[b'igen'][:at_gen * 4]; samples = 1 + max(struct.unpack('<H', igen[i + 2:i + 4])[0] for i in range(0, len(igen), 4) if igen[i] == G['sample'])
    shdr = p[b'shdr'][:samples * 46]; end = struct.unpack('<I', shdr[-46 + 24:-46 + 28])[0]; smpl = bytearray(smpl[:(end + 46) * 2])
    phdr, pbag, pgen, inst, ibag = p[b'phdr'][:BEFORE * 38], p[b'pbag'][:BEFORE * 4], p[b'pgen'][:BEFORE * 4], p[b'inst'][:BEFORE * 22], p[b'ibag'][:at_bag * 4]
    assert len(phdr) == BEFORE * 38, 'the recorded sounds have to be there first'
    nbag, ngen, prog, at_of = at_bag, at_gen, BEFORE, {}
    for name, zs, high, r, stereo, sets, again in make():
        inst += name20(name) + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); nbag += 1
        g = b''.join(gen(k, value(k, v)) for k, v in sets.items()) + gen('attenuation', max(0, LEVEL.get(name, 0))); igen += g; ngen += len(g) // 4
        for i, (m, real, x, a, b) in enumerate(zs):
            lo = 0 if i == 0 else (zs[i - 1][0] + m) // 2 + 1; hi = 127 if i == len(zs) - 1 else (m + zs[i + 1][0]) // 2
            for side in range(x.shape[1]):
                key = (again or name, m, side)
                if key not in at_of:
                    at_of[key] = samples; samples += 1; s = np.clip(x[:, side] / high * 31000, -32767, 32767).astype('<i2'); at = len(smpl) // 2; smpl += s.tobytes() + bytes(92)
                    root = round(real); shdr += name20(f'{name[:13]} {m}{"LR"[side] if x.shape[1] == 2 else ""}') + struct.pack('<IIIIIBbHH', at, at + len(s), at + a, at + b, r, root, int(round((root - real) * 100)), 0, 1)
                z = struct.pack('<HBB', G['key_range'], lo, hi) + (gen('pan', (-500, 500)[side]) if x.shape[1] == 2 else b'') + gen('loop', 1 if b else 0) + gen('sample', at_of[key])
                ibag += struct.pack('<HH', ngen, 0); nbag += 1; igen += z; ngen += len(z) // 4
        phdr += name20(name) + struct.pack('<HHHIII', prog, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += struct.pack('<HH', 41, prog); prog += 1
    phdr += name20('EOP') + struct.pack('<HHHIII', 0, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += bytes(4)
    inst += name20('EOI') + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); igen += bytes(4); shdr += name20('EOS') + bytes(26); assert nbag < 65536 and ngen < 65536
    out = listchunk(b'pdta', chunk(b'phdr', phdr), chunk(b'pbag', pbag), chunk(b'pmod', bytes(10)), chunk(b'pgen', pgen), chunk(b'inst', inst), chunk(b'ibag', ibag), chunk(b'imod', bytes(10)), chunk(b'igen', igen), chunk(b'shdr', shdr))
    data = chunk(b'RIFF', b'sfbk' + chunk(b'LIST', b'INFO' + info) + listchunk(b'sdta', chunk(b'smpl', bytes(smpl))) + out)
    was = os.path.getsize(path); open(path, 'wb').write(data); print(f'{prog} sounds, {samples} samples, {len(data) / 1e6:.1f} MB, was {was / 1e6:.1f}')
LEVEL = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'starter_levels.json')))
if __name__ == '__main__': add(FONT)
