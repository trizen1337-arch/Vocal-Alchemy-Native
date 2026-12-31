#!/usr/bin/env python3
"""Adds the fourth set to the starter font, behind the studio ones: instruments that don't play a note the same way twice.

Recorded, all CC0 1.0 (public domain):
  Shinyguitar, Karoryfer Samples             github.com/sfzinstruments/karoryfer.shinyguitar   acoustic and electric guitar
  VSCO 2 Community Edition, Versilian Studios github.com/sgossner/VSCO-2-CE                    solo violin, loud and soft
  Ganjo, itsclipping                         github.com/sfzinstruments/ganjo                   a six-string banjo

  python3 tools/live_sounds.py <folder with the clones> app/src/main/assets/starter.sf2

Songs name a sound by its number: these come after the 89 of the other three tools, in the order below. Run again, it
puts its own in anew and leaves the others byte for byte; after tools/studio_sounds.py it has to be run again.

How hard a note is played picks the recording, not only the volume. Within one loudness the recordings take turns, by
the last digit of the velocity: a SoundFont knows no other way to take turns, and a hand never hits twice alike."""
import glob, json, os, re, struct, sys
import numpy as np, soundfile as sf
from scipy import signal
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from starter_sounds import gen, value, name20, chunk, listchunk, G
from recorded_sounds import note_of, chunks, named, level, NOTES
G.setdefault('vel_range', 44)
BEFORE = 89
SRC, FONT = sys.argv[1], sys.argv[2]

def shiny(kind, mic, layer, take): return {named('_' + os.path.basename(f)): f for f in glob.glob(f'{SRC}/karoryfer.shinyguitar/Samples/{kind}/*_vl{layer}_rr{take}_{mic}.wav')}
def violin(how): return {named(f): f for f in glob.glob(f'{SRC}/VSCO-2-CE/Strings/Solo Violin/Arco Vib/*_{how}.wav')}
def ganjo(take):
    """The files are named an octave over what they sound, and some were stopped early: the longest come first."""
    all_ = {}
    for f in glob.glob(f'{SRC}/ganjo/Common/*.wav'):
        m = re.search(r' - ([A-G])(#?)(\d)(?:_(\d+))?\.wav', f); all_.setdefault(NOTES[m[1].lower()] + (m[2] == '#') + 12 * int(m[3]), []).append((-sf.info(f).frames, f))
    return {n: sorted(fs)[take - 1][1] for n, fs in all_.items() if len(fs) >= take}
def every(d, step, low=0, high=127):
    keep, last = {}, -99
    for m in sorted(d):
        if low <= m <= high and m - last >= step: keep[m] = d[m]; last = m
    return keep

# name, [(from this velocity, [the takes: note -> file], seconds, loop)], samples a second, what all notes share
GUITAR = dict(release=.09)
SOUNDS = [
    ('Live acoustic', [(1, [shiny('acoustic', 1, 2, 1)], 2.2, None), (78, [shiny('acoustic', 1, 3, 1), shiny('acoustic', 1, 3, 2)], 2.2, None), (102, [shiny('acoustic', 1, 4, 1)], 2.2, None)], 28000, 4, (38, 86), GUITAR),
    ('Live electric', [(1, [shiny('electric', 2, 2, 1)], 2.3, None), (78, [shiny('electric', 2, 3, 1)], 2.3, None), (102, [shiny('electric', 2, 4, 1)], 2.3, None)], 22050, 4, (38, 86), dict(release=.07)),
    ('Live fiddle', [(1, [violin('p')], 2.2, (.9, 2.2)), (84, [violin('f')], 2.8, (1.1, 2.8))], 28000, 3, (55, 86), dict(attack=.012, release=.09)),
    ('Banjo', [(1, [ganjo(1), ganjo(2)], 1.5, None)], 28000, 2, (39, 72), dict(release=.05)),
    # No bar steel is free to give away, so this is the electric guitar the way a steel is played: a foot on the volume that
    # takes the pick away and keeps the string up, a bar that sways, and a pedal that pulls single strings up to their note.
    ('Live steel', [(1, [shiny('electric', 2, 2, 1)], 2.6, (1.2, 2.6)), (88, [shiny('electric', 2, 3, 1)], 2.6, (1.2, 2.6))], 24000, 4, (45, 88), dict(attack=.055, release=.30, lfo_pitch=9, lfo_delay=.38, lfo_rate=5.1)),
]
# From this velocity on, the ones that leave 3 when divided by 4 start so many cents low and are pulled up in so many seconds.
SLIDES = {'Live fiddle': (84, 100, .075), 'Live steel': (1, 200, .17)}
PEDAL = {'Live steel'}

