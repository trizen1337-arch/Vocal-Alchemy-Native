#!/usr/bin/env python3
"""Builds the kit "Dusty breaks" (boom-bap-2) from recorded drums.

The hits are from Virtuosity Drums, recorded at Virtuosity Musical Instruments (CC0 1.0),
https://github.com/sfzinstruments/virtuosity_drums : Austin McMahon on the shop's house kit, six microphones.
They go the way drums went onto the records this is about: sampled off something old, played slower than they
were sampled, on a machine with 12 bits at 26 kHz, and hit hard on the way out.

  python3 tools/break_kit.py <clone of virtuosity_drums> app/src/main/assets/kits
Needs numpy, scipy, soundfile."""
import json, os, sys, subprocess, io
import numpy as np, soundfile as sf
from scipy import signal
from math import gcd
sys.path.insert(0, os.path.dirname(__file__))
from starter_drums import heard, LEVELS, ROLES
R = 48000; SRC, OUT = sys.argv[1], sys.argv[2]
db = lambda x: 10 ** (x / 20)

def load(path):
    raw = subprocess.run(['git', '-C', SRC, 'show', f'HEAD:{path}'], capture_output=True, check=True).stdout
    x, r = sf.read(io.BytesIO(raw), always_2d=True); x = x.mean(1)
    if r != R: g = gcd(r, R); x = signal.resample_poly(x, R // g, r // g)
    return x
def mics(name, **how):
    """The same hit from several places in the room, laid on top of each other."""
    d = name.split('_')[0]; all = [load(f'Samples/{m}/{d}/{m}_{name}.flac') * v for m, v in how.items()]
    n = max(map(len, all)); return sum(np.pad(a, (0, n - len(a))) for a in all)
def filt(x, kind, f, q=2): return signal.sosfilt(signal.butter(q, np.array(f) / (R / 2), kind, output='sos'), x)
def start(x, pre=24): e = np.abs(x); i = np.argmax(e > e.max() * .03); return x[max(0, i - pre):]
def norm(x): return x / (np.abs(x).max() + 1e-9)
def old(x, semis=0, rate=26040, bits=12, drive=2.0, top=10500):
    """The machine: hold every sample, few steps, and the pitch turned down by playing it slower."""
    slow = 2 ** (semis / 12); x = norm(x); n = int(len(x) / slow * rate / R)
    at = np.arange(n) * R / rate * slow; y = np.interp(at, np.arange(len(x)), x)
    y = np.tanh(y * drive) / np.tanh(drive); y = np.round(y * 2 ** (bits - 1)) / 2 ** (bits - 1)
    z = y[np.minimum((np.arange(int(n * R / rate)) * rate / R).astype(int), n - 1)]
    return filt(z, 'low', top, 3)
def squash(x, amount=.6, fast=.002, slow=.12):
    """What a compressor does to a break: the tail comes up to meet the hit."""
    e = np.abs(x); a, r = np.exp(-1 / (R * fast)), np.exp(-1 / (R * slow)); env = np.zeros_like(e); v = 0.0
    for i, s in enumerate(e): v = (a if s > v else r) * v + (1 - (a if s > v else r)) * s; env[i] = v
    g = (env / env.max() + .02) ** (-amount); g = np.minimum(g, g[np.argmax(env)] * 6); return x * g / g[np.argmax(env)]
def fade(x, long, tail=.35):
    n = min(len(x), int(long * R)); x = x[:n].copy(); k = int(n * tail); x[-k:] *= np.linspace(1, 0, k) ** 2; return x
def thump(f0, f1, long): n = int(R * long); t = np.arange(n) / R; f = f1 + (f0 - f1) * np.exp(-t / .018); return np.sin(2 * np.pi * np.cumsum(f) / R) * np.exp(-t / (long * .32)) * np.minimum(1, t / .002)
def mix(*parts): n = max(len(x) for x, _ in parts); return sum(np.pad(x, (0, n - len(x))) * v for x, v in parts)
def shape(x, low=0, body=0, crack=0, air=0):
    y = x.copy()
    if low: y += filt(x, 'low', 95) * low
    if body: y += filt(x, 'band', [150, 260]) * body
    if crack: y += filt(x, 'band', [1800, 4200]) * crack
    if air: y += filt(x, 'high', 5000) * air
    return y
kits = os.path.join(OUT, 'boom-bap-1'); was = lambda i: sf.read(os.path.join(kits, f'{i:02d}.wav'), always_2d=True)[0].mean(1)

kick = start(mics('kick_snoff_vl4_rr1', kickmic=1, lofi=.7, oh=.25, room=.3)); kick2 = start(mics('kick_snon_vl4_rr3', kickmic=.7, lofi=1, room=.5))
snare = start(mics('snare_center_vl34', snaremic=1, lofi=.6, oh=1, room=.5)); shot = start(mics('snare_rimshot_vl11', snaremic=.8, lofi=1, room=.4)); ghost = start(mics('snare_offcenter_vl12', snaremic=.8, lofi=1, oh=.4))
S = {
  'Kick': fade(old(squash(shape(mix((norm(kick), 1), (thump(120, 58, .22), .75)), low=.35, body=.3, crack=1.6), .2), -1, drive=2.6, top=9500), .34),
  'Snare': fade(old(squash(shape(mix((norm(snare), 1), (norm(shot), .7)), body=.8, crack=.9, air=3), .28), -2, drive=2.2, top=13000), .36),
  'Clap': was(2),
  'Hat': fade(old(shape(filt(squash(start(mics('hh_closed_vl3_rr1', lofi=.6, oh=1, snaremic=.3)), .4), 'high', 420), air=1.5), -.5, rate=32000, drive=1.6, top=14000), .13, .6),
  'Kick 2': fade(old(squash(shape(norm(kick2), low=.3, body=.4, crack=1), .3), -2, drive=2.4, top=8000), .40),
  'Snare 2': fade(old(squash(shape(norm(ghost), air=2), .35), -1.5, drive=1.5), .22),
  'Rim': fade(old(start(mics('snare_crossstick_vl14', snaremic=1, lofi=.8, room=.4)), -1, drive=1.8), .18),
  'Open hat': fade(old(shape(filt(squash(start(mics('hh_half_vl4_rr1', lofi=.6, oh=1)), .35), 'high', 380), air=1.5), -.5, rate=32000, drive=1.6, top=14000), .62),
  '808': was(8),
  'Tom': fade(old(squash(start(mics('ltom_center_vl15', lofi=1, oh=.6, room=.5)), .4), -2, drive=1.9), .55),
  'Perc': fade(old(start(load('Samples/perc/close/conga/Conga_22_HitN_101_127_rr1_Close.wav')), -1, drive=1.6), .3),
  'Hat 2': fade(old(filt(start(mics('hh_pedal_vl3_rr1', lofi=1, oh=.8)), 'high', 420), -1, drive=1.4, top=11500), .12, .6),
  'Shaker': fade(old(start(load('Samples/perc/close/shaker/LShaker_Shake1D_rr1_Close.wav')), 0, drive=1.3, top=11000), .14, .5),
  'Snap': fade(old(start(load('Samples/perc/close/tambourine/Tamb1_Shake_rr1_Close.wav')), 0, drive=1.3, top=11500), .28),
  'Crash': fade(old(start(mics('crash_crash_vl3_rr1', lofi=1, oh=.8, room=.4)), -1, rate=30000, drive=1.5, top=11000), 2.2, .7),
  'FX': was(15),
}
NAMES = {'Snare 2': 'Soft snare', 'Perc': 'Conga', 'Snap': 'Tambourine', 'FX': 'Scratch'}
path = os.path.join(OUT, 'boom-bap-2'); os.makedirs(path, exist_ok=True); frames = []
for i, r in enumerate(ROLES):
    x = S[r]; x = x - x.mean(); x = filt(x, 'high', 30); x[:16] *= np.linspace(0, 1, 16)
    y = x * db(LEVELS[r] - 7.5 - heard(x)); top = np.abs(y).max() / db(-.5)
    if top > 1: y = np.tanh(y / db(-.5) * 1.0) / np.tanh(top); y = y / np.abs(y).max() * db(-.5)
    sf.write(os.path.join(path, f'{i:02d}.wav'), y, R, subtype='PCM_16'); frames.append(len(y))
index = os.path.join(OUT, 'index.json'); kits_ = json.load(open(index)); kits_ = [k for k in kits_ if k['id'] != 'boom-bap-2']
kits_.insert(next(i for i, k in enumerate(kits_) if k['id'] == 'boom-bap-1'), dict(kits_[0], id='boom-bap-2', name='Dusty breaks', sounds=[NAMES.get(r, r) for r in ROLES], frames=frames))
json.dump(kits_, open(index, 'w'), indent=1, ensure_ascii=False); open(index, 'a').write('\n')
print(dict(zip(ROLES, (round(f / 480) / 100 for f in frames))))
