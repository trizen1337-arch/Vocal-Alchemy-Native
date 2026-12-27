#!/usr/bin/env python3
"""Adds recorded instruments to the starter font, behind the computed ones.

The recordings:
  VSCO 2 Community Edition, Versilian Studios (CC0 1.0)          github.com/sgossner/VSCO-2-CE
  jRhodes3d, Jeffrey Learman (samples CC BY 4.0)                  github.com/sfzinstruments/jlearman.jRhodes3d
  Meatbass, Weresax and Emilyguitar, Karoryfer Samples (CC0 1.0)  github.com/sfzinstruments/karoryfer.*

  python3 tools/recorded_sounds.py <folder with the clones> app/src/main/assets/starter.sf2

Songs name a sound by its number: these come after the 54 that tools/starter_sounds.py makes, in the order
below, and what comes later goes to the end. Run again, it puts its own in anew. Needs numpy, scipy, soundfile."""
import io, os, re, struct, subprocess, sys
import numpy as np, soundfile as sf
from math import gcd, log2
from scipy import signal
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from starter_sounds import gen, value, name20, chunk, listchunk, G
COMPUTED = 54
SRC, FONT = sys.argv[1], sys.argv[2]
V, K = 'VSCO-2-CE', 'karoryfer.'
listing = {}
def files(repo, pattern):
    if repo not in listing: listing[repo] = subprocess.run(['git', '-C', f'{SRC}/{repo}', '-c', 'core.quotepath=off', 'ls-tree', '-r', '--name-only', 'HEAD'], capture_output=True, text=True, check=True).stdout.splitlines()
    return [f for f in listing[repo] if re.search(pattern, f)]
def load(repo, path):
    raw = subprocess.run(['git', '-C', f'{SRC}/{repo}', 'show', f'HEAD:{path}'], capture_output=True, check=True).stdout
    x, r = sf.read(io.BytesIO(raw), always_2d=True); return x.mean(1), r
