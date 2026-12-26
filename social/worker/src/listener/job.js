// The whole of it for one song, in the order it happens. Not wired to anything
// yet: docs/barvis-feedback.md says where it goes.
//
// [env.AI] is Cloudflare's Workers AI. [styles] keeps what is known of a style:
// {get(key), put(key, value)}. Nothing in here can stop a song from going up.

import { askStyle, readStyle, styleKey, yardstick, jsonIn, STYLE_MODEL, STYLE_OPTIONS } from './style.js';
import { askWords, askMeant, WORDS_MODEL, WORDS_OPTIONS, MEANT_OPTIONS } from './words-ask.js';
import { TRAITS } from './traits.js';
import { readLyrics } from './words.js';
import { compare, clean } from './heard.js';
import { check } from './check.js';
import { listen } from './listen.js';

const text = (r) => r?.choices?.[0]?.message?.content ?? r?.response ?? '';

/** Asks for JSON, and once more if what comes back isn't. */
async function ask(env, model, messages, options) {
  for (let i = 0; i < 2; i++) {
    try {
      const t = text(await env.AI.run(model, { messages, response_format: { type: 'json_object' }, ...options })), j = typeof t === 'object' ? t : jsonIn(t);
      if (j) return j;
    } catch (e) { if (i) return null; }
  }
  return null;
}

async function styleOf(env, styles, name, kind) {
  const key = `${kind === 'Style' ? 's' : 'w'}:${styleKey(name)}`;
  const kept = await styles.get(key);
  if (kept) return kept;
  const s = readStyle(name, await ask(env, STYLE_MODEL, askStyle(styleKey(name), kind), STYLE_OPTIONS));
  // One it doesn't know is asked about again another time.
  if (s && s.known !== 'no') await styles.put(key, s);
  return s;
}

/**
 * [song]: {facts, lyrics, goal, sound: [tags], writing: [tags], heard: [segments]}. [facts] come from the device that
 * posted it, [heard] from speech recognition; either may be missing.
 */
export async function hearSong(env, styles, song) {
  const goal = String(song.goal || '').slice(0, 200).trim();
  const [sound, writing, meant] = await Promise.all([
    Promise.all((song.sound || []).slice(0, 2).map((n) => styleOf(env, styles, n, 'Style'))),
    Promise.all((song.writing || []).slice(0, 2).map((n) => styleOf(env, styles, n, 'Kind of writing'))),
    goal ? ask(env, STYLE_MODEL, askMeant(goal), MEANT_OPTIONS) : null,
  ]);
  const style = yardstick({ sound: sound.filter(Boolean), writing: writing.filter(Boolean), meant: (Array.isArray(meant?.meant) ? meant.meant : []).filter((t) => TRAITS[t]).slice(0, 4) });
  const typed = readLyrics(song.lyrics || ''), own = typed.count >= 12;
  const lyrics = own ? typed : readLyrics(clean(song.heard).map((s) => s.text).join('\n'));
  const heard = song.heard ? compare(own ? typed : null, song.heard, song.facts?.seconds) : null;
  let words = null;
  if (lyrics.count >= 12 && lyrics.english) {
    const raw = await ask(env, WORDS_MODEL, askWords({ style, goal, lyrics }), WORDS_OPTIONS);
    words = raw ? check(raw, { lyrics, style }) : { good: [], weak: [], details: [], failed: true, dropped: [] };
  }
  return listen({ facts: song.facts || null, lyrics, heard, words, style, typed: own });
}
