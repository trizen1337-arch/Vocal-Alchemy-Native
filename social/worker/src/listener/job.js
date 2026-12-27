// The whole of it for one song, in the order it happens. Not wired to anything
// yet: docs/barvis-feedback.md says where it goes.
//
// [env.AI] is Cloudflare's Workers AI. [styles] keeps what is known of a style:
// {get(key), put(key, value)}. Nothing in here can stop a song from going up.

import { run } from '../ai.js';
import { askStyle, readStyle, styleKey, yardstick, jsonIn, STYLE_MODEL, STYLE_OPTIONS } from './style.js';
import { askWords, askDeep, askMeant, WORDS_MODEL, WORDS_OPTIONS, MEANT_OPTIONS, DEEP_OPTIONS } from './words-ask.js';
import { TRAITS } from './traits.js';
import { readLyrics } from './words.js';
import { compare, asLines } from './heard.js';
import { check, checkDeep } from './check.js';
import { listen, listenDeep } from './listen.js';
import { askAgain, readAgain, settle, settleDeep, AGAIN_OPTIONS } from './again.js';

const text = (r) => r?.choices?.[0]?.message?.content ?? r?.response ?? '';

/** Asks for JSON, and once more if what comes back isn't. */
export async function ask(env, model, messages, options, meter) {
  for (let i = 0; i < 2; i++) {
    try {
      const t = text(await run(env, model, { messages, response_format: { type: 'json_object' }, ...options }, meter)), j = typeof t === 'object' ? t : jsonIn(t);
      if (j) return j;
    } catch (e) { if (i) return null; }
  }
  return null;
}

/** Under which name a style is kept. */
export const keyOf = (name, kind, within = null) => `${kind === 'Style' ? 's' : 'w'}:${styleKey(name)}${within ? `@${styleKey(within)}` : ''}`;

/** What to call a tag when asking about it: people here say "melodic" and mean rap, a model may think of a choir. */
const CALLED = {
  melodic: 'melodic rap', 'lo-fi': 'lo-fi hip hop', underground: 'underground hip hop', club: 'club rap', 'west coast': 'west coast hip hop', southern: 'southern hip hop', rage: 'rage rap', gospel: 'contemporary gospel',
  latin: 'latin urban', alternative: 'alternative rock', indie: 'indie rock', emo: 'midwest emo', country: 'country', folk: 'singer-songwriter folk',
};

async function styleOf(env, styles, name, kind, within = null) {
  const key = keyOf(name, kind, within);
  const kept = await styles.get(key);
  if (kept) return kept;
  const s = readStyle(name, await ask(env, STYLE_MODEL, askStyle((kind === 'Style' && CALLED[styleKey(name)]) || styleKey(name), kind, within ? CALLED[styleKey(within)] || styleKey(within) : kind === 'Style' ? null : 'hip hop'), STYLE_OPTIONS));
  // One it doesn't know is asked about again another time.
  if (s && s.known !== 'no') await styles.put(key, s);
  return s;
}

/** Looks once more at every line that would be criticised. An empty Map when there is none, or no answer. */
async function secondLook(env, points, { lyrics, style, goal, about }) {
  const seen = points.filter(Boolean);
  if (!seen.length) return new Map();
  return readAgain(await ask(env, WORDS_MODEL, askAgain({ style, about, goal, lyrics, lines: seen.map((p) => p.line) }), AGAIN_OPTIONS), seen, { lyrics, style });
}

/** What a song is held against: its styles, and what its artist meant. */
async function yardstickOf(env, styles, song, goal) {
  const [sound, writing, meant] = await Promise.all([
    Promise.all((song.sound || []).slice(0, 2).map((n) => styleOf(env, styles, n, 'Style'))),
    Promise.all((song.writing || []).slice(0, 2).map((n) => styleOf(env, styles, n, 'Kind of writing', song.sound?.[0] || null))),
    goal ? ask(env, STYLE_MODEL, askMeant(goal), MEANT_OPTIONS) : null,
  ]);
  return { asked: [...sound, ...writing].filter(Boolean).length, ...yardstick({ sound: sound.filter(Boolean), writing: writing.filter(Boolean), meant: [...(song.meant || []), ...(Array.isArray(meant?.meant) ? meant.meant : []).slice(0, 4)].filter((t) => TRAITS[t]) }) };
}

/**
 * The full read of one song. It needs typed lyrics: on words that were only heard, every part would be half guesswork.
 * Gives null if the model couldn't be reached, so that nobody pays for nothing.
 */
export async function readSong(env, styles, song) {
  const goal = String(song.goal || '').slice(0, 200).trim(), lyrics = readLyrics(song.lyrics || '');
  if (lyrics.count < 12 || !lyrics.english) return null;
  const style = await yardstickOf(env, styles, song, goal), heard = song.heard ? compare(lyrics, song.heard, song.facts?.seconds) : null;
  const raw = await ask(env, WORDS_MODEL, askDeep({ style, goal, lyrics }), DEEP_OPTIONS), found = raw ? checkDeep(raw, { lyrics, style }) : null;
  const words = found && settleDeep(found, await secondLook(env, found.parts.map((p) => p.work), { lyrics, style, goal, about: found.about }));
  if (!words || words.parts.filter((p) => p.does || p.best).length < Math.ceil(words.parts.length / 2)) return null;
  return listenDeep({ facts: song.facts || null, lyrics, heard, words, style });
}

/**
 * [song]: {facts, lyrics, goal, sound: [tags], writing: [tags], heard: [segments]}. [facts] come from the device that
 * posted it, [heard] from speech recognition; either may be missing.
 */
export async function hearSong(env, styles, song) {
  const goal = String(song.goal || '').slice(0, 200).trim();
  const style = await yardstickOf(env, styles, song, goal);
  const typed = readLyrics(song.lyrics || ''), own = typed.count >= 12;
  const made = own ? null : asLines(song.heard), lyrics = own ? typed : readLyrics(made.text);
  const heard = song.heard ? compare(own ? typed : null, song.heard, song.facts?.seconds) : null;
  // Nobody has seen these lines, so a number means nothing to them; the time does. readLyrics leaves out what has no words, so they are matched up by their text.
  if (heard && !own) { let i = 0; const rows = made.text.split('\n'); heard.at = {}; for (const l of lyrics.lines) { while (i < rows.length && rows[i].trim() !== l.text) i++; if (i < rows.length) heard.at[l.n] = made.at[i++]; } }
  let words = null;
  if (lyrics.count >= 12 && lyrics.english) {
    const raw = await ask(env, WORDS_MODEL, askWords({ style, goal, lyrics, typed: own }), WORDS_OPTIONS);
    if (raw && !own) raw.weak = [];
    words = raw ? check(raw, { lyrics, style }) : { good: [], weak: [], details: [], failed: true, dropped: [] };
    if (words.weak.length) words = settle(words, await secondLook(env, words.weak, { lyrics, style, goal, about: words.about }));
  }
  const r = listen({ facts: song.facts || null, lyrics, heard, words, style, typed: own, guessed: song.guessed || null });
  // What a model that was away has left out, for whoever wants to try again.
  r.missed = [words?.failed && 'words', [...(song.sound || []), ...(song.writing || [])].length > style.asked && 'style'].filter(Boolean);
  return r;
}
