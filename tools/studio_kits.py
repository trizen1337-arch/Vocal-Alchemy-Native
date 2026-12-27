#!/usr/bin/env python3
"""The second kits for what is made in a bedroom: "Night trap" (trap-2), "Drill, tight" (drill-2), "Dusty room" (lofi-2)
and "Slow jam" (rnb-1). Each sound is a few laid on top of each other: something computed for the weight, something recorded
for the skin of it. The kicks leave the lowest octave to the 808.

The recordings, all CC0 1.0 (public domain):
  Virtuosity Drums   github.com/sfzinstruments/virtuosity_drums   kick, snare, hats, shaker, tambourine
  VCSL               github.com/sgossner/VCSL                      claps, snares, cymbals, shaker, triangle, bell tree, wood
Everything else is computed by the functions of tools/starter_drums.py.

  python3 tools/studio_kits.py <folder with the clones> app/src/main/assets/kits
Needs numpy, scipy, soundfile."""
import glob, io, json, os, subprocess, sys, wave
import numpy as np, soundfile as sf
from scipy import signal
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import starter_drums as D
from starter_drums import *
SRC, OUT = sys.argv[1], sys.argv[2]
A = (337, 479, 611, 823, 1093, 1367); B = (411, 563, 727, 941, 1187, 1601); M8 = (205.3, 304.4, 369.6, 522.7, 540, 800)

def stereo(x): return x if x.ndim == 2 else np.stack([x, x], 1)
def at48(x, r): return x if r == R else signal.resample_poly(x, 160, 147, axis=0)
def begin(x, pre=20): e = np.max(np.abs(stereo(x)), 1); i = int(np.argmax(e > e.max() * .04)); return x[max(0, i - pre):]
def unit(x): return x / (np.abs(x).max() + 1e-9)
def vcsl(path): f = glob.glob(glob.escape(f'{SRC}/VCSL/') + path); assert len(f) == 1, (path, f); x, r = sf.read(f[0], always_2d=True); return unit(begin(at48(x, r)))
def virt(name, **how):
    """The same hit from several places in the room."""
    d = name.split('_')[0]; all = []
    for m, v in how.items():
        raw = subprocess.run(['git', '-C', f'{SRC}/virtuosity_drums', 'show', f'HEAD:Samples/{m}/{d}/{m}_{name}.flac'], capture_output=True, check=True).stdout; x, r = sf.read(io.BytesIO(raw), always_2d=True); all.append(at48(x, r) * v)
    n = max(map(len, all)); return unit(begin(sum(np.pad(a, ((0, n - len(a)), (0, 0))) for a in all)))
def cutoff(x, sec, tail=.5): n = min(len(x), int(sec * R)); x = x[:n].copy(); k = int(n * tail); w = np.linspace(1, 0, k) ** 2; x[-k:] *= w if x.ndim == 1 else w[:, None]; return x
def turned(x, semis): return signal.resample(x, int(len(x) / 2 ** (semis / 12)), axis=0)
def band(x, lo, hi): return filt(filt(x, 'high', lo), 'low', hi)
def clip(x, d): return drive(unit(x), d)
def middle(x): return x.mean(1) if x.ndim == 2 else x
def spread(x, by): m = stereo(x).mean(1, keepdims=True); return m + (stereo(x) - m) * by
def old(x, semis=0, rate=26000, bits=12, top=9000): return filt(crunch(turned(x, semis), rate, bits, top), 'high', 35)
def tight(x, ms):
    """No later than this after the pad is hit: what is loudest in it. Ten hands and a shaker take their time."""
    i = int(np.argmax(np.abs(stereo(x)).max(1))); f = max(0, i - int(ms * R / 1000)); x = x[f:].copy(); n = min(48, len(x)); x[:n] *= np.linspace(0, 1, n)[:, None] if x.ndim == 2 else np.linspace(0, 1, n); return x