def rate(x, a, b): g = gcd(int(a), int(b)); return signal.resample_poly(x, b // g, a // g)
def note_of(x, r, lo, hi, after=.1, long=.75):
    """The pitch as a MIDI number with a fraction: where the wave is most like itself a moment later."""
    y = rate(x, r, 16000); e = np.abs(y); s = int(np.argmax(e > e.max() * .3)) + int(16000 * after); y = y[s:s + int(16000 * long)]; y = y * np.hanning(len(y)); y = y - y.mean()
    n = 1 << 16; p = np.abs(np.fft.rfft(y, n)) ** 2; a = np.fft.irfft(p); a /= a[0]
    l0, l1 = int(16000 / (440 * 2 ** ((hi - 69) / 12))), int(16000 / (440 * 2 ** ((lo - 69) / 12))) + 2
    seg = a[l0:l1] * np.linspace(1, .9, l1 - l0); peaks = signal.argrelmax(seg)[0]
    if not len(peaks): return None
    best = seg[peaks].max(); i = peaks[np.argmax(seg[peaks] > best * .93)] + l0
    d = (a[i - 1] - a[i + 1]) / (2 * (a[i - 1] - 2 * a[i] + a[i + 1]) + 1e-12); return 69 + 12 * log2(16000 / (i + d) / 440)

NOTES = dict(c=0, d=2, e=4, f=5, g=7, a=9, b=11)
def named(path):
    m = re.search(r'(?:^|_)([A-Ga-g])([#b]?)(\d)_', os.path.basename(path)); return NOTES[m[1].lower()] + (m[2] == '#') - (m[2] == 'b') + 12 * int(m[3]) + 12
def zones(repo, pattern, up, every, low, high):
    """Notes a few steps apart. [up]: how far the names are from the pitch, in octaves."""
    out = {}
    for f in files(repo, pattern): out.setdefault(named(f) + 12 * up, (repo, f))
    keep, last = [], -99
    for m in sorted(out):
        if low <= m <= high and m - last >= every: keep.append((m, [out[m]])); last = m
    return keep
def together(*sets):
    """Several players on one note, from whichever of their notes is nearest."""
    roots = [m for m, _ in sets[0]]; return [(m, [(*min(s, key=lambda z: abs(z[0] - m))[1][0], min(s, key=lambda z: abs(z[0] - m))[0] - m) for s in sets]) for m in roots]

def rhodes(): return [(int(f.split('__')[0][-3:]), [('jlearman.jRhodes3d', f)]) for f in files('jlearman.jRhodes3d', r'mono/A_0(29|35|40|45|50|55|62|71|76|86)__\w+_4\.flac')]
def upright(): return [(m, [(V, f'Keys/Upright Piano/Player_dyn2_rr1_{i:03d}.wav')]) for i, m in ((i, 21 + 2 * i) for i in (4, 8, 10, 12, 14, 16, 18, 20, 22, 26, 30)) ]
def strings(): return together(zones(V, r'Violin Section/susVib/.*_v1\.wav', 1, 3, 55, 88), zones(V, r'Viola Section/susvib/.*_v1_1\.wav', 1, 1, 48, 88))
def cellos(): return zones(V, r'Cello Section/susvib/.*_v1_1\.wav', 1, 4, 36, 54)
def horns(): return together(zones(V, r'Tenor Trombone/sus/.*_v3_1\.wav', 1, 4, 40, 50), zones(K + 'weresax', r'alto/\w+_f_rr1_cnd', 0, 1, 40, 90)) + together(zones(V, r'Trumpet/sus/.*_v3_rr1\.wav', 1, 3, 52, 84), zones(V, r'Tenor Trombone/sus/.*_v3_1\.wav', 1, 1, 40, 70), zones(K + 'weresax', r'alto/\w+_f_rr1_cnd', 0, 1, 40, 90))
def sax(): return zones(K + 'weresax', r'alto/\w+_f_rr1_cnd', 0, 3, 40, 90)
def mute(): return zones(V, r'harmonM-sus/.*_v1_rr1\.wav', 1, 3, 52, 84)
def guitar(): return zones(K + 'emilyguitar', r'notes/\w+_mf_rr1', 0, 4, 36, 86)
def electric(): return zones(K + 'shinyguitar', r'electric/\w+_vl3_rr1_2', 0, 4, 36, 86)
def acoustic(): return zones(K + 'shinyguitar', r'acoustic/\w+_vl3_rr1_1', 0, 4, 36, 86)
def babyblue(): return zones(K + 'black-and-blue-basses', r'babyblue/reg/\w+_f_rr1', -1, 4, 22, 56)
def steel(): return zones(K + 'shinyguitar', r'electric/\w+_vl3_rr1_2', 0, 3, 45, 86)
def fiddle(): return zones(V, r'Solo Violin/Arco Vib/.*_f\.wav', 0, 3, 55, 92)
def bass(): return zones(K + 'meatbass', r'pizz/\w+_vl3_rr1', 0, 3, 24, 60)

# name, notes, seconds, samples a second, loop, where the high end stops, what all notes share

SOUNDS = [
    ('Real piano', upright, 3.2, 24000, False, dict(release=.22)),
    ('Rhodes', rhodes, 3.4, 22050, False, dict(release=.16)),
    ('Double bass', bass, 2.4, 16000, False, dict(release=.10)),
    ('Soul strings', lambda: cellos() + strings(), 2.9, 24000, True, dict(attack=.02, release=.30)),
    ('Horn section', horns, 2.1, 24000, True, dict(attack=.004, release=.14)),
    ('Alto sax', sax, 2.1, 24000, True, dict(attack=.004, release=.12)),
    ('Muted trumpet', mute, 2.1, 24000, True, dict(attack=.004, release=.14)),
    ('Jazz guitar', guitar, 2.6, 22050, False, dict(release=.12)),
    # Straight from the pickup: it wants an amp, and then it is a wall.
    ('Electric guitar', electric, 3.0, 22050, False, dict(release=.06)),
    # The same strings with the hand on the bridge.
    ('Palm mute', electric, 3.0, 22050, False, dict(decay=.55, sustain=1000, release=.03, cutoff=1500)),
    ('Acoustic guitar', acoustic, 2.6, 26000, False, dict(release=.10)),
    ('Electric bass', babyblue, 2.4, 16000, False, dict(release=.08)),
    ('Fiddle', fiddle, 2.1, 24000, True, dict(attack=.01, release=.10)),
    # The same guitar the way a steel is played: a bar that sways instead of frets, and a foot on the volume that
    # brings the note in and keeps it up. The second one starts a whole tone low and is pulled up to its note.
    ('Pedal steel', steel, 2.4, 24000, True, dict(attack=.05, release=.35, lfo_pitch=11, lfo_delay=.35, lfo_rate=5.2)),
    ('Steel bend', steel, 2.4, 24000, True, dict(attack=.03, release=.35, lfo_pitch=11, lfo_delay=.55, lfo_rate=5.2, coarse=-2, env_pitch=200, m_attack=.16, m_sustain=0)),
    # A finger that slides up into the note.
    ('Slide bass', babyblue, 2.4, 16000, False, dict(release=.08, coarse=-3, env_pitch=300, m_attack=.13, m_sustain=0)),
]
LEVELLED = {steel}

def cut(x, r, held):
    """From where the note speaks. A recording that breathes in first is no use to a beat."""
    e = np.sqrt(np.convolve(x ** 2, np.ones(r // 200) / (r // 200), 'same')); top = np.percentile(e, 97)
    i = int(np.argmax(e > top * (.30 if held else .08))); return x[max(0, i - int(r * (.012 if held else .004))):]
def looped(x, r, long):
    """The middle of the note goes round, its seam laid over itself where it fits best."""
    a, b = int(long * r * .38), int(long * r); fade = int(.16 * r); x = x.copy()
    if len(x) < b + 8: b = len(x) - 8; a = min(a, b - 3 * fade)
    best = max(range(-r // 90, r // 90), key=lambda k: float(np.dot(x[b - fade:b], x[a - fade + k:a + k]))); a += best
    w = np.linspace(0, 1, fade); x[b - fade:b] = x[b - fade:b] * np.sqrt(1 - w) + x[a - fade:a] * np.sqrt(w)
    return np.concatenate([x[:b], x[a:a + 8]]), a, b
def level(x, r):
    """The foot on the volume pedal: what the string loses, the pedal gives back."""
    n = int(.12 * r); e = np.sqrt(np.convolve(x ** 2, np.hanning(n) / np.hanning(n).sum(), 'same')); top = e.max(); return x * (top / np.maximum(e, top * .03)) ** .92
def loud(x, r): n = int(.4 * r); b, a = signal.butter(2, [150 / (r / 2), min(4000, r * .45) / (r / 2)], 'band'); y = signal.lfilter(b, a, x[:n]); return np.sqrt(np.mean(y ** 2)) + np.sqrt(np.mean(x[:n] ** 2)) * .15 + 1e-9

def make():
    done = {}
    for name, notes, long, r, held, sets in SOUNDS:
        if notes in done: yield (name, *done[notes], sets, True); continue
        out = []
        for m, parts in notes():
            sum_ = None; real = None
            for p in parts:
                repo, path = p[0], p[1]; away = p[2] if len(p) > 2 else 0
                x, from_ = load(repo, path); x = cut(x, from_, held); at = note_of(x, from_, m + away - 2.5, m + away + 2.5, *((.27, .3) if held else ()))
                assert at is not None, (name, m, path)
                target = m if real is None else real
                if real is None: real = at  # the first sets the pitch, the others are tuned to it
                y = signal.resample(x[:int(long * 1.5 * from_)], int(len(x[:int(long * 1.5 * from_)]) * r / from_ * 2 ** ((at - real) / 12)))
                y = y / loud(y, r); n = min(len(y), int(long * 1.35 * r)); y = y[:n]
                sum_ = y if sum_ is None else sum_[:min(len(sum_), n)] + y[:min(len(sum_), n)] * .75
            x = signal.sosfilt(signal.butter(2, 35 / (r / 2), 'high', output='sos'), sum_)
            k = int(.002 * r); x[:k] *= np.linspace(0, 1, k)
            # What the ear takes for the pitch is what it hears after the start: vibrato and three players wander.
            if held: real = note_of(np.concatenate([x, np.zeros(r)]), r, real - 1, real + 1, .25, .28) or real
            if notes in LEVELLED: x = level(x, r)
            if held: x, a, b = looped(x, r, long)
            else: x = x[:int(long * r)].copy(); f = int(len(x) * .45); x[-f:] *= np.linspace(1, 0, f) ** 1.5; a = b = 0
            out.append([m, real, x / loud(x, r), a, b]); print(f'  {name} {m}: named {m}, heard {real:.2f}, {len(x) / r:.1f} s'); assert abs(real - m) < 1.2, (name, m, real)
        top = max(np.abs(o[2]).max() for o in out)
        done[notes] = (out, top, r, held)
        yield name, out, top, r, held, sets, False

def chunks(d):
    at = 0; out = []
    while at + 8 <= len(d): n = struct.unpack('<I', d[at + 4:at + 8])[0]; out.append((d[at:at + 4], d[at + 8:at + 8 + n])); at += 8 + n + (n & 1)
    return out
def add(path):
    top = chunks(open(path, 'rb').read())[0][1]; info, sdta, pdta = (c[1][4:] for c in chunks(top[4:]))
    smpl = chunks(sdta)[0][1]; p = dict(chunks(pdta)); rec = dict(phdr=38, pbag=4, pgen=4, inst=22, ibag=4, igen=4, shdr=46)
    # Only the computed ones, and none of the closing records.
    at_bag = struct.unpack('<H', p[b'inst'][COMPUTED * 22 + 20:][:2])[0]; at_gen = struct.unpack('<H', p[b'ibag'][at_bag * 4:][:2])[0]
    igen = p[b'igen'][:at_gen * 4]; samples = 1 + max(struct.unpack('<H', igen[i + 2:i + 4])[0] for i in range(0, len(igen), 4) if igen[i] == G['sample'])
    shdr = p[b'shdr'][:samples * 46]; end = struct.unpack('<I', shdr[-46 + 24:-46 + 28])[0]; smpl = bytearray(smpl[:(end + 46) * 2])
    phdr, pbag, pgen, inst, ibag = p[b'phdr'][:COMPUTED * 38], p[b'pbag'][:COMPUTED * 4], p[b'pgen'][:COMPUTED * 4], p[b'inst'][:COMPUTED * 22], p[b'ibag'][:at_bag * 4]
    nbag, ngen, prog = at_bag, at_gen, COMPUTED
    at_of = {}  # sounds that differ only in their settings share their samples
    for name, zs, high, r, held, sets, again in make():
        inst += name20(name) + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); nbag += 1
        g = b''.join(gen(k, value(k, v)) for k, v in sets.items()) + gen('attenuation', max(0, LEVEL.get(name, 0))); igen += g; ngen += len(g) // 4
        for i, (m, real, x, a, b) in enumerate(zs):
            lo = 0 if i == 0 else (zs[i - 1][0] + m) // 2 + 1; hi = 127 if i == len(zs) - 1 else (m + zs[i + 1][0]) // 2
            if again: z = struct.pack('<HBB', G['key_range'], lo, hi) + gen('loop', 1 if held else 0) + gen('sample', at_of[id(zs), m]); ibag += struct.pack('<HH', ngen, 0); nbag += 1; igen += z; ngen += len(z) // 4; continue
            at_of[id(zs), m] = samples
            s = np.clip(x / high * 31000, -32767, 32767).astype('<i2'); at = len(smpl) // 2; smpl += s.tobytes() + bytes(92)
            root = round(real); shdr += name20(f'{name} {m}') + struct.pack('<IIIIIBbHH', at, at + len(s), at + a, at + b, r, root, int(round((root - real) * 100)), 0, 1)
            z = struct.pack('<HBB', G['key_range'], lo, hi) + gen('loop', 1 if held else 0) + gen('sample', samples); samples += 1
            ibag += struct.pack('<HH', ngen, 0); nbag += 1; igen += z; ngen += len(z) // 4
        phdr += name20(name) + struct.pack('<HHHIII', prog, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += struct.pack('<HH', 41, prog); prog += 1
    phdr += name20('EOP') + struct.pack('<HHHIII', 0, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += bytes(4)
    inst += name20('EOI') + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); igen += bytes(4); shdr += name20('EOS') + bytes(26)
    assert nbag < 65536 and ngen < 65536
    out = listchunk(b'pdta', chunk(b'phdr', phdr), chunk(b'pbag', pbag), chunk(b'pmod', bytes(10)), chunk(b'pgen', pgen), chunk(b'inst', inst), chunk(b'ibag', ibag), chunk(b'imod', bytes(10)), chunk(b'igen', igen), chunk(b'shdr', shdr))
    data = chunk(b'RIFF', b'sfbk' + chunk(b'LIST', b'INFO' + info) + listchunk(b'sdta', chunk(b'smpl', bytes(smpl))) + out)
    was = os.path.getsize(path); open(path, 'wb').write(data); print(f'{prog} sounds, {samples} samples, {len(data) / 1e6:.1f} MB, was {was / 1e6:.1f}')
import json
LEVEL = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'starter_levels.json')))
if __name__ == '__main__': add(FONT)
