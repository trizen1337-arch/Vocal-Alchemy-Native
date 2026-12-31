// What the rest of the tags are good for: mood, moment, voice, form, language,
// instruments, how it was made and how it moves. Sound and writing have
// lead.js and style.js.
//
// A tag is what the artist, or a curator, says of a song. It is not something
// Barvis heard. So a tag may do four things here and no more:
//   told    whoever reads the words is told what the song is meant to be
//   wanted  what would be a fault without it isn't one (heavy bass)
//   checked where a measurement says otherwise, both are named
//   side    in a blend, which of its families the music sits in (banjo)
// A tag that has none of these stands in LEFT, and a test holds every list to that.

import { FACETS, LISTS, known } from '../music/taxonomy.js';
import { familiesOf, mixed } from './lead.js';
import { stepsOf } from './map.js';

/** Lists the reader of the words is told about, by what they are called there. */
const TOLD = { mood: 'Mood', moment: 'Made for', voice: 'Voice', structure: 'Form', language: 'Languages' };
/** Tags that say that something is on purpose, by the trait it is (traits.js). */
const WANTED = {
  mood: { hypnotic: ['repeats'] },
  voice: { 'washed-out vocal': ['buried_voice'], whispered: ['buried_voice'], screamed: ['buried_voice'], instrumental: ['few_words', 'late_voice', 'no_hook'] },
  structure: { 'no hook': ['no_hook'], 'through-composed': ['no_hook'], 'long verses': ['late_hook'], 'long intro': ['late_voice', 'late_hook'], 'build and drop': ['quiet_parts'], 'loop based': ['repeats'], 'two parts': ['long'], 'short song': ['short'] },
  instrument: { 808: ['big_low'], 'sub bass': ['big_low'], 'no drums': ['thin_low'] },
  production: {
    distorted: ['distorted'], 'loud and full': ['flat_loud'], 'lo-fi sound': ['dark', 'hiss'], 'vinyl crackle': ['hiss'], 'raw recording': ['hiss', 'narrow'], 'heavy bass': ['big_low'], 'bright sound': ['bright'],
    'stripped down': ['thin_low', 'narrow'], 'live take': ['quiet_parts'], 'slowed and reverb': ['dark', 'buried_voice'],
  },
  rhythm: { 'no beat': ['thin_low'] },
};
const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const low = { trait: 'thin_low', say: (d) => `only about ${d.share}% of the energy I measured is below 120 Hz. I can’t hear single instruments, so check the low end by ear` };
/** Tags a measurement can speak against: the trait that does, or a look at the song, and what is said then. */
const CHECKED = {
  instrument: { 808: low, 'sub bass': low, 'synth bass': low },
  production: {
    'heavy bass': low,
    'bright sound': { trait: 'dark', say: (d) => `the energy above 5 kHz measures ${Math.round(d.db)} dB below the midrange. Check the top end by ear` },
    polished: { trait: 'distorted', say: (d) => `flat peaks show up in ${d.seconds} of ${d.of} seconds. Check the export for clipping` },
    spacious: { trait: 'narrow', say: () => 'I measured hardly anything to the sides. Check that the export is in stereo' },
  },
  structure: {
    'fade out': { trait: 'cut_end', say: (d) => `the level is still high where the file stops, at ${clock(d.at)}. Check that the export isn’t cut short` },
    'long intro': { look: ({ heard }) => (heard?.words >= 8 && heard.first < 8 ? heard.first : null), say: (at) => `the first words I made out come at ${clock(at)}` },
    'build and drop': { look: ({ facts }) => (facts?.map && !stepsOf(facts.map).some(([, k, by]) => k < 2 && by > 0) ? true : null), say: () => 'I found no spot where the level or the low end clearly jumps up' },
  },
  voice: { instrumental: { look: ({ heard }) => (heard?.words >= 30 ? heard.words : null), say: () => 'I made out words in it' } },
};
/** What the music of a family is usually played on, for telling the sides of a blend apart. */
const SIDE = {
  country: ['banjo', 'slide guitar', 'mandolin', 'violin', 'harmonica', 'acoustic guitar'],
  folk: ['acoustic guitar', 'banjo', 'mandolin', 'accordion'],
  'hip hop': ['808', 'trap hats', 'drum machine', 'breakbeat drums', 'sampled record', 'turntables', 'beatboxing', 'sample based production', 'half time'],
  rock: ['distorted guitar', 'electric guitar', 'live drums', 'band'], punk: ['distorted guitar', 'live drums', 'band'], metal: ['distorted guitar', 'double time'],
  jazz: ['upright bass', 'saxophone', 'trumpet', 'swung', 'solo section'], blues: ['slide guitar', 'harmonica'], gospel: ['organ', 'choir sound', 'claps'], soul: ['brass', 'organ', 'electric piano'], funk: ['bass guitar', 'brass', 'syncopated'], 'r&b': ['electric piano', 'slow groove'],
  electronic: ['synth lead', 'plucks', 'synth bass', 'four on the floor', 'in the box', 'build and drop'], reggae: ['one drop'], latin: ['dembow rhythm', 'clave'], afrobeats: ['log drum', 'percussion', 'polyrhythm'], classical: ['strings', 'cello', 'woodwinds', 'harpsichord'],
};
/** What says something about whether people come for the words or the sound, by itself. Few do, and a mood never does. 0 is all sound (lead.js). */
const LEANS = { moment: { 'dance floor': 0.15 }, structure: { 'build and drop': 0.15 } };
/**
 * Tags nothing is done with, on purpose. Barvis can't pick one instrument or one way of playing out of a finished song,
 * they don't tell the sides of a blend apart, and telling the reader of the words would only invite "I heard a flute".
 */