def strikes(xs, gaps): return mix(*[(late(x, g), v) for x, (g, v) in zip(xs, gaps)])
def claps(n): return [tight(vcsl(f'Idiophones/Struck Idiophones/Claps/Clap_rr{i}.wav'), 4) for i in n]
def swell(path, sec, top=14000):
    """A cymbal that comes up and is taken away on the one: it is over exactly at its end."""
    f = glob.glob(glob.escape(f'{SRC}/VCSL/') + path)[0]; x, r = sf.read(f, always_2d=True); x = at48(x, r); e = signal.sosfiltfilt(signal.butter(1, 4, fs=R, output='sos'), np.abs(x).max(1)); end = int(np.argmax(e)); x = x[max(0, end - int(sec * R)):end].copy()
    x *= (np.linspace(0, 1, len(x)) ** 1.6)[:, None]; k = int(.012 * R); x[-k:] *= np.linspace(1, 0, k)[:, None]; return filt(unit(x), 'low', top)

def trap2():
    real = virt('kick_snoff_vl4_rr1', kickmic=1, oh=.3); snare1 = vcsl('Membranophones/Struck Membranophones/Snare Drum, Modern 1/Snare2_HitSN_v9_rr1_Mid.wav'); shot = virt('snare_rimshot_vl11', snaremic=.7, oh=1)
    k = clip(mix((kick(57, 210, .020, .055, .95, spike=1700, fast=.0024, d=2.6, hold=.022, tick=4600, sec=.34), 1), (cutoff(filt(middle(real), 'high', 140), .14), .55), (cutoff(band(middle(real), 2200, 11000), .035), 1.5)), 2.2)
    s = clip(mix((snare(205, 372, .050, .13, 2100, 16000, .62, .85, .9, 1.55, 2.1, .40), 1), (cutoff(filt(snare1, 'high', 260), .30), .55), (cutoff(filt(spread(shot, 1.4), 'high', 900), .20), .45)), 1.9)
    c = clip(mix((filt(spread(strikes(claps((1, 3, 5)), ((0, .7), (.008, .75), (.017, 1))), 1.5), 'high', 500), 1), (clap(1450, 1.1, .075, (0, .008, .015, .022), spread=.9), .75)), 1.7)
    hat = mix((metal(M8, .10, .020, 7800, .35, 1.4, .6), .8), (cutoff(filt(virt('hh_closed_vl3_rr1', oh=1), 'high', 5200), .075), .55)); hat2 = filt(turned(hat, -4), 'high', 5200)
    return [cutoff(k, .32), cutoff(bell(s, 200, 2, 1.2), .36), cutoff(c, .42), cutoff(middle(hat), .085), clip(mix((kick(50, 170, .03, .10, .3, spike=700, d=3, hold=.03, sec=.5), 1), (cutoff(filt(middle(real), 'high', 120), .16), .5)), 1.8), cutoff(clip(mix((snare(300, 520, .03, .07, 3000, 16000, .5, 1, .9, 1.4, 2.2, .3), 1), (cutoff(filt(middle(shot), 'high', 1500), .1), .5)), 1.6), .2),
        cutoff(clip(filt(vcsl('Idiophones/Struck Idiophones/Woodblock/wood_click_f_rr1.wav'), 'high', 500), 1.6), .12), cutoff(mix((metal(M8, .5, .13, 7200, .4, tone_tau=.12), 1), (cutoff(filt(virt('hh_half_vl4_rr1', oh=1), 'high', 4500), .4), .6)), .42),
        low808(43.654, 2.4, 2.4, tail=.7, tone=2200, click=.2), cutoff(room(tom(118, .15, 1.7, .08, 1.6), .3, .2, 5000), .5), cutoff(clip(turned(vcsl('Idiophones/Struck Idiophones/Woodblock/wood_click_ff.wav'), -5), 1.4), .16), cutoff(middle(hat2), .10),
        cutoff(tight(filt(vcsl('Idiophones/Struck Idiophones/Shaker, Small/Mid_ShakerHighFaster_Down_rr1.wav'), 'high', 3500), 22), .16), cutoff(mix((fingers(2500), 1), (cutoff(filt(vcsl('Idiophones/Struck Idiophones/Claps/SoloClap_vl2.wav'), 'high', 1400), .12), .5)), .2),
        cutoff(mix((filt(vcsl('Idiophones/Struck Idiophones/Suspended Cymbal 2/susCymb2_hit_f1.wav'), 'high', 380), 1), (cymbal(2.4, 700, 17000, .55, seed=81), .35)), 2.4, .8), swell('Idiophones/Struck Idiophones/Suspended Cymbal 1/susCymb1_cresc_2s.wav', 1.6)]
