#!/usr/bin/env python3
"""The instruments Vocal Alchemy comes with, as one small SF2.

Every sound is computed here from sines and noise. Nothing is sampled, copied
or measured from an instrument, a record or another sound bank.
Vocal Alchemy, GPL-3.0-or-later; the sounds themselves may be used in any music.

    python3 tools/starter_sounds.py app/src/main/assets/starter.sf2

A sample is an attack that changes and a loop that doesn't. All of its tones
sit on multiples of (rate / loop length), so the loop closes without a seam;
the little that moves the note is put back as a tuning correction.
"""
import math, struct, sys
import numpy as np

RATE = 32000
rng = np.random.default_rng(808)
def hz(m): return 440.0 * 2 ** ((m - 69) / 12)
def chunk(name, data): return name + struct.pack('<I', len(data)) + data + (b'\0' if len(data) & 1 else b'')
def listchunk(kind, *c): return chunk(b'LIST', kind + b''.join(c))
def name20(s): return s.encode('ascii')[:19].ljust(20, b'\0')
def tc(sec): return int(round(1200 * math.log2(max(sec, 0.001))))        # seconds as timecents
def fc(f): return int(round(1200 * math.log2(f / 8.176)))                # Hz as absolute cents
G = dict(start_loop=2, lfo_pitch=6, cutoff=8, q=9, env_cutoff=11, pan=17, lfo_delay=23, lfo_rate=24, m_attack=26, m_hold=27, m_decay=28,
         m_sustain=29, m_release=30, attack=34, hold=35, decay=36, sustain=37, release=38, key_decay=40, key_range=43, attenuation=48,
         fine=52, sample=53, loop=54, root=58)

