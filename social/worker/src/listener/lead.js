// What a song is judged by first: its words, its sound, or both. A lyrical
// rapper wants the words read; a singer wants to know what the song does.
//
// The artist's own word comes first: the tags, and whether the voice is sung or
// rapped. How the words were heard backs that up or stands in for it. Where
// these pull different ways he covers both lightly and doesn't guess.
//
// Off unless BARVIS_LEADS is on (barvis.js). Nothing here asks a model.

import { LISTS, known, upward, termOf } from '../music/taxonomy.js';

/**
 * How much a kind of music leans on its words: 1 all words, 0 all sound. Written by hand, as the word lists are. A sound
 * without a number of its own takes the one of what it belongs to, so only what differs from its family stands here.
 */
const SOUND = {
  'hip hop': 0.7, 'boom bap': 0.85, trap: 0.4, 'melodic trap': 0.3, plugg: 0.3, drill: 0.5, 'sample drill': 0.65, melodic: 0.3, 'lo-fi': 0.3, underground: 0.85, 'west coast': 0.6, 'g-funk': 0.5, hyphy: 0.35, southern: 0.6, 'chopped and screwed': 0.3,
  crunk: 0.3, bounce: 0.2, 'country rap': 0.6, 'east coast': 0.8, phonk: 0.15, rage: 0.25, 'cloud rap': 0.3, 'emo rap': 0.5, 'jazz rap': 0.75, 'conscious hip hop': 0.95, 'abstract hip hop': 0.9, 'hardcore hip hop': 0.8, horrorcore: 0.8, 'punk rap': 0.35,
  chopper: 0.8, 'christian hip hop': 0.8, 'pop rap': 0.45, grime: 0.7,
  club: 0.15, 'r&b': 0.25, soul: 0.3, funk: 0.15, gospel: 0.35, worship: 0.5, blues: 0.45, jazz: 0.1, 'vocal jazz': 0.3, pop: 0.3, 'singer-songwriter': 0.7, rock: 0.3, 'folk rock': 0.5, 'rap rock': 0.5, alternative: 0.35, indie: 0.35, 'indie folk': 0.6,
  shoegaze: 0.1, punk: 0.4, 'folk punk': 0.65, emo: 0.5, metal: 0.15, 'rap metal': 0.45, country: 0.55, folk: 0.65, balkan: 0.25, bluegrass: 0.35, classical: 0.05, opera: 0.1, 'musical theatre': 0.5, reggae: 0.4, dub: 0.1, ska: 0.25, dancehall: 0.3, afrobeats: 0.2,
  latin: 0.25, corridos: 0.65, caribbean: 0.2, 'south asian': 0.2, qawwali: 0.45, 'middle eastern': 0.2, 'east asian': 0.15, electronic: 0.1, house: 0.1, techno: 0.05, 'drum and bass': 0.1, ambient: 0.05,
};
/** Every kind of writing by name, because none stands under another. null: a subject, which says nothing about how much the words are worked on. */
const WRITING = {
  lyrical: 0.95, wordplay: 1, punchlines: 0.95, storytelling: 0.95, concept: 0.9, freestyle: null, battle: 0.95, 'spoken word': 1, abstract: 0.85, catchy: 0.15, chant: 0.2, raw: null,
  personal: null, struggle: null, overcoming: null, hustle: null, money: null, confidence: null, street: null, survival: null, conscious: 0.9, society: 0.9, protest: 0.85, history: 0.8, community: null, love: null, desire: 0.25, heartbreak: null, trust: null,
  friendship: null, family: null, home: null, 'growing up': null, loss: null, loneliness: null, 'inner life': null, 'healing words': null, hope: null, gratitude: null, christian: null, 'worship words': null, faith: null, spiritual: null, philosophy: 0.85, party: 0.15,
  dancing: 0.1, celebration: 0.3, summer: 0.25, night: null, travel: null, cars: null, 'freedom words': null, nature: null, space: null, fantasy: 0.7, 'dark tales': 0.85, funny: 0.75, games: null, sports: null, 'music itself': null,
};
/** What the voice does. null: goes with either. */
const VOICE = {
  rapped: 0.75, sung: 0.2, 'half sung': 0.45, spoken: 1, instrumental: 0, duet: null, 'group vocal': null, 'choir vocal': 0.15, 'a cappella': null,
  'laid-back delivery': null, conversational: 0.75, 'aggressive delivery': null, shouted: null, screamed: 0.2, whispered: null, breathy: 0.25, falsetto: 0.15, belted: 0.1, 'gospel runs': 0.1, raspy: null, 'deep voice': null, 'smooth vocal': 0.25, deadpan: null, 'operatic vocal': 0.05,
  'fast flow': 0.8, 'triplet flow': 0.65, 'slow flow': 0.6, 'off-beat flow': 0.65, 'choppy flow': 0.65, 'pocket flow': 0.65, 'switching flows': 0.7,
  'auto-tune': 0.3, vocoder: 0.15, 'stacked harmonies': 0.15, 'ad-libs': null, 'vocal chops': 0.1, 'pitched vocal': 0.2, 'dry vocal': null, 'washed-out vocal': 0.15,
};
const LEANS = { sound: SOUND, writing: WRITING, voice: VOICE };
const mean = (l) => (l.length ? l.reduce((a, b) => a + b, 0) / l.length : null);