def load(path, held):
    x, r = sf.read(path, always_2d=True); x = x.mean(1)
    e = np.sqrt(np.convolve(x ** 2, np.ones(r // 200) / (r // 200), 'same')); top = np.percentile(e, 97)
    i = int(np.argmax(e > top * (.14 if held else .08))); return x[max(0, i - int(r * .004)):], r
def fine(x, r, m):
    """A bow sways, so the pitch is the middle of a second of it: how long eight waves take, not one."""
    y = signal.resample_poly(x[int(.25 * r):int(1.35 * r)], 6, 1); r = r * 6; y = signal.sosfilt(signal.butter(2, 4500 / (r / 2), output='sos'), y); y = (y - y.mean()) * np.hanning(len(y)); n = 1 << 19
    a = np.fft.irfft(np.abs(np.fft.rfft(y, n)) ** 2); lag = r / (440 * 2 ** ((m - 69) / 12))
    for k in (1, 2, 4, 8):
        w = max(2, int(.012 * k * lag)) if k == 1 else max(2, int(.004 * k * lag)); at = int(round(k * lag)); q = at - w + int(np.argmax(a[at - w:at + w + 1])); lag = (q + (a[q - 1] - a[q + 1]) / (2 * (a[q - 1] - 2 * a[q] + a[q + 1]))) / k
    return 69 + 12 * np.log2(r / lag / 440)
def loud(x, r): y = signal.sosfilt(signal.butter(1, [150 / (r / 2), 4000 / (r / 2)], 'band', output='sos'), x[:int(.45 * r)]); return np.sqrt(np.mean(y ** 2)) + np.sqrt(np.mean(x[:int(.45 * r)] ** 2)) * .15 + 1e-9
def turned(x, a, b, r):
    a, b, n = int(a * r), min(int(b * r), len(x) - 16), int(.2 * r); a = min(a, b - 3 * n); assert a > n + 600, (len(x) / r, a, b)
    best = max(range(-r // 90, r // 90), key=lambda k: float(np.dot(x[b - n:b], x[a - n + k:a + k]))); a += best; w = np.linspace(0, 1, n)
    x = x.copy(); x[b - n:b] = x[b - n:b] * np.sqrt(1 - w) + x[a - n:a] * np.sqrt(w); return np.concatenate([x[:b], x[a:a + 8]]), a, b

def make():
    for name, layers, r, step, (low, high), sets in SOUNDS:
        out = []; size = 0
        for start, takes, long, loop in layers:
            roots = list(every(takes[0], step, low, high)); got = {}
            for t, files in enumerate(takes):
                for m in roots:
                    if m not in files: continue
                    x, was = load(files[m], loop); at = note_of(x, was, m - 2.5, m + 2.5, *((.27, .3) if loop else ())); assert at is not None and abs(at - m) < 1.2, (name, m, at)
                    x = signal.sosfilt(signal.butter(2, 35 / (was / 2), 'high', output='sos'), x)
                    y = signal.resample_poly(x[:int((long + .3) * was)], r, was) if was != r else x[:int((long + .3) * was)]
                    if name in PEDAL: y = level(y, r)
                    k = int(.0015 * r); y[:k] *= np.linspace(0, 1, k); a = b = 0
                    if loop: y, a, b = turned(y, *loop, r)
                    else: y = y[:int(long * r)].copy(); f = int(len(y) * .4); y[-f:] *= np.linspace(1, 0, f) ** 1.5
                    if name == 'Live fiddle': at = fine(y, r, at)  # not the highest ones: they sway too wide to be in tune anywhere
                    got[m, t] = [m, at, y / loud(y, r), a, b]; size += len(y) * 2
            out.append((start, roots, got))
        print(f'  {name}: {sum(len(g) for _, _, g in out)} recordings, {size / 1e6:.2f} MB'); yield name, out, r, sets

def add(path):
    top = chunks(open(path, 'rb').read())[0][1]; info, sdta, pdta = (c[1][4:] for c in chunks(top[4:]))
    smpl = chunks(sdta)[0][1]; p = dict(chunks(pdta))
    at_bag = struct.unpack('<H', p[b'inst'][BEFORE * 22 + 20:][:2])[0]; at_gen = struct.unpack('<H', p[b'ibag'][at_bag * 4:][:2])[0]
    igen = p[b'igen'][:at_gen * 4]; samples = 1 + max(struct.unpack('<H', igen[i + 2:i + 4])[0] for i in range(0, len(igen), 4) if igen[i] == G['sample'])
    shdr = p[b'shdr'][:samples * 46]; end = struct.unpack('<I', shdr[-46 + 24:-46 + 28])[0]; smpl = bytearray(smpl[:(end + 46) * 2])
    phdr, pbag, pgen, inst, ibag = p[b'phdr'][:BEFORE * 38], p[b'pbag'][:BEFORE * 4], p[b'pgen'][:BEFORE * 4], p[b'inst'][:BEFORE * 22], p[b'ibag'][:at_bag * 4]
    assert len(phdr) == BEFORE * 38, 'the studio sounds have to be there first'
    nbag, ngen, prog = at_bag, at_gen, BEFORE
    for name, layers, r, sets in make():
        inst += name20(name) + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); nbag += 1
        g = b''.join(gen(k, value(k, v)) for k, v in sets.items()) + gen('attenuation', max(0, LEVEL.get(name, 0))); igen += g; ngen += len(g) // 4
        high = max(np.abs(o[2]).max() for _, _, got in layers for o in got.values())
        for i, (start, roots, got) in enumerate(layers):
            stop = layers[i + 1][0] - 1 if i + 1 < len(layers) else 127; ids = {}
            for key, (m, real, x, a, b) in got.items():
                ids[key] = samples; samples += 1; s = np.clip(x / high * 31000, -32767, 32767).astype('<i2'); at = len(smpl) // 2; smpl += s.tobytes() + bytes(92)
                root = round(real); shdr += name20(f'{name[:12]} {m}{"abc"[i]}{key[1] + 1}') + struct.pack('<IIIIIBbHH', at, at + len(s), at + a, at + b, r, root, int(round((root - real) * 100)), 0, 1)
            for j, m in enumerate(roots):
                lo = 0 if j == 0 else (roots[j - 1] + m) // 2 + 1; hi = 127 if j == len(roots) - 1 else (m + roots[j + 1]) // 2
                # Its own takes, then the ones of the notes beside it.
                turn = [k for k in got if k[0] == m] + sorted((k for k in got if k[0] in (roots[max(0, j - 1)], roots[min(len(roots) - 1, j + 1)]) and k[0] != m), key=lambda k: (abs(k[0] - m), k))
                turn = turn[:4]; slides, low_by, takes_ = SLIDES.get(name, (128, 0, 0))
                for v in range(start, stop + 1):
                    # Below 40 nobody hears whose turn it is.
                    if v < 40 and v > start: continue
                    to = 39 if v == start and v < 40 else v; k = turn[v % len(turn)] if v >= 40 else turn[0]
                    z = struct.pack('<HBB', G['key_range'], lo, hi) + struct.pack('<HBB', G['vel_range'], v, to)
                    if v >= slides and v % 4 == 3: z += b''.join(gen(q, value(q, w)) for q, w in dict(coarse=-low_by // 100, env_pitch=low_by, m_attack=takes_, m_sustain=0).items())
                    z += gen('loop', 1 if got[k][4] else 0) + gen('sample', ids[k]); ibag += struct.pack('<HH', ngen, 0); nbag += 1; igen += z; ngen += len(z) // 4
        phdr += name20(name) + struct.pack('<HHHIII', prog, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += struct.pack('<HH', 41, prog); prog += 1
    phdr += name20('EOP') + struct.pack('<HHHIII', 0, 0, prog, 0, 0, 0); pbag += struct.pack('<HH', prog, 0); pgen += bytes(4)
    inst += name20('EOI') + struct.pack('<H', nbag); ibag += struct.pack('<HH', ngen, 0); igen += bytes(4); shdr += name20('EOS') + bytes(26); assert nbag < 65536 and ngen < 65536, (nbag, ngen)
    out = listchunk(b'pdta', chunk(b'phdr', phdr), chunk(b'pbag', pbag), chunk(b'pmod', bytes(10)), chunk(b'pgen', pgen), chunk(b'inst', inst), chunk(b'ibag', ibag), chunk(b'imod', bytes(10)), chunk(b'igen', igen), chunk(b'shdr', shdr))
    data = chunk(b'RIFF', b'sfbk' + chunk(b'LIST', b'INFO' + info) + listchunk(b'sdta', chunk(b'smpl', bytes(smpl))) + out)
    was = os.path.getsize(path); open(path, 'wb').write(data); print(f'{prog} sounds, {samples} samples, {nbag} zones, {ngen} settings, {len(data) / 1e6:.1f} MB, was {was / 1e6:.1f}')
LEVEL = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'starter_levels.json')))
if __name__ == '__main__': add(FONT)
