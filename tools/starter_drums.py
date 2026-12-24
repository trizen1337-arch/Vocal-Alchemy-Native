#!/usr/bin/env python3
"""The drum kits Deivox comes with, sixteen sounds each, as WAV files.

Every sound is computed here from sines and noise. Nothing is sampled, copied
or measured from a drum, a record, a machine or another sound bank.
Deivox, GPL-3.0-or-later; the sounds themselves may be used in any music.

    python3 tools/starter_drums.py app/src/main/assets/kits

Every kit has the same sixteen places in the same order, so that a pattern
goes on with another kit. What the places are is in KitStore.kt, too.
"""
import json, os, sys, wave
import numpy as np
from scipy import signal

R = 48000
ROLES = ['Kick', 'Snare', 'Clap', 'Hat', 'Kick 2', 'Snare 2', 'Rim', 'Open hat', '808', 'Tom', 'Perc', 'Hat 2', 'Shaker', 'Snap', 'Crash', 'FX']
rng = np.random.default_rng(1)

# ------------------------------------------------------------------ tools --
def T(sec): return np.arange(int(sec * R)) / R
def ex(t, tau): return np.exp(-t / tau)
def nz(n): return rng.normal(size=n)
def db(x): return 10 ** (x / 20)
def filt(x, kind, f, q=0.707, order=2):
    if kind in ('low', 'high'): return signal.sosfilt(signal.butter(order, f, kind, fs=R, output='sos'), x, axis=0)
    if kind == 'band':
        w = 2 * np.pi * f / R; a = np.sin(w) / (2 * q); return signal.lfilter([a, 0, -a], [1 + a, -2 * np.cos(w), 1 - a], x, axis=0)
def bell(x, f, gain, q=1.0):
    A = 10 ** (gain / 40); w = 2 * np.pi * f / R; a = np.sin(w) / (2 * q)
    return signal.lfilter([1 + a * A, -2 * np.cos(w), 1 - a * A], [1 + a / A, -2 * np.cos(w), 1 - a / A], x, axis=0)
def drive(x, d, odd=0.0):
    """Soft clipping at four times the rate, so nothing folds back."""
    y = signal.resample_poly(x, 4, 1, axis=0); y = np.tanh(d * (y + odd)) - np.tanh(d * odd); return signal.resample_poly(y, 1, 4, axis=0)[:len(x)] / np.tanh(d)
def pad(x, n): return np.concatenate([x, np.zeros((n - len(x),) + x.shape[1:])]) if len(x) < n else x[:n]
def mix(*parts):
    n = max(len(p) for p, _ in parts); wide = any(p.ndim == 2 for p, _ in parts)
    out = np.zeros((n, 2) if wide else n)
    for p, g in parts: p = p if p.ndim == 2 or not wide else np.stack([p, p], 1); out[:len(p)] += g * p
    return out
def ends(x, part=0.3):
    """Down to nothing over the last part, so that a room behind it hears no edge."""
    n = int(len(x) * part); x = x.copy(); x[-n:] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, n)); return x
def late(x, sec): return np.concatenate([np.zeros((int(sec * R),) + x.shape[1:]), x])
def punch(x, thresh, ratio, attack, release):
    """A compressor whose slow attack lets the start of the hit through."""
    e = np.max(np.abs(x), axis=1) if x.ndim == 2 else np.abs(x); g = np.empty(len(e)); y = 0.0
    ca, cr = np.exp(-1 / (attack * R)), np.exp(-1 / (release * R))
    for i, v in enumerate(e): y = v + (ca if v > y else cr) * (y - v); g[i] = y
    over = np.maximum(g / thresh, 1.0) ** (1 / ratio - 1); return x * (over[:, None] if x.ndim == 2 else over)