class Tone:
    """One pitch of a sound: [attack] seconds, then a loop of [loop] seconds."""
    def __init__(self, midi, attack, loop):
        self.L = int(round(loop * RATE)); self.A = int(round(attack * RATE)); self.n = self.A + self.L
        self.grid = RATE / self.L
        self.f = max(1, round(hz(midi) / self.grid)) * self.grid
        self.midi = midi; self.t = np.arange(self.n) / RATE
        self.cents = 1200 * math.log2(hz(midi) / self.f)
        self.x = np.zeros(self.n)
    def on(self, f): return max(1, round(f / self.grid)) * self.grid
    def fall(self, tau, floor=0.0):
        """Falls through the attack and stands still in the loop."""
        return floor + (1 - floor) * np.exp(-np.minimum(self.t, self.A / RATE) / tau)
    def sine(self, f, amp=1.0, phase=None):
        if self.on(f) < 0.45 * RATE: self.x += amp * np.sin(2 * np.pi * self.on(f) * self.t + (rng.uniform(0, 2 * np.pi) if phase is None else phase))
        return self
    def noise(self, lo, hi, amp):
        """Noise that repeats with the loop: many sines on the grid."""
        k = np.arange(max(1, int(lo / self.grid)), int(hi / self.grid)); s = np.zeros(self.L // 2 + 1, complex)
        s[k] = np.exp(2j * np.pi * rng.uniform(size=len(k))); one = np.fft.irfft(s, self.L); one /= np.sqrt(np.mean(one ** 2))
        self.x += amp * np.resize(np.roll(one, self.A % self.L), self.n); return self
    def done(self, onset=0.002):
        r = max(1, int(onset * RATE)); self.x[:r] *= np.linspace(0, 1, r); return self

def saws(t, voices, spread, bright, shape=lambda f: 1.0):
    for d in np.linspace(-1, 1, voices) if voices > 1 else [0.0]:
        f = t.f * 2 ** (d * spread / 1200)
        for k in range(1, 400):
            if k * f > min(0.44 * RATE, 14000): break
            t.sine(k * f, shape(k * f) / k * math.exp(-k * f / bright) / math.sqrt(voices))
    return t

# ------------------------------------------------------------ the sounds --

def piano(m):
    t = Tone(m, 1.0, 0.3); B = 0.00035 * 2 ** ((m - 60) / 14)
    # Each tone falls at its own pace, highs first.
    X = np.zeros(t.n)
    for k in range(1, 60):
        f = t.f * k * math.sqrt(1 + B * k * k)
        if f > 11000: break
        a = abs(math.sin(math.pi * k / 7.3)) * k ** -0.9 * math.exp(-f / (2600 + 14 * m)); tau = 1.5 * 2 ** (-(m - 60) / 26) / (1 + 0.32 * (k - 1))
        ph = rng.uniform(0, 2 * np.pi)
        X += a * t.fall(tau) * np.sin(2 * np.pi * t.on(f) * t.t + ph)
    n = int(0.03 * RATE); thump = rng.normal(size=n) * np.exp(-np.arange(n) / (0.005 * RATE)); thump = np.convolve(thump, np.ones(9) / 9, 'same')
    X[:n] += 0.10 * thump; t.x = X
    return t.done(0.0012)

def fm(ratio, start, end, tau, body=1.0, tine=0.0, attack=0.6):
    def make(m):
        t = Tone(m, attack, 0.35); f = t.f; soft = 2 ** (-(m - 60) / 30)
        i = (end + (start - end) * np.exp(-np.minimum(t.t, attack) / tau)) * soft
        t.x = body * np.sin(2 * np.pi * f * t.t + i * np.sin(2 * np.pi * t.on(f * ratio) * t.t))
        if tine and 14 * f < 0.4 * RATE: t.x += tine * t.fall(0.09) * np.sin(2 * np.pi * t.on(14 * f) * t.t)
        elif tine and 5 * f < 0.4 * RATE: t.x += 0.6 * tine * t.fall(0.09) * np.sin(2 * np.pi * t.on(5 * f) * t.t)
        return t.done()
    return make

def struck(parts, attack=0.6):
    def make(m):
        t = Tone(m, attack, 0.4)
        for r, a, tau in parts:
            f = t.on(t.f * r)
            if f < 0.43 * RATE: t.x += a * t.fall(tau * 2 ** (-(m - 72) / 30)) * np.sin(2 * np.pi * f * t.t)
        return t.done(0.001)
    return make

def plucked(bright, tau, pos, body=1.0):
    def make(m):
        t = Tone(m, 0.7, 0.2)
        for k in range(1, 200):
            f = k * t.f
            if f > min(12000, 0.43 * RATE): break
            a = abs(math.sin(math.pi * k * pos)) / k * math.exp(-f / bright)
            t.x += a * t.fall(tau * 2 ** (-(m - 60) / 30) / (1 + 0.16 * k)) * np.sin(2 * np.pi * f * t.t + 0.3 * k)
        return t.done(0.001)
    return make

def eight08(drive, sweep):
    def make(m):
        t = Tone(m, 0.35, 0.5); f = t.f
        rise = (sweep - 1) * f * np.exp(-t.t / 0.022); rise[t.A:] = 0
        ph = 2 * np.pi * (f * t.t + np.cumsum(rise) / RATE); ph -= 2 * np.pi * ((np.sum(rise) / RATE) % 1) * 1
        t.x = np.tanh(drive * np.sin(ph)) / math.tanh(drive)
        n = int(0.008 * RATE); t.x[:n] += 0.12 * rng.normal(size=n) * np.exp(-np.arange(n) / (0.002 * RATE))
        # The loop is a steady tone in phase with the end of the sweep.
        e = 2 * np.pi * (f * t.t[t.A:]); t.x[t.A:] = np.tanh(drive * np.sin(e)) / math.tanh(drive)
        return t.done(0.001)
    return make

def organ(m):
    t = Tone(m, 0.05, 0.3)
    for r, a in ((0.5, .7), (1.5, .35), (1, 1), (2, .8), (3, .35), (4, .3), (6, .12), (8, .12)): t.sine(t.f * r, a)
    return t.done(0.004)

def sub(m):
    t = Tone(m, 0.05, 0.3)
    for r, a in ((1, 1), (2, .16), (3, .07), (4, .02)): t.sine(t.f * r, a, 0.0)
    return t.done(0.004)

def strings(m): return saws(Tone(m, 0.12, 1.0), 5, 13, 3800).done(0.03)
def choir(m):
    def ah(f): return sum(g * math.exp(-((f - c) / w) ** 2) for c, w, g in ((700, 190, 1), (1120, 220, .55), (2700, 420, .16), (3500, 500, .08))) + 0.05
    t = saws(Tone(m, 0.12, 1.0), 5, 16, 9000, ah); return t.noise(2500, 7000, 0.006 * np.sqrt(np.mean(t.x ** 2)) * 10).done(0.05)
def brass(m): return saws(Tone(m, 0.06, 0.6), 3, 6, 5200).done(0.006)
def lead(m):
    t = Tone(m, 0.05, 0.8)
    for d, g in ((-5, .5), (0, 1), (5, .5)):
        f = t.f * 2 ** (d / 1200)
        for k in range(1, 200):
            if k * f > 13000: break
            t.sine(k * f, g * abs(math.sin(math.pi * k * 0.28)) / k * math.exp(-k * f / 7000))
    return t.done(0.003)
def flute(m):
    t = Tone(m, 0.08, 0.7)
    for k, a in ((1, 1), (2, .28), (3, .10), (4, .035), (5, .015)): t.sine(t.f * k, a)
    return t.noise(t.f * 0.9, min(9000, t.f * 7), 0.035).done(0.02)

# name, maker, roots, level in cB down, settings, stereo
SOUNDS = [
    ('Piano', piano, range(28, 101, 6), 0, dict(decay=14, sustain=1000, release=.35, key_decay=40, cutoff=9000), False),
    ('Soft keys', fm(1, 1.9, .55, .35, tine=.16), range(28, 97, 6), 0, dict(decay=11, sustain=1000, release=.3, key_decay=35), False),
    ('808', eight08(1.6, 5), range(22, 61, 5), 0, dict(decay=5.5, sustain=1000, release=.12), False),
    ('808 hard', eight08(4.5, 7), range(22, 61, 5), 0, dict(decay=5.0, sustain=1000, release=.10), False),
    ('Sub bass', sub, range(24, 67, 6), 0, dict(attack=.004, release=.08), False),
    ('Pluck', plucked(5200, .42, .13), range(36, 97, 6), 0, dict(decay=3.2, sustain=1000, release=.18), False),
    ('Nylon guitar', plucked(3000, 1.0, .21), range(34, 89, 6), 0, dict(decay=7, sustain=1000, release=.2), False),
    ('Bells', fm(3.5, 2.4, .35, .5, attack=.7), range(48, 103, 6), 0, dict(decay=9, sustain=1000, release=1.2), False),
    ('Music box', struck(((1, 1, 2), (4.02, .32, .25), (9.7, .12, .07))), range(54, 103, 6), 0, dict(decay=6, sustain=1000, release=.9), False),
    ('Strings', strings, range(36, 93, 8), 0, dict(attack=.16, release=.45), True),
    ('Choir pad', choir, range(40, 89, 8), 0, dict(attack=.28, release=.7), True),
    ('Brass', brass, range(36, 85, 6), 0, dict(attack=.02, release=.14, cutoff=900, env_cutoff=4200, m_attack=.045, m_decay=1.2, m_sustain=300, m_release=.3), False),
    ('Organ', organ, range(36, 97, 6), 0, dict(attack=.003, release=.06), False),
    ('Lead', lead, range(40, 97, 6), 0, dict(attack=.004, release=.1, lfo_pitch=14, lfo_delay=.45, lfo_rate=5.4, cutoff=7000), False),
    ('Flute', flute, range(54, 97, 6), 0, dict(attack=.05, release=.14, lfo_pitch=11, lfo_delay=.5, lfo_rate=5.0), False),
]
# Measured with tools/starter_levels.cpp and written back, so that a C at
# velocity 100 is as loud on every sound: centibels to turn each down by.
LEVEL = {}
try:
    import json, os
    LEVEL = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'starter_levels.json')))
