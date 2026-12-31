// What kind of song it is, in two lists: how it sounds and what kind of
// writing it is. Anybody can type one of their own; one that three artists
// have used is offered to everybody.

import { fail, cached, forget } from './util.js';
import { GENRES, RULES } from './rules.js';
import { styleKey } from './listener/style.js';
import { hateful } from './critique.js';
import { LISTS, canon, known, upward } from './music/taxonomy.js';

export const SOUNDS = ['hip hop', 'boom bap', 'trap', 'drill', 'melodic', 'lo-fi', 'underground', 'club', 'west coast', 'southern', 'phonk', 'rage', 'jersey club', 'r&b', 'gospel', 'soul', 'funk', 'pop', 'rock',
  'alternative', 'indie', 'punk', 'metal', 'emo', 'shoegaze', 'country', 'folk', 'bluegrass', 'blues', 'jazz', 'classical', 'opera', 'reggae', 'dancehall', 'afrobeats', 'latin', 'electronic', 'house', 'techno', 'drum and bass', 'ambient'];
export const WRITING = ['lyrical', 'conscious', 'storytelling', 'battle', 'christian', 'spiritual', 'love', 'party', 'street', 'protest', 'funny', 'personal', 'freestyle', 'spoken word'];

/** The one genre a song had before: some of those are sounds, some are kinds of writing. */
const SOUND_OF = { 'boom-bap': 'boom bap', trap: 'trap', drill: 'drill', melodic: 'melodic', 'lo-fi': 'lo-fi', gospel: 'gospel', 'r-and-b': 'r&b', rock: 'rock', electronic: 'electronic' };
const GENRE_OF = Object.fromEntries(Object.entries(SOUND_OF).map(([g, s]) => [s, g]));

const list = (text) => { try { const l = JSON.parse(text || '[]'); return Array.isArray(l) ? l : []; } catch { return []; } };

/** The tags of a song as it is in the database, an old one's by its genre. */
export function kindsOf(row) {
  const sound = list(row.sound_tags), writing = list(row.writing_tags);
  if (sound.length || writing.length || !row.genre) return { sound, writing };
  return { sound: SOUND_OF[row.genre] ? [SOUND_OF[row.genre]] : [], writing: WRITING.includes(row.genre) ? [row.genre] : [] };
}

/** The genre a song goes under in lists that know only the old ones. */
export const genreOf = ({ sound, writing }) => sound.flatMap((s) => upward('sound', s)).map(([s]) => GENRE_OF[s]).find(Boolean) ?? writing.find((w) => GENRES.includes(w)) ?? (sound.length ? 'other' : '');

/** Tags as somebody picked or typed them, for one of the two lists. What is only another way to say one of ours becomes ours: "rnb" and "R&B" are one tag. */
export function cleanTags(value, facet = 'sound') {
  if (!Array.isArray(value)) fail(400, 'bad_tags');
  const out = [];
  for (const v of value) {
    const t = canon(facet, styleKey(v).slice(0, 30).trim());
    if (!t) continue;
    if (t.length < 2 || hateful(t)) fail(400, 'bad_tag', `“${t}” can’t be a tag`);
    if (!out.includes(t)) out.push(t);
  }
  if (out.length > RULES.barvis.tagsEach) fail(400, 'too_many_tags', `Up to ${RULES.barvis.tagsEach} of each`);
  return out;
}

const ours = (facet, tag) => known(facet, tag) !== null;
/** Everything that is offered: ours, then what enough artists have used. */
export async function allOffered(env) {
  const { sound, writing } = await offered(env), more = (l, from, facet) => [...LISTS[facet].terms.keys(), ...l.filter((t) => !from.includes(t) && !ours(facet, t))];
  return { sound: more(sound, SOUNDS, 'sound'), writing: more(writing, WRITING, 'writing') };
}
/** The short lists, for apps from before the long ones: ours first, then what enough artists have used. */
export const offered = (env) => cached(env, 'kinds', RULES.chartCacheMs, async () => {
  const used = async (column) => (await env.DB.prepare(
    `SELECT j.value tag, COUNT(DISTINCT t.user_id) n FROM tracks t, json_each(NULLIF(t.${column}, '')) j WHERE t.status = 'live' GROUP BY j.value HAVING n >= ? ORDER BY n DESC, tag LIMIT 40`,
  ).bind(RULES.barvis.offerFrom).all()).results.map((r) => r.tag);
  const [sound, writing] = [await used('sound_tags'), await used('writing_tags')];
  return { sound: [...SOUNDS, ...sound.filter((s) => !SOUNDS.includes(s))], writing: [...WRITING, ...writing.filter((w) => !WRITING.includes(w))] };
});

/**
 * Statements that take tags somebody typed themselves out of everything kept about styles, once no song has them any
 * more. For when songs with these [rows]' tags are deleted: they run after that.
 */
export function forgetTags(env, rows) {
  const own = [...new Set(rows.flatMap((r) => { const k = kindsOf(r); return [...k.sound, ...k.writing]; }))].filter((t) => !ours('sound', t) && !ours('writing', t)).slice(0, 40);
  const used = ['sound_tags', 'writing_tags'].map((c) => `EXISTS (SELECT 1 FROM tracks t, json_each(NULLIF(t.${c}, '')) j WHERE j.value = ?1)`).join(' OR ');
  const about = (col) => `(${col} IN ('s:' || ?1, 'w:' || ?1) OR ${col} LIKE 'w:%' AND (substr(${col}, 1, length(?1) + 3) = 'w:' || ?1 || '@' OR substr(${col}, -length(?1) - 1) = '@' || ?1))`;
  return own.flatMap((t) => ['styles', 'style_says'].map((table) => env.DB.prepare(`DELETE FROM ${table} WHERE ${about('key')} AND NOT (${used})`).bind(t))).concat(own.length ? [forget(env, 'kinds')] : []);
}