_rooms = {}
def room(x, size, amount, bright=6000, dark=250):
    """A small stereo room of its own: early reflections and a tail."""
    if (size, bright) not in _rooms:
        r = np.random.default_rng(77); t = T(size * 1.6); ir = r.normal(size=(len(t), 2)) * ex(t, size / 5)[:, None] * np.minimum(t / 0.012, 1)[:, None]
        for k in range(9):
            at = int(r.uniform(0.003, 0.028) * R); ir[at, k % 2] += r.choice([-1, 1]) * r.uniform(4, 9) * np.exp(-k / 6)
        ir = filt(filt(ir, 'low', bright), 'high', dark); _rooms[(size, bright)] = ir / np.sqrt(np.sum(ir ** 2) / 2)
    ir = _rooms[(size, bright)]; m = x if x.ndim == 2 else np.stack([x, x], 1)
    wet = np.stack([signal.fftconvolve(m[:, c], ir[:, c]) for c in (0, 1)], 1); return mix((m, 1.0), (wet, amount))
def crunch(x, rate, bits, top):
    """An old sampler: a low rate, few steps, and the edge that comes with it."""
    n = int(len(x) * rate / R); at = np.arange(n) * R / rate; pre = filt(x, 'low', min(rate * 0.46, 20000), order=4)
    take = lambda c: np.interp(at, np.arange(len(x)), c); y = take(pre) if x.ndim == 1 else np.stack([take(pre[:, 0]), take(pre[:, 1])], 1)
    peak = np.max(np.abs(y)); s = 2 ** (bits - 1); y = np.round(y / peak * s) / s * peak
    hold = np.minimum((np.arange(len(x)) * rate / R).astype(int), n - 1); return filt(y[hold], 'low', top, order=4)

# ----------------------------------------------------------------- sounds --
def kick(low, top, bend, tail, click=0.3, fast=0.004, spike=0.0, d=1.5, hold=0.02, sec=None, tick=3500, knock=0.0):
    t = T(sec or min(1.4, hold + tail * 6.5)); f = low + (top - low) * ex(t, bend) + spike * ex(t, fast)
    body = np.sin(2 * np.pi * np.cumsum(f) / R + 0.25) * np.where(t < hold, 1.0, ex(t - hold, tail))
    x = drive(body, d)
    n = filt(nz(int(0.012 * R)), 'band', tick, 0.6) * ex(T(0.012), 0.0016)
    x = mix((x, 1.0), (n, click))
    if knock: x = mix((x, 1), (np.sin(2 * np.pi * 185 * t) * ex(t, 0.022), knock))
    return ends(x)
def low808(f0, sec, d, slide=0.035, up=3.2, tail=0.5, click=0.15, odd=0.0, tone=2600):
    t = T(sec); f = f0 * (1 + (up - 1) * ex(t, slide * 0.35) + 0.0 * t); a = np.where(t < 0.06, 1.0, ex(t - 0.06, tail))
    x = drive(np.sin(2 * np.pi * np.cumsum(f) / R) * a, d, odd); x = filt(x, 'low', tone)
    return ends(mix((x, 1.0), (filt(nz(int(0.01 * R)), 'band', 2500, .7) * ex(T(0.01), 0.0015), click)))
def snare(f1, f2, body, wires, lo=1500, hi=12000, tone=0.7, noise=0.8, snap=0.6, drop=1.35, d=1.6, sec=0.5, q=None):
    t = T(sec); bend = 1 + (drop - 1) * ex(t, 0.012); p = 2 * np.pi * np.cumsum(bend) / R
    b = np.sin(f1 * p) * ex(t, body) + 0.6 * np.sin(f2 * p + 0.7) * ex(t, body * 0.6) + 0.25 * np.sin(f2 * 1.78 * p) * ex(t, body * 0.35)
    n = filt(filt(nz(len(t)), 'high', lo), 'low', hi); n /= np.std(n) * 3; n *= 0.55 * ex(t, wires * 0.35) + 0.45 * ex(t, wires)
    s = filt(nz(len(t)), 'high', 2500) * ex(t, 0.0022) * 0.3
    return ends(drive(tone * b * 0.8 + noise * n * 1.6 + snap * s, d), .25)