except FileNotFoundError: pass

TIMES = {'attack', 'decay', 'release', 'hold', 'm_attack', 'm_decay', 'm_release', 'lfo_delay'}
def gen(op, val): return struct.pack('<Hh', G[op], max(-32768, min(32767, int(val))))
def value(k, v):
    if k in TIMES: return tc(v)
    if k == 'cutoff': return fc(v)
    if k == 'lfo_rate': return fc(v)
    return v

def build(path):
    smpl = bytearray(); shdr = b''; inst = b''; ibag = b''; igen = b''; phdr = b''; pbag = b''; pgen = b''
    nbag = ngen = nsample = 0
    for prog, (name, make, roots, _, sets, stereo) in enumerate(SOUNDS):
        inst += name20(name) + struct.pack('<H', nbag); roots = list(roots)
        # What all zones share.
        ibag += struct.pack('<HH', ngen, 0); nbag += 1
        g = b''.join(gen(k, value(k, v)) for k, v in sets.items()) + gen('attenuation', max(0, LEVEL.get(name, 0)))
        igen += g; ngen += len(g) // 4
        for i, m in enumerate(roots):
            lo = 0 if i == 0 else (roots[i - 1] + m) // 2 + 1; hi = 127 if i == len(roots) - 1 else (m + roots[i + 1]) // 2
            for side in ((-500, 500) if stereo else (0,)):
                t = make(m); x = t.x / np.max(np.abs(t.x)) * 0.9 if not stereo else t.x / (np.sqrt(np.mean(t.x[t.A:] ** 2)) * 3.6)
                s = np.clip(x * 32767, -32767, 32767).astype('<i2'); at = len(smpl) // 2
                tail = s[t.A:t.A + 8] if t.L > 8 else s[t.A:]
                smpl += s.tobytes() + np.resize(tail, 8).astype('<i2').tobytes() + bytes(92)
                shdr += name20(f'{name} {m}') + struct.pack('<IIIIIBbHH', at, at + t.n + 8, at + t.A, at + t.n, RATE, m, int(round(t.cents)), 0, 1)
                z = struct.pack('<HBB', G['key_range'], lo, hi) + (gen('pan', side) if stereo else b'') + gen('loop', 1) + gen('sample', nsample)
                ibag += struct.pack('<HH', ngen, 0); nbag += 1; igen += z; ngen += len(z) // 4; nsample += 1
        phdr += name20(name) + struct.pack('<HHHIII', prog, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += struct.pack('<HH', 41, prog)
    n = len(SOUNDS)
    phdr += name20('EOP') + struct.pack('<HHHIII', 0, 0, n, 0, 0, 0); pbag += struct.pack('<HH', n, 0); pgen += bytes(4)
    inst += name20('EOI') + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); igen += bytes(4)
    shdr += name20('EOS') + bytes(26)
    text = lambda s: s.encode() + (b'\0\0' if len(s) % 2 == 0 else b'\0')
    info = listchunk(b'INFO', chunk(b'ifil', struct.pack('<HH', 2, 1)), chunk(b'isng', text('EMU8000')), chunk(b'INAM', text('Vocal Alchemy starter sounds')),
                     chunk(b'ICOP', text('Computed by tools/starter_sounds.py. Use in any music.')))
    pdta = listchunk(b'pdta', chunk(b'phdr', phdr), chunk(b'pbag', pbag), chunk(b'pmod', bytes(10)), chunk(b'pgen', pgen), chunk(b'inst', inst),
                     chunk(b'ibag', ibag), chunk(b'imod', bytes(10)), chunk(b'igen', igen), chunk(b'shdr', shdr))
    data = chunk(b'RIFF', b'sfbk' + info + listchunk(b'sdta', chunk(b'smpl', bytes(smpl))) + pdta)
    open(path, 'wb').write(data); print(f'{len(SOUNDS)} sounds, {nsample} samples, {len(data) / 1e6:.1f} MB')

if __name__ == '__main__': build(sys.argv[1])