def drill2():
    real = virt('kick_snoff_vl4_rr1', kickmic=1, oh=.2); snare3 = vcsl('Membranophones/Struck Membranophones/Snare Drum, Modern 1/Snare2_HitSN_v7_rr1_Mid.wav'); shot = virt('snare_rimshot_vl11', snaremic=1, oh=.6)
    k = clip(mix((kick(60, 260, .016, .060, .95, spike=1900, fast=.0024, d=3.4, hold=.02, tick=4800, sec=.34), 1), (cutoff(filt(middle(real), 'high', 160), .12), .6)), 3.0)
    s = clip(mix((snare(278, 470, .030, .085, 2800, 17000, .55, .9, 1.1, 1.7, 2.8, .28), 1), (cutoff(filt(turned(snare3, 3), 'high', 350), .20), .6), (cutoff(filt(turned(shot, 2), 'high', 1200), .12), .5)), 2.4)
    c = clip(mix((filt(spread(strikes(claps((2, 6)), ((0, .9), (.007, 1))), 1.6), 'high', 700), 1), (clap(1750, 1.3, .055, (0, .008, .017), spread=1), .7)), 1.9)
    hat = mix((metal(B, .08, .013, 8600, .5, chick=.7), .7), (cutoff(filt(turned(virt('hh_closed_vl3_rr1', oh=1), 1), 'high', 6000), .06), .6))
    tri = vcsl('Idiophones/Struck Idiophones/Triangles/Triangle1_Hit_v2_rr1_Mid.wav')
    return [cutoff(k, .30), cutoff(room(s, .35, .16, 9000), .30), cutoff(c, .34), cutoff(middle(hat), .07), clip(kick(47, 130, .04, .12, .3, spike=500, d=3, hold=.05, sec=.6), 2), cutoff(clip(mix((snare(360, 610, .022, .06, 3200, 17000, .5, 1, 1, 1.5, 2.4, .24), 1), (cutoff(filt(turned(middle(shot), 5), 'high', 1800), .08), .6)), 1.8), .18),
        cutoff(clip(filt(virt('snare_crossstick_vl14', snaremic=1, oh=.8), 'high', 380), 1.8), .13), cutoff(mix((metal(B, .4, .10, 7800, .6), 1), (cutoff(filt(virt('hh_half_vl4_rr1', oh=1), 'high', 5000), .3), .5)), .32),
        low808(43.654, 2.6, 4.2, tail=.8, odd=.12, tone=3200, up=3.6), cutoff(room(tom(150, .11, 2.0, .06, 1.8), .3, .2, 5000), .4), cutoff(filt(tri, 'high', 900), 1.1, .8), cutoff(middle(filt(turned(hat, 4), 'high', 8000)), .05),
        cutoff(tight(filt(vcsl('Idiophones/Struck Idiophones/Shaker, Small/Mid_ShakerHighFaster_Up_rr1.wav'), 'high', 4500), 22), .11), cutoff(fingers(2900), .16), cutoff(filt(vcsl('Idiophones/Struck Idiophones/Suspended Cymbal 1/susCymb1_hit_f1.wav'), 'high', 500), 2.2, .8), swell('Idiophones/Struck Idiophones/Suspended Cymbal 2/susCymb2_cresc_2.5s2.wav', 1.6)]