export const LEFT = {
  instrument: ['tabla', 'steel drum', 'piano', 'bells', 'mallets', 'sitar', 'harp', 'flute', 'bagpipes', 'synth pad', 'field recording'],
  production: ['beat switch', 'remix', 'cover', 'sped up'],
  rhythm: ['driving beat', 'straight', 'triplet feel', 'bouncy', 'laid-back groove', 'odd meter'],
};

/** What a tag does here: any of 'told', 'wanted', 'checked', 'side', 'lean'. [] is none. */
export function usesOf(facet, term) {
  return [facet in TOLD && 'told', WANTED[facet]?.[term] && 'wanted', CHECKED[facet]?.[term] && 'checked', !['mood', 'moment', 'language', 'voice'].includes(facet) && Object.values(SIDE).some((l) => l.includes(term)) && 'side', LEANS[facet]?.[term] !== undefined && 'lean'].filter(Boolean);
}
/** Names in here that aren't in the lists any more. */
export function strayAims() {
  const all = (f) => new Set(LISTS[f].terms.keys()), out = [];
  for (const m of [WANTED, CHECKED, LEANS]) for (const [f, l] of Object.entries(m)) for (const k of Object.keys(l)) if (!all(f).has(k)) out.push(`${f}: ${k}`);
  for (const [f, l] of Object.entries(LEFT)) for (const k of l) if (!all(f).has(k)) out.push(`${f}: ${k}`);
  const played = new Set(['instrument', 'production', 'rhythm', 'structure'].flatMap((f) => [...all(f)]));
  for (const [f, l] of Object.entries(SIDE)) { if (!all('sound').has(f)) out.push(`sound: ${f}`); for (const k of l) if (!played.has(k)) out.push(`side: ${k}`); }
  return out;
}

/** The tags of a song by list, out of everything said about it (profile.js): only what its artist or a curator says, and no curator takes back. */
export function claimed(said) {
  const out = {};
  for (const x of said) {
    if (!FACETS[x.facet] || ['sound', 'writing'].includes(x.facet) || known(x.facet, x.term) !== x.term) continue;
    if (!x.sources.some((s) => ['artist', 'curator'].includes(s.source) && s.sure > 0) || x.sources.some((s) => s.source === 'curator' && s.sure < 0)) continue;
    const l = (out[x.facet] ??= []); if (l.length < FACETS[x.facet].most) l.push(x.term);
  }
  return out;
}

const each = (tags, map) => Object.entries(tags || {}).flatMap(([f, l]) => l.filter((t) => map[f]?.[t] !== undefined).map((t) => [t, map[f][t]]));
/** The traits these tags say are on purpose. */
export const wantedBy = (tags) => [...new Set(each(tags, WANTED).flatMap(([, l]) => l))];
export const leansOf = (tags) => each(tags, LEANS).map(([, x]) => x);

/** In a blend, the family its instruments and its making point to: country, for country rap with a banjo. null where they don't, or point both ways. */
export function sideOf(sound, tags) {
  if (!tags || !mixed(sound)) return null;
  const has = ['instrument', 'production', 'rhythm', 'structure'].flatMap((f) => tags[f] || []);
  const n = familiesOf(sound).map((f) => [f, has.filter((t) => SIDE[f]?.includes(t)).length]).sort((a, b) => b[1] - a[1]);
  return n[0]?.[1] && n[0][1] > (n[1]?.[1] ?? 0) ? n[0][0] : null;
}

/** Said to whoever reads the words, or '' with nothing to say. They haven't heard the song, and a tag doesn't change that. */
export function aimLine(tags) {
  const l = Object.entries(TOLD).filter(([f]) => tags?.[f]?.length).map(([f, name]) => `${name}: ${tags[f].join(', ')}.`);
  return l.length ? `\nTagged as: ${l.join(' ')} These tags say what the song is meant to be. Use them only to understand what the words are for. You have not heard any of it, so never say that a tag can be heard, and never quote one as if it were in the lyrics.` : '';
}

/** Where a tag and what was measured don't go together: [{tag, trait, text}], two at most. [has] is what was found (found.js). */
export function doubts(tags, has, { facts, heard }) {
  const out = [];
  for (const [tag, c] of each(tags, CHECKED)) {
    const d = c.trait ? has[c.trait] : c.look({ facts, heard });
    if (d === undefined || d === null || out.some((x) => x.say === c.say)) continue;
    out.push({ tag, trait: c.trait ?? null, say: c.say, text: `It’s tagged “${tag}”, but ${c.say(d)}.` });
  }
  return out.slice(0, 2).map(({ say, ...x }) => x);
}