/** How far a tag leans to the words, 0 to 1. null: it is a word of ours that goes with either. undefined: nobody has said, or it is somebody's own tag. */
export function leanOf(facet, tag) {
  const k = known(facet, tag), own = LEANS[facet];
  if (!k || !own) return undefined;
  if (k in own) return own[k];
  // The nearest thing it belongs to that has one; two at the same distance count the same.
  const up = upward(facet, k).slice(1).filter(([u]) => typeof own[u] === 'number'), near = Math.min(...up.map(([, n]) => n));
  return up.length ? mean(up.filter(([, n]) => n === near).map(([u]) => own[u])) : undefined;
}
/** Words of ours nobody has given a lean. A test holds this at none, so that a tag added later can't be forgotten. */
export const unleaned = () => Object.keys(LEANS).flatMap((f) => [...LISTS[f].terms.keys()].filter((k) => leanOf(f, k) === undefined).map((k) => `${f}: ${k}`));
/** Numbers for words that aren't in the lists any more. */
export const stray = () => Object.entries(LEANS).flatMap(([f, own]) => Object.keys(own).filter((k) => !termOf(f, k)).map((k) => `${f}: ${k}`));

const count = (text) => text.toLowerCase().match(/[\p{L}\p{N}']+/gu) ?? [];
/**
 * By ear, from the words and when they came: rap packs more of them in and uses more different ones. [segments] are
 * {start, end, text}. 'words', 'sound', or null where it could be either.
 */
export function earOf(segments) {
  const rows = (segments || []).map((s) => ({ long: s.end - s.start, words: count(s.text || '') })), said = rows.flatMap((r) => r.words);
  const runs = rows.filter((r) => r.long > 1 && r.words.length > 2).map((r) => [r.words.length / r.long, r.long]).sort((a, b) => a[0] - b[0]), all = runs.reduce((n, r) => n + r[1], 0);
  if (said.length < 60 || all < 20) return null;
  let at = 0, fast = 0; for (const [v, long] of runs) { at += long; if (at >= all * 0.8) { fast = v; break; } }
  const range = new Set(said).size / Math.sqrt(2 * said.length);
  if (fast >= 3.75 || range >= 7) return 'words';
  return fast <= 3.25 && range < 6.5 ? 'sound' : null;
}

const sideOf = (share) => (share >= 0.6 ? 'words' : share <= 0.4 ? 'sound' : 'both');
/** The families a sound comes from: country rap has two, hip hop and country. */
const families = (k) => { const up = (termOf('sound', k)?.up ?? []).filter((u) => termOf('sound', u)); return up.length ? [...new Set(up.flatMap(families))] : [k]; };
/** All the families of a song's sounds. */
export const familiesOf = (sound) => [...new Set(sound.map((t) => known('sound', t)).filter(Boolean).flatMap(families))];
/**
 * Whether [sound] mixes families that are listened to in different ways, in one tag (country rap) or in several (country,
 * trap). Such a mix can go either way: rap over a country sound, or country with a rapper's lines. So the mix itself
 * says nothing about which, and the other tags do. Where both sides are about the sound (pop rock), it isn't one.
 */
export function mixed(sound) {
  const keys = [...new Set(sound.map((t) => known('sound', t)).filter(Boolean))], apart = (l) => new Set(l.map((k) => sideOf(leanOf('sound', k)))).size > 1;
  return keys.some((k) => families(k).length > 1 && apart(termOf('sound', k).up.filter((u) => termOf('sound', u)))) || (new Set(keys.flatMap(families)).size > 1 && apart(keys));
}

/**
 * {lead: 'words' | 'sound' | 'both', share, from}. [sound], [writing] and [voice] are the artist's tags, [others] the leans of tags from the other lists (aim.js), [guessed] says
 * that the first two are Barvis's own guess, [heard] what was made out. [share] is how much of it is the words, or null.
 */
export function leadOf({ sound = [], writing = [], voice = [], others = [], guessed = false, heard = null }) {
  const leans = (f, l) => l.map((t) => leanOf(f, t)).filter((x) => typeof x === 'number');
  if (voice.some((v) => known('voice', v) === 'instrumental')) return { lead: 'sound', share: 0, from: 'tags' };
  const s = mixed(sound) ? [0.5] : leans('sound', sound), w = leans('writing', writing), v = leans('voice', voice), parts = [mean(s), mean(w), mean(v), mean(others)].filter((x) => x !== null), all = [...s, ...w, ...v, ...others];
  const ear = earOf(heard);
  // Only his ears: enough to say it is rapped, too little to say that the words don't matter.
  if (!parts.length) return { lead: ear === 'words' ? 'words' : 'both', share: null, from: ear ? 'ear' : 'nothing' };
  const share = mean(parts), side = sideOf(share), apart = Math.max(...all) - Math.min(...all) > 0.5;
  // Who says the words are worked on gets them read, whatever the music is.
  const worked = [...w, ...v].some((x) => x >= 0.85), said = voice.length > 0 && !guessed;
  let lead = side;
  if (apart || (side === 'sound' && worked)) lead = 'both';
  // An artist who says it is lyrical is believed, however slowly the words come.
  else if (!said && ear && ear !== side && !(side === 'words' && worked && !guessed)) lead = 'both';
  else if (guessed && ear !== side) lead = 'both';
  // Being rapped doesn't make a song lyrical. Where the music itself isn't about the words, somebody has to say that this one is.
  else if (side === 'words' && s.length && sideOf(mean(s)) !== 'words' && !worked && !w.some((x) => x >= 0.6)) lead = 'both';
  return { lead, share: Math.round(share * 100) / 100, from: guessed ? 'guess' : 'tags', ...(worked && !guessed && { worked }) };
}

/** What to call a tag when a style is asked about: "bounce" or "chopper" by itself could be anything, and "trust" is a subject and not a way to write. */
export function called(facet, tag) {
  const t = termOf(facet, known(facet, tag) ?? '');
  if (!t) return tag;
  if (facet === 'writing') return t.group === 'about' ? `songs about ${t.key}` : t.key;
  const kin = upward('sound', t.key).map(([k]) => k).filter((k) => k !== t.key && !t.key.includes(k));
  return kin.length ? `${t.key} (a kind of ${kin.at(-1)})` : t.key;
}
/** What a sound belongs to, nearest first: to go by where a style itself isn't known. */
export const wider = (tag) => { const k = known('sound', tag); return k ? upward('sound', k).slice(1).map(([u]) => u) : []; };