def clap(f=1300, q=1.1, tail=0.09, gaps=(0, .0105, .0205, .031), sec=0.45, air=0.35, spread=0.6, d=1.6):
    t = T(sec); out = []
    for side in (0, 1):
        x = np.zeros(len(t))
        for k, g in enumerate(gaps):
            u = t - g - side * 0.0006 * k * spread; on = u >= 0; last = k == len(gaps) - 1
            x += on * nz(len(t)) * (ex(np.maximum(u, 0), tail) * 0.75 + ex(np.maximum(u, 0), 0.006) if last else ex(np.maximum(u, 0), 0.0045))
        x = filt(x, 'band', f, q) * 1.6 + filt(x, 'band', f * 2.3, 1.4) * 0.5 + air * 0.4 * filt(x, 'high', 6000); out.append(x)
    s = np.stack(out, 1); m = s.mean(1, keepdims=True); return drive((m + spread * (s - m)) * 0.9, d)
def metal(freqs, sec, tau, hp, noise=0.35, d=1.4, chick=0.5, tone_tau=None):
    """Square waves that don't fit together, the way drum machines make hats."""
    t = T(sec); x = np.zeros(len(t))
    for f in freqs:
        for k in range(1, int(20000 / f) + 1, 2): x += np.sin(2 * np.pi * k * f * t + rng.uniform(0, 6.28)) / k ** 0.6
    x /= np.std(x) * 3; n = nz(len(t)) / 3
    y = x * ex(t, tone_tau or tau) + noise * n * ex(t, tau) + chick * n * ex(t, 0.003)
    return drive(filt(filt(y, 'high', hp, order=4), 'low', 17000), d)