def lofi2():
    k = virt('kick_snoff_vl4_rr1', kickmic=1, lofi=.6, room=.3); s = virt('snare_center_vl12', snaremic=.8, lofi=.7, oh=.8, room=.5); stick = virt('snare_crossstick_vl14', snaremic=.8, lofi=.6, room=.7); g = virt('snare_offcenter_vl12', snaremic=.7, lofi=1, oh=.4)
    worn = lambda x, semis=0, top=6500: old(x, semis, 22000, 11, top)
    return [cutoff(worn(clip(mix((middle(k), 1), (kick(54, 112, .026, .09, 0, d=1.3, hold=.03, sec=.4), .8)), 1.4), -2, 4200), .40), cutoff(worn(room(clip(mix((s, 1), (snare(176, 300, .06, .10, 900, 6000, .8, .5, .2, 1.1, 1.2, .3), .35)), 1.3), .4, .22, 4500), -2, 6500), .42),
        cutoff(worn(room(strikes(claps((4, 6)), ((0, .8), (.014, 1))), .4, .25, 4500), -2, 5200), .4), cutoff(filt(worn(middle(virt('hh_closed_vl3_rr1', oh=1, lofi=.4)), -1, 8800), 'high', 1100), .12, .6), cutoff(worn(clip(middle(virt('kick_snon_vl3_rr2', kickmic=.7, lofi=1, room=.6)), 1.3), -3, 3600), .42), cutoff(worn(middle(g), -1, 6000), .2),
        cutoff(worn(room(stick, .4, .25, 4500), -2, 6000), .28), cutoff(worn(virt('hh_half_vl4_rr1', oh=1, lofi=.5), -1, 8000), .6, .7), low808(43.654, 1.7, 1.0, tail=.42, click=.05, tone=700), cutoff(worn(middle(virt('ltom_center_vl15', lofi=1, oh=.5, room=.6)), -2, 3800), .5),
        cutoff(worn(turned(vcsl('Idiophones/Struck Idiophones/Woodblock/wood_click_mp.wav'), -7), 0, 5000), .2), cutoff(filt(worn(middle(virt('hh_pedal_vl3_rr1', oh=1, lofi=.4)), -1, 8800), 'high', 1100), .11, .6), cutoff(filt(worn(tight(vcsl('Idiophones/Struck Idiophones/Shaker, Small/Mid_ShakerDouble_Down_rr1.wav'), 25), 0, 8200), 'high', 1500), .2), cutoff(worn(vcsl('Idiophones/Struck Idiophones/Tambourine 1/Tamb1_Hit_v1_rr1_Mid.wav'), 0, 7500), .3),
        cutoff(worn(vcsl('Idiophones/Struck Idiophones/Suspended Cymbal 1/susCymb1_hit_mp1.wav'), -1, 7000), 2.2, .8), swell('Idiophones/Struck Idiophones/Suspended Cymbal 1/susCymb1_cresc_2s.wav', 1.9, 5500)]
