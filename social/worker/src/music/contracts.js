// What the parts of Deivox that make music tell the parts that find it, and
// the other way round (docs/listener-radio/CONTRACTS.md). A maker hands in one
// small note about a beat; what it means in Deivox's words is worked out here
// from the beat's recipe, so that nobody can put words in that aren't in it.

import { fail } from '../util.js';
import { known } from './taxonomy.js';
import { readKey, keyName, NOTES } from './measure.js';

export const CONTRACT = 1;

const STYLE = { Trap: 'trap', BoomBap: 'boom bap', Drill: 'drill', Lofi: 'lo-fi', RnB: 'r&b', Rock: 'rock', Metal: 'metal', Country: 'country' };
const MOODS = { Dark: 'dark', Warm: 'warm', Bright: 'happy', Tense: 'tense', Dreamy: 'dreamy', Hard: 'aggressive' };
/** The beat maker's sounds in the list's words. One that isn't here is left out and not guessed. */
const SOUNDS = [[/808/, '808'], [/sub bass/, 'sub bass'], [/double bass|upright bass/, 'upright bass'], [/electric bass|finger bass|slide bass/, 'bass guitar'], [/synth bass|reese|round bass/, 'synth bass'],
  [/rhodes|electric keys|fm keys|soft keys/, 'electric piano'], [/piano/, 'piano'], [/organ/, 'organ'], [/clav|harpsichord/, 'harpsichord'], [/bells|music box|glock/, 'bells'], [/marimba|vib|kalimba|thumb piano/, 'mallets'],
  [/palm mute/, 'distorted guitar'], [/electric guitar|clean guitar|muted guitar|jazz guitar|live electric/, 'electric guitar'], [/acoustic|nylon/, 'acoustic guitar'], [/steel guitar|pedal steel|steel bend|live steel/, 'slide guitar'], [/steel drum/, 'steel drum'], [/banjo/, 'banjo'], [/sitar/, 'sitar'], [/harp|koto/, 'harp'],
  [/fiddle|violin/, 'violin'], [/cello/, 'cello'], [/strings|spiccato|pizzicato/, 'strings'], [/brass|horn/, 'brass'], [/trumpet/, 'trumpet'], [/sax/, 'saxophone'], [/flute|ocarina/, 'flute'], [/clarinet/, 'woodwinds'], [/pad/, 'synth pad'], [/choir|voices/, 'choir sound'], [/pluck/, 'plucks'], [/lead|super saw/, 'synth lead']];
const PLACES = { Intro: 1, Hook: 1, Verse: 1, 'Pre-hook': 1, Bridge: 1, Break: 1, Outro: 1 };
const whole = (v, a, b) => (Number.isInteger(v) && v >= a && v <= b ? v : null);

// How much a bar pushes against its own beat ------------------------------------------
// After Longuet-Higgins and Lee (1984): a hit on a weak step that is held over a stronger, silent one is a
// syncopation, and counts by how much stronger that one is. Witek and others (2014) found that drum breaks with a
// medium amount of it made people want to move the most. They weigh the drums against each other as well, which this
// doesn't, so the numbers here are for holding beats against each other and not against theirs.
const WEIGHT = { 16: [0, -4, -3, -4, -2, -4, -3, -4, -1, -4, -3, -4, -2, -4, -3, -4], 12: [0, -3, -3, -2, -3, -3, -1, -3, -3, -2, -3, -3], 8: [0, -3, -2, -3, -1, -3, -2, -3] };
/**
 * Of one part, for one bar that goes round: 'x..x..x...x.x...'. A strong step isn't silent where [other] plays it, so a
 * snare on two and four over a kick on one and three is no syncopation. Null for something that isn't a bar.
 */
export function syncopation(bar, other = null) {
  const w = WEIGHT[bar?.length];
  if (!w || !/^[x.]+$/.test(bar)) return null;
  let sum = 0;
  for (let i = 0; i < bar.length; i++) {
    if (bar[i] !== 'x') continue;
    let most = 0;
    for (let k = 1; k < bar.length && bar[(i + k) % bar.length] !== 'x'; k++) if (other?.length !== bar.length || other[(i + k) % bar.length] !== 'x') most = Math.max(most, w[(i + k) % bar.length] - w[i]);
    sum += most;
  }
  return sum;
}
/** Of a beat: its kick and its snare, over all the bars that are given ({kick: [bar, ...], snare: [...]}). Hats keep time and say little. */
export function grooveOf(parts) {
  const bars = (k) => (Array.isArray(parts?.[k]) ? parts[k] : []).slice(0, 16).map((b) => (syncopation(b) === null ? null : b));
  const per = [['kick', 'snare'], ['snare', 'kick']].map(([k, o]) => { const over = bars(o); return bars(k).map((b, i) => b && syncopation(b, over[i % (over.length || 1)])).filter((x) => x !== null); }).filter((l) => l.length);
  return per.length ? Math.round(per.reduce((n, l) => n + l.reduce((a, b) => a + b, 0) / l.length, 0) * 10) / 10 : null;
}