def cymbal(sec, lo, hi, tau, modes=420, wash=0.5, ping=0.0, seed=5, tilt=0.0, build=0.0):
    """Hundreds of modes that ring out each at its own pace, the high ones first."""
    r = np.random.default_rng(seed); t = T(sec); out = []; f = np.exp(r.uniform(np.log(lo), np.log(hi), modes)); tt = tau * (f / 3000) ** -0.55 * r.uniform(0.55, 1.4, modes)
    a = r.rayleigh(1, modes) * (f / 5000) ** tilt * np.exp(-((np.log(f / 6500)) / 1.35) ** 2)
    for side in (0, 1):
        ph = r.uniform(0, 6.28, modes); g = a * r.uniform(0.55, 1.0, modes); x = np.zeros(len(t))
        for k in range(modes): x += g[k] * np.exp(-t / tt[k]) * np.sin(2 * np.pi * f[k] * t + ph[k])
        x /= np.std(x[:R // 4]) * 3; w = filt(nz(len(t)), 'high', max(lo * 4, 3500)) / 3
        x += wash * w * (0.6 * ex(t, tau * 0.18) + 0.4 * ex(t, tau * 0.7)) + 0.7 * w * ex(t, 0.004)
        if build: x *= 1 - np.exp(-t / build) * 0.7
        out.append(x)
    s = np.stack(out, 1)
    if ping: s += ping * (np.sin(2 * np.pi * 3170 * t) * ex(t, .22) + .6 * np.sin(2 * np.pi * 4710 * t) * ex(t, .15))[:, None]
    return filt(s, 'low', 18000)
def tom(f, tail, bend=1.5, noise=0.12, d=1.3, second=1.5):
    t = T(min(1.2, tail * 6)); b = 1 + (bend - 1) * ex(t, 0.045); p = 2 * np.pi * f * np.cumsum(b) / R
    x = np.sin(p) * ex(t, tail) + 0.3 * np.sin(p * second) * ex(t, tail * 0.45) + 0.14 * np.sin(p * 2.14) * ex(t, tail * 0.3)
    return ends(drive(x + noise * filt(nz(len(t)), 'band', 1800, .5) * ex(t, 0.012) * 2, d))
def rim(f1=1720, f2=505, tau=0.011, d=2.0, wood=0.0):
    t = T(0.12); x = np.sin(2 * np.pi * f1 * t) * ex(t, tau) + 0.7 * np.sin(2 * np.pi * f2 * t) * ex(t, tau * 1.6) + 0.3 * filt(nz(len(t)), 'high', 3000) * ex(t, 0.0012)
    if wood: x += wood * np.sin(2 * np.pi * 912 * t) * ex(t, 0.02)
    return drive(x, d)
def block(f, tau=0.03, r=2.43): t = T(0.3); return drive(np.sin(2 * np.pi * f * t) * ex(t, tau) + .45 * np.sin(2 * np.pi * f * r * t) * ex(t, tau * .4) + .2 * nz(len(t)) * ex(t, .001), 1.3)
def bell2(f1, f2, tau, hp=400):
    t = T(tau * 6); x = sum(np.sin(2 * np.pi * f * k * t) / k ** .8 for f in (f1, f2) for k in (1, 3, 5, 7)); return drive(filt(x * (.6 * ex(t, tau) + .4 * ex(t, tau * .15)), 'band', (f1 + f2), 0.7) * 1.5, 1.5)
def shaker(tail=0.05, rise=0.018, hp=5200, back=0.45, gap=0.075, top=15000):
    t = T(0.26); n = filt(filt(nz(len(t)), 'high', hp), 'low', top); grains = np.abs(filt(nz(len(t)), 'low', 900)) ** 1.0; grains /= grains.mean()
    env = np.minimum(t / rise, 1) ** 2 * np.where(t < rise, 1, ex(t - rise, tail)); u = np.maximum(t - gap, 0); env2 = back * np.minimum(u / rise, 1) ** 2 * np.where(u < rise, 1, ex(u - rise, tail * .7))
    return n * (env + env2) * (0.55 + 0.45 * grains) * 0.4
def fingers(f=2300, sec=0.25, bright=0.5):
    t = T(sec); x = filt(nz(len(t)), 'band', f, 2.2) * ex(t, 0.009) * 3 + bright * filt(nz(len(t)), 'band', f * 1.9, 2) * ex(t, 0.004) * 2; u = np.maximum(t - .007, 0)
    return drive(x + 0.5 * (t > .007) * filt(nz(len(t)), 'band', f * .8, 2) * ex(u, .006) * 3, 1.8)
def hand(f, tau, slap=0.2, bend=1.12, r=(1, 1.59, 2.14, 2.65)):
    t = T(min(.9, tau * 6)); b = 1 + (bend - 1) * ex(t, .02); p = 2 * np.pi * f * np.cumsum(b) / R
    x = sum(g * np.sin(p * k + i) * ex(t, tau / (1 + .9 * i)) for i, (k, g) in enumerate(zip(r, (1, .35, .22, .12)))); return ends(drive(x + slap * filt(nz(len(t)), 'band', 2600, .8) * ex(t, .004) * 2.5, 1.2))
def jingles(sec=0.35, tau=0.07, seed=3): x = cymbal(sec, 4200, 15000, tau, modes=160, wash=.35, seed=seed, tilt=.2); t = T(sec); return x * (0.6 + 0.4 * np.sign(np.sin(2 * np.pi * 31 * t)) * ex(t, .05))[:, None]
def riser(sec=1.6, lo=300, hi=9000):
    t = T(sec); n = nz(len(t)); out = np.zeros(len(t)); B = 960; z = None
    for i in range(0, len(t), B):
        k = i / len(t); f = lo * (hi / lo) ** k; w = 2 * np.pi * f / R; a = np.sin(w) / 5; c = ([a / (1 + a), 0, -a / (1 + a)], [1, -2 * np.cos(w) / (1 + a), (1 - a) / (1 + a)])
        z = np.zeros(2) if z is None else z; out[i:i + B], z = signal.lfilter(*c, n[i:i + B], zi=z)
    return out * (t / sec) ** 2 * 3
def impact(sec=1.8): t = T(sec); f = 38 + 70 * ex(t, .09); return room(ends(drive(np.sin(2 * np.pi * np.cumsum(f) / R) * ex(t, .4) + .5 * filt(nz(len(t)), 'low', 900) * ex(t, .12), 2.2)), 1.4, .5, 4000)
def zap(f0=5200, f1=90, bend=.05, tau=.12): t = T(.5); return drive(np.sin(2 * np.pi * np.cumsum(f1 + (f0 - f1) * ex(t, bend)) / R) * ex(t, tau), 1.6)
def record(sec=.42):
    """A record pushed and pulled under the needle."""
    t = T(sec); v = np.sin(2 * np.pi * t / sec) * (1 + .3 * np.sin(2 * np.pi * 9 * t)); pos = np.cumsum(np.abs(v)) / R
    src = sum(np.sin(2 * np.pi * f * pos * 2.2 + k) / (k + 1) ** .6 for k, f in enumerate((310, 622, 930, 1555, 2170, 2790, 3700))); w = filt(nz(len(t)), 'band', 3200, .5)
    return drive((src * .5 + w * .7) * np.abs(v) ** .7 * np.minimum(t / .004, 1) * np.minimum((sec - t) / .02, 1), 1.6)

# ------------------------------------------------------------------- kits --
A = (337, 479, 611, 823, 1093, 1367); B = (411, 563, 727, 941, 1187, 1601)
def trap(): return [
    kick(46, 150, .032, .10, .35, spike=520, d=2.2, hold=.03), snare(196, 348, .055, .15, 1700, 14000, .6, .95, .9, 1.5, 2.0, .45), clap(1350, 1.0, .085), metal(A, .12, .021, 7600, .5),
    kick(52, 260, .018, .055, .6, spike=900, d=3.2, hold=.012, knock=.25), mix((snare(238, 412, .04, .11, 2400, 15000, .5, 1, 1, 1.6, 2.4, .4), .9), (clap(1700, 1.2, .06), .5)), rim(1810, 540), metal(A, .75, .17, 7000, .5, tone_tau=.14),
    low808(43.654, 2.4, 1.8, tail=.62), tom(98, .17), block(1180, .02), metal(B, .07, .011, 9000, .8, chick=.8), shaker(), room(fingers(), .22, .35), cymbal(2.4, 420, 16000, .75, seed=5), riser()]
def boombap():
    old = lambda x, r=26000, b=12, top=11500: crunch(x, r, b, top)
    return [old(punch(room(kick(56, 170, .024, .085, .7, d=1.7, hold=.02, knock=.45, tick=2600), .28, .22, 3500), .4, 3, .006, .08)),
    old(punch(room(snare(182, 331, .075, .17, 900, 9500, 1, .85, .8, 1.25, 1.8, .5), .35, .42, 5200), .35, 3.5, .008, .09)), old(room(clap(1100, .9, .07), .3, .35)), old(cymbal(.16, 2600, 15000, .022, 240, .7, seed=21).mean(1), top=12500),
    old(punch(room(kick(64, 210, .02, .06, .9, d=2.2, knock=.7, tick=2200), .22, .25, 3000), .4, 3, .005, .07)), old(punch(room(snare(224, 397, .06, .12, 1300, 10000, .9, .8, 1, 1.3, 2.2, .42), .25, .35), .35, 3, .006, .08)), old(room(rim(1480, 430, .014, 1.6, .5), .25, .3)), old(cymbal(.7, 2000, 14000, .19, 320, .6, seed=22), top=12500),
    low808(43.654, 1.5, 1.3, tail=.36, click=.2, tone=1400), old(room(tom(112, .2, 1.3, .2), .35, .35)), old(room(hand(238, .09, .3), .25, .3)), old(cymbal(.1, 3200, 15500, .012, 200, .9, seed=23).mean(1), top=12500),
    old(shaker(.045, .012, 4200, .5, .08)), old(room(fingers(1900), .3, .5)), old(cymbal(2.2, 360, 13000, .62, 420, .55, seed=24), 30000), record()]
def drill(): return [
    kick(49, 210, .02, .075, .5, spike=1100, d=3.0, hold=.02), mix((snare(262, 455, .035, .10, 2600, 16000, .55, .9, 1.1, 1.7, 2.6, .35), 1), (rim(2050, 610, .008), .35)), room(clap(1650, 1.3, .06, (0, .008, .017)), .3, .25, 9000), metal(B, .08, .014, 8600, .6, chick=.7),
    kick(43, 120, .04, .13, .25, d=2.4, hold=.05), room(snare(310, 540, .028, .13, 3000, 16000, .5, 1, 1, 1.5, 2, .4), .5, .3, 9000), rim(2240, 660, .007, 2.6), metal(B, .6, .13, 7800, .6),
    low808(43.654, 2.6, 3.4, tail=.75, odd=.12, tone=3600, up=4), tom(131, .13, 1.8), block(1710, .014), metal(A, .05, .008, 10000, 1, chick=1), shaker(.03, .01, 6500, .3), room(fingers(2700), .25, .3), cymbal(2.1, 600, 17000, .6, seed=31), impact()]
def lofi():
    soft = lambda x, top=6800: filt(crunch(x, 22000, 11, top), 'high', 30); dust = lambda x: mix((x, 1), (filt(nz(len(x)), 'band', 3000, .4) * .004, 1))
    return [dust(soft(room(kick(52, 118, .03, .10, .35, d=1.3, hold=.03, tick=1700, knock=.3), .25, .2, 2500), 5200)), dust(soft(room(snare(174, 306, .08, .16, 800, 7000, .9, .7, .4, 1.15, 1.3, .5), .4, .4, 4000))), dust(soft(room(clap(980, .8, .08, d=1.2), .35, .4, 4000))), soft(cymbal(.14, 2200, 11000, .024, 220, .8, seed=41).mean(1), 8000),
    dust(soft(room(kick(60, 140, .022, .07, .5, d=1.5, tick=1500, knock=.6), .2, .25, 2200), 4600)), dust(soft(room(rim(1240, 392, .018, 1.3, .8), .4, .5, 4000))), soft(room(rim(1650, 480, .012, 1.4, .3), .3, .35, 5000)), soft(cymbal(.65, 1800, 10500, .17, 300, .7, seed=42), 8000),
    low808(43.654, 1.7, 1.0, tail=.42, click=.05, tone=700), soft(room(tom(104, .22, 1.2, .1, 1.1), .4, .4, 3500)), soft(room(block(820, .035), .35, .4)), soft(cymbal(.09, 2800, 12000, .013, 180, 1, seed=43).mean(1), 8600),
    soft(shaker(.06, .02, 3400, .55, .09, 10000), 8800), soft(room(fingers(1700, bright=.2), .4, .6, 4500)), soft(cymbal(2.0, 340, 9500, .6, 380, .6, seed=44), 8000), dust(soft(record(.5)))]
def analog(): return [
    kick(48, 62, .06, .22, .28, spike=95, fast=.012, d=1.1, hold=.02, sec=1.3, tick=2800), snare(179, 334, .07, .11, 1900, 9000, .95, .75, .15, 1.02, 1.1, .4), clap(1050, 1.5, .11, (0, .010, .020, .030), .5, .1, .35, 1.2), metal(A, .11, .024, 7300, .08, 1.0, .15),
    kick(54, 80, .03, .11, .5, spike=140, fast=.008, d=1.5, hold=.01, tick=3200), snare(205, 382, .05, .07, 2400, 10000, 1, .55, .15, 1.02, 1.1, .3), rim(1710, 462, .009, 1.6), metal(A, .9, .22, 6700, .08, 1.0, .1),
    low808(43.654, 2.8, 1.05, tail=.8, up=1.9, click=.12, tone=2000), tom(92, .19, 1.22, .06, 1.05, 1.0), bell2(547, 811, .11), metal(A, .06, .012, 7600, .1, 1.0, .2),
    shaker(.022, .005, 6000, 0), block(2490, .024, 1.0), metal((263, 401, 587, 769, 1021, 1319), 2.0, .5, 4200, .25, 1.0, .2, .35), tom(165, .13, 1.2, .05, 1.05, 1.0)]
def club(): return [
    kick(50, 230, .028, .13, .45, spike=600, fast=.006, d=2.0, hold=.045, tick=4200), snare(188, 330, .065, .16, 1500, 13000, .75, .9, .5, 1.8, 1.5, .45), clap(1200, 1.0, .10, air=.6), metal(B, .12, .023, 7800, .7, 1.5),
    kick(47, 160, .04, .17, .3, spike=300, d=3.2, hold=.06), room(clap(1500, .8, .14, (0, .012, .024), .6, .7, 1.0), .7, .35, 9000), rim(1900, 520, .010, 2.4), cymbal(.8, 3000, 16500, .22, 300, .9, seed=61),
    low808(43.654, 1.4, 2.4, tail=.30, tone=3000), tom(120, .18, 1.9, .1), bell2(562, 845, .07), metal(B, .07, .010, 9500, 1, 1.5), shaker(.035, .008, 6000, .6, .062), room(fingers(2500), .4, .4), cymbal(2.6, 500, 17500, .85, 450, .7, seed=62), riser(1.9, 200, 12000)]
def live(): return [
    room(punch(kick(61, 128, .028, .11, .8, d=1.15, hold=.012, tick=3100, knock=.35), .5, 2, .008, .1), .5, .22, 3500), room(punch(snare(193, 341, .09, .19, 700, 12000, .9, .8, .9, 1.12, 1.2, .6), .5, 2, .01, .1), .6, .38, 7000), room(clap(1250, .7, .05, (0, .013), .3, .5, 1), .6, .5, 7000), room(cymbal(.2, 1900, 17000, .032, 340, .5, seed=71), .4, .10, 9000),
    room(kick(68, 150, .02, .075, 1, d=1.1, tick=3600, knock=.5), .4, .2, 3500), room(snare(231, 402, .06, .13, 1100, 14000, .9, .7, 1.2, 1.1, 1.3, .5), .7, .45, 8000), room(rim(1560, 470, .016, 1.2, .9), .6, .35, 6000), room(cymbal(.95, 1500, 16000, .27, 420, .5, seed=72), .4, .08, 9000),
    room(tom(73, .30, 1.16, .16, 1.1), .6, .28, 4000), room(tom(128, .22, 1.16, .18, 1.1), .6, .28, 4500), room(bell2(612, 879, .06), .5, .25), room(cymbal(.12, 2300, 17500, .018, 300, .6, seed=73), .4, .1, 9000),
    room(shaker(.05, .02, 4600, .5), .4, .15), room(jingles(), .4, .15), cymbal(3.0, 300, 17500, 1.0, 520, .5, seed=74), cymbal(2.0, 420, 15000, .7, 380, .12, .5, seed=75)]
def hands(): return [
    room(hand(82, .16, .25, 1.2), .4, .2, 3500), room(hand(298, .045, 1.2), .4, .25), room(clap(1400, .7, .035, (0, .009), .25, .4, 1), .5, .45, 7000), room(shaker(.03, .012, 5600, .0), .3, .12),
    room(hand(108, .13, .35, 1.15), .4, .2, 3500), room(hand(362, .035, 1.5), .4, .25), room(block(2480, .012, 1.52), .5, .3), room(jingles(.5, .12), .4, .15),
    room(hand(61, .28, .2, 1.25), .5, .25, 3000), room(hand(196, .14, .3), .45, .22), room(hand(422, .05, .5), .4, .22), room(jingles(.18, .03, 9), .3, .12),
    room(shaker(.06, .025, 4300, .6, .095), .4, .15), room(block(912, .03), .5, .3), room(bell2(1870, 2650, .5), .7, .2), room(hand(262, .16, .25), .45, .22)]
KITS = [('Trap', trap), ('Boom bap', boombap), ('Drill', drill), ('Lo-fi', lofi), ('Analog', analog), ('Club', club), ('Live', live), ('Hands', hands)]

# What a place is called where its usual name would be wrong.
NAMES = {'Trap': {'Perc': 'Block', 'FX': 'Riser'}, 'Boom bap': {'Perc': 'Conga', 'FX': 'Scratch'}, 'Drill': {'Perc': 'Tick', 'FX': 'Impact'},
         'Lo-fi': {'Snare 2': 'Side stick', 'Perc': 'Block', 'FX': 'Scratch'}, 'Analog': {'Perc': 'Cowbell', 'Shaker': 'Maracas', 'Snap': 'Clave', 'FX': 'Low tom'},
         'Club': {'Snare 2': 'Big clap', 'Perc': 'Cowbell', 'FX': 'Riser'}, 'Live': {'808': 'Floor tom', 'Perc': 'Cowbell', 'Snap': 'Tambourine', 'FX': 'Splash'},
         'Hands': dict(zip(ROLES, ['Low drum', 'Bongo', 'Claps', 'Short shake', 'Mid drum', 'Bongo high', 'Block high', 'Tambourine', 'Deep drum', 'Conga', 'Slap', 'Jingle', 'Shaker', 'Block', 'Triangle', 'Conga low']))}

# How loud each place is next to the kick: the same in every kit, so that a
# pattern keeps its balance when the kit changes. dB of the loudest tenth of a
# second, weighted the way loudness meters do.
LEVELS = {'Kick': 0, 'Kick 2': 0, '808': 0, 'Snare': 2, 'Snare 2': 1, 'Clap': 0, 'Rim': -4, 'Tom': -1, 'Perc': -4, 'Hat': -8, 'Hat 2': -9, 'Open hat': -7, 'Shaker': -10, 'Snap': -4, 'Crash': -4, 'FX': -5}
def heard(x):
    y = x if x.ndim == 2 else np.stack([x, x], 1); y = pad(y, max(len(y), R // 10))
    y = signal.lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1, -1.69065929318241, .73248077421585], y, axis=0); y = signal.lfilter([1, -2, 1], [1, -1.99004745483398, .99007225036621], y, axis=0)
    p = np.cumsum(np.concatenate([[0], np.sum(y ** 2, 1)])); w = R // 10; return 10 * np.log10(np.max(p[w:] - p[:-w]) / w + 1e-20)

def finish(x, role):
    x = x - np.mean(x, axis=0); x = filt(x, 'high', 24 if role in ('Kick', 'Kick 2', '808', 'Tom', 'FX') else 45)
    # Hardly any width is not worth a second channel.
    if x.ndim == 2 and np.sum((x[:, 0] - x[:, 1]) ** 2) < 0.025 * np.sum((x[:, 0] + x[:, 1]) ** 2): x = x.mean(1)
    e = np.max(np.abs(x), axis=1) if x.ndim == 2 else np.abs(x); top = e.max()
    first = 0 if role == 'FX' else max(0, np.argmax(e > top * .01) - 12)   # a pad answers at once
    x, e = x[first:], e[first:]; last = len(e) - np.argmax(e[::-1] > top * .0014); x = x[:min(len(x), last + 480)]
    n = min(960, len(x) // 6); x = x.copy(); shape = np.linspace(1, 0, n) ** 2; x[-n:] *= shape if x.ndim == 1 else shape[:, None]; x[:8] *= np.linspace(0, 1, 8) if x.ndim == 1 else np.linspace(0, 1, 8)[:, None]
    return x

def build(folder):
    shown = []
    for k, (name, make) in enumerate(KITS):
        global rng
        rng = np.random.default_rng(100 + k); sounds = [finish(x, r) for r, x in zip(ROLES, make())]; assert len(sounds) == len(ROLES)
        # As loud as the kick can be made; the others follow. A sound that is all
        # peak is held down instead of holding down the kit.
        gains = [LEVELS[r] - 7.5 - heard(x) for r, x in zip(ROLES, sounds)]; out = []
        for r, x, g in zip(ROLES, sounds, gains):
            y = x * db(g); over = np.max(np.abs(y)) / db(-.5)
            if over > 1: y = drive(y / db(-.5), min(1.0 + (over - 1) * .9, 3.0)); y = y / max(1, np.max(np.abs(y))) * db(-.5)
            out.append(y)
        path = os.path.join(folder, name.lower().replace(' ', '-').replace('-fi', 'fi') + '-1'); os.makedirs(path, exist_ok=True)
        shown.append(dict(id=os.path.basename(path), name=name, sounds=[NAMES[name].get(r, r) for r in ROLES], frames=[len(y) for y in out]))
        for i, (r, y) in enumerate(zip(ROLES, out)):
            s = np.clip(np.round(y * 32767 + (rng.uniform(-.5, .5, y.shape) + rng.uniform(-.5, .5, y.shape)) * (np.abs(y) > 0)), -32768, 32767).astype('<i2')
            with wave.open(os.path.join(path, f'{i:02d}.wav'), 'wb') as w: w.setnchannels(y.ndim); w.setsampwidth(2); w.setframerate(R); w.writeframes(s.tobytes())
    size = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(folder) for f in fs); print(f'{len(KITS)} kits, {len(KITS) * 16} sounds, {size / 1e6:.1f} MB'); json.dump(shown, open(os.path.join(folder, 'index.json'), 'w'), indent=1)

if __name__ == '__main__': build(sys.argv[1])