def rnb1():
    real = virt('kick_snoff_vl4_rr1', kickmic=1, oh=.3); snapped = fingers(2250, .22, .4); solo = vcsl('Idiophones/Struck Idiophones/Claps/SoloClap_vl3.wav')
    wet = lambda x, a=.3, size=1.1: room(x, size, a, 7500, 450)
    hat = mix((metal(M8, .10, .017, 8200, .4, 1.2, .5), .7), (cutoff(filt(virt('hh_closed_vl3_rr1', oh=1), 'high', 6000), .07), .55))
    return [cutoff(clip(mix((kick(50, 132, .028, .12, .6, spike=800, fast=.003, d=1.8, hold=.04, tick=3600, sec=.6), 1), (cutoff(filt(middle(real), 'high', 150), .12), .35)), 1.5), .5),
        cutoff(wet(clip(mix((snare(188, 340, .055, .11, 1700, 14000, .7, .8, .6, 1.3, 1.5, .35), 1), (cutoff(filt(virt('snare_center_vl34', snaremic=1, oh=1), 'high', 220), .28), .55)), 1.4), .28), .7), cutoff(wet(clip(mix((filt(spread(strikes(claps((1, 2, 4)), ((0, .7), (.009, .8), (.019, 1))), 1.7), 'high', 600), 1), (snapped, .6)), 1.4), .3), .75), cutoff(middle(hat), .08),
        cutoff(clip(kick(44, 96, .05, .17, .2, d=1.5, hold=.05, sec=.8), 1.3), .7), cutoff(filt(virt('snare_center_vl12', snaremic=1, oh=.8), 'high', 180), .2), cutoff(wet(filt(virt('snare_crossstick_vl14', snaremic=1, oh=.6), 'high', 300), .3), .5), cutoff(mix((metal(M8, .5, .14, 7400, .4), 1), (cutoff(filt(virt('hh_open_vl3_rr1', oh=1), 'high', 5000), .45), .5)), .45),
        low808(43.654, 2.8, 1.3, tail=.8, up=2.2, click=.1, tone=1800), cutoff(wet(tom(96, .2, 1.3, .06), .25), .7), cutoff(wet(filt(vcsl('Idiophones/Struck Idiophones/Triangles/Triangle1_Hit_v1_rr1_Mid.wav'), 'high', 900), .2), .5), cutoff(middle(filt(turned(hat, -3), 'high', 5500)), .09), cutoff(tight(filt(vcsl('Idiophones/Struck Idiophones/Shaker, Small/Mid_ShakerLowFaster_Down_rr1.wav'), 'high', 3000), 22), .17),
        cutoff(wet(clip(mix((snapped, 1), (cutoff(filt(solo, 'high', 1500), .1), .35)), 1.3), .35), .6), cutoff(filt(vcsl('Idiophones/Struck Idiophones/Suspended Cymbal 2/susCymb2_hit_mp1.wav'), 'high', 450), 2.4, .8), cutoff(filt(vcsl('Idiophones/Struck Idiophones/Bell Tree/Stroke/BellTree_Stroke_4_Mid.wav'), 'high', 900), 2.6, .7)]

KITS2 = [('trap-2', 'Night trap', trap2, {'Perc': 'Block', 'FX': 'Swell'}, 'trap-1'), ('drill-2', 'Drill, tight', drill2, {'Perc': 'Triangle', 'FX': 'Swell'}, 'drill-1'), ('lofi-2', 'Dusty room', lofi2, {'Snare 2': 'Soft snare', 'Perc': 'Block', 'Snap': 'Tambourine', 'FX': 'Swell'}, 'lofi-1'), ('rnb-1', 'Slow jam', rnb1, {'Snare 2': 'Soft snare', 'Perc': 'Triangle', 'FX': 'Bell tree'}, 'lofi-2')]
def write(k, id, name, make, names, after):
    D.rng = np.random.default_rng(300 + k); sounds = make(); assert len(sounds) == len(ROLES); path = os.path.join(OUT, id); os.makedirs(path, exist_ok=True); frames = []
    for i, (r, x) in enumerate(zip(ROLES, sounds)):
        x = finish(x, r) if r != 'FX' or 'Swell' not in names.values() else filt(x - x.mean(0), 'high', 60)
        y = x * db(LEVELS[r] - 7.5 - heard(x)); over = np.max(np.abs(y)) / db(-.5)
        if over > 1: y = drive(y / db(-.5), min(1 + (over - 1) * .9, 3)); y = y / max(1, np.max(np.abs(y))) * db(-.5)
        s = np.clip(np.round(y * 32767), -32768, 32767).astype('<i2'); frames.append(len(y))
        with wave.open(os.path.join(path, f'{i:02d}.wav'), 'wb') as w: w.setnchannels(y.ndim); w.setsampwidth(2); w.setframerate(R); w.writeframes(s.tobytes())
    index = os.path.join(OUT, 'index.json'); all = [k for k in json.load(open(index)) if k['id'] != id]; at = next((i + 1 for i, k in enumerate(all) if k["id"] == after), len(all)); all.insert(at, dict(id=id, name=name, sounds=[names.get(r, r) for r in ROLES], frames=frames))
    json.dump(all, open(index, 'w'), indent=1, ensure_ascii=False); open(index, 'a').write('\n'); print(name, [round(f / 480) / 100 for f in frames], f"{sum(os.path.getsize(os.path.join(path, f)) for f in os.listdir(path)) / 1e6:.1f} MB")
if __name__ == '__main__':
    for k, how in enumerate(KITS2): write(k, *how)