/** A recipe line of the beat maker (BeatShape.kt, toText), as far as it says what kind of beat it is. Null for anything else. */
export function readRecipe(text) {
  if (typeof text !== 'string' || text.length > 8000 || !/^deivox-beat [12];[\w\-.=,;~]*$/.test(text)) return null;
  const [head, ...rest] = text.split(';'), at = Object.fromEntries(rest.map((x) => [x.slice(0, x.indexOf('=')), x.slice(x.indexOf('=') + 1)]));
  const p = (at.base || '').split(',');
  if (!STYLE[at.style] || p.length !== 13) return null;
  const [mood, energy, complexity, bpm, key, scale, blend, voice, sky] = p.slice(4);
  const with_ = blend === '-' ? null : blend.split('~');
  if (!(whole(Number(energy), 1, 5) && whole(Number(complexity), 1, 5))) return null;
  return { engine: Number(head.at(-1)), style: at.style, mood, energy: Number(energy), complexity: Number(complexity), length: p[3], voice, blend: with_ && STYLE[with_[0]] ? { with: with_[0], amount: Number(with_[1]) } : null, sky: sky === '-' ? null : sky.split('~')[0], asked: { bpm: at.bpm ?? (bpm === '-' ? null : bpm), key: at.key ?? (key === '-' ? null : key), scale: scale === '-' ? null : scale } };
}

/**
 * What a maker hands in: {v: 1, recipe, engine, bpm, key, meter?, crowd?, sections: [{name, bar, bars}], sounds:
 * [names], prints: {Drums: '...'}, clear, drums?: {kick: ['x...x...x...x...'], snare: [...]}}. Gives {version, facts} for music_facts, or refuses.
 */
export function readMade(m) {
  if (!m || typeof m !== 'object' || m.v !== CONTRACT) fail(400, 'bad_made', 'This isn’t a note Deivox knows');
  const r = readRecipe(m.recipe), bpm = Number(m.bpm), key = readKey(m.key), groove = grooveOf(m.drums);
  if (!r || !(bpm >= 40 && bpm <= 240)) fail(400, 'bad_made', 'This isn’t a note Deivox knows');
  const engine = whole(m.engine, 1, 9999) ?? 1;
  const sections = (Array.isArray(m.sections) ? m.sections : []).slice(0, 24).filter((s) => PLACES[s?.name] && whole(s.bar, 0, 999) !== null && whole(s.bars, 1, 64)).map((s) => [s.name, s.bar, s.bars]);
  const names = [...new Set((Array.isArray(m.sounds) ? m.sounds : []).slice(0, 24).map((s) => String(s).toLowerCase()).map((s) => SOUNDS.find(([re]) => re.test(s))?.[1]).filter(Boolean))];
  const prints = Object.entries(m.prints && typeof m.prints === 'object' ? m.prints : {}).filter(([k, v]) => ['Drums', 'Bass', 'Melody', 'Chords'].includes(k) && /^\d{1,10}$/.test(v));
  const f = {
    sound: [{ term: STYLE[r.style] }, ...(r.blend && r.blend.amount >= 20 && r.blend.with !== r.style ? [{ term: STYLE[r.blend.with], sure: Math.round(Math.min(0.8, r.blend.amount / 100)  * 100) / 100 }] : [])],
    ...(MOODS[r.mood] && { mood: [MOODS[r.mood]] }), energy: r.energy, bpm: Math.round(bpm * 100) / 100, meter: /^([2-9]|1[0-5])\/(4|8|16)$/.test(m.meter) ? m.meter : '4/4', voice: ['instrumental'],
    ...(key && { key: keyName(key) }), ...(names.length && { instrument: names.filter((n) => known('instrument', n)) }),
    ...(whole(m.crowd, 0, 100) !== null && { room: Math.round((1 - m.crowd / 100) * 100) / 100 }),
    ...(sections.length && { form: JSON.stringify(sections) }), ...(prints.length && { print: prints.map(([k, v]) => ({ term: `${k}:${v}` })) }),
    ...(groove !== null && { groove }), recipe: m.recipe, clear: m.clear === true ? 'yes' : 'no',
  };
  return { version: `beat maker ${r.engine}.${engine}`, facts: f };
}

/**
 * What somebody who writes on a beat needs: how fast, how many syllables sit well in a bar (the same sum as
 * Writer.kt), how much room a voice has, and where the parts are. Null while nobody knows how fast it is.
 */
export function pocketOf(profile, form = []) {
  const n = profile?.n ?? {};
  if (!n.bpm || n.bpm[1] < 0.4) return null;
  const meter = n.meter?.[0] ?? null, beats = meter?.endsWith('/4') ? Number(meter.split('/')[0]) : 4, seconds = beats * 60 / Math.round(n.bpm[0]);
  const most = Math.min(4 * beats, Math.max(4, Math.round(seconds * 6)));
  return { v: CONTRACT, bpm: n.bpm[0], sure: n.bpm[1], from: n.bpm[2], key: n.key?.[0] ?? null, meter, beats, syllables: [Math.min(most - 1, Math.max(3, Math.round(seconds * 4))), most], room: n.room?.[0] ?? null, parts: form.map(([name, bar, bars]) => ({ name, bar, bars })) };
}

/** How many of the four parts two beats have note for note in common: three make them twins. */
export const sameParts = (a, b) => a.filter((x) => b.includes(x)).length;
export { NOTES };
