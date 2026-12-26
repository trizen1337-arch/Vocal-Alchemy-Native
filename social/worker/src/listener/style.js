// The yardstick for one song. There is no list of styles in here: a language
// model is asked, once for each style, how its own listeners take each of the
// things in traits.js, and the answer is kept. So two songs of a style meet the
// same yardstick, a person can read and correct it, and a style nobody has
// thought of needs no new code.
//
// A song can be tagged twice: how it sounds (jazz, trap, shoegaze) and what
// kind of writing it is (lyrical, conscious, storytelling, Christian). The
// second only has a say about the words.

import { TRAITS, CARES } from './traits.js';

export const STYLE_MODEL = '@cf/deepseek-ai/deepseek-v4.1-flash-1214';
export const STYLE_OPTIONS = { max_tokens: 700, temperature: 0.2, chat_template_kwargs: { enable_thinking: false, thinking: false } };

const SYSTEM = 'You know music of every kind. You are told a style and asked how the people who love that style take certain things in a finished song of it. Answer for that style only: not for music in general, and not for what sounds professional or sells. Answer with one JSON object and nothing else.';

/** [kind] is 'Style' or 'Kind of writing'. A kind of writing is asked about [within] the sound it goes with: "lyrical" by itself is a folk singer, in hip hop it is wordplay. */
export const askStyle = (name, kind = 'Style', within = null) => [
  { role: 'system', content: SYSTEM },
  { role: 'user', content: `${kind}: "${name}"${within ? `, in ${within}` : ''}\n\nFor each of these say one word:\nwanted = part of what makes the style\nfine = nobody who loves the style minds\nwrong = most who love the style hear a mistake\ndepends = it goes both ways, or you are not sure\n\n${Object.entries(TRAITS).map(([k, v]) => `${k}: ${v}`).join('\n')}\n\nAlso:\nknown: "yes" if this is an established style and you could name several artists of it, "partly" if you know its parts but not the whole, "no" if it isn't one you know. Don't guess.\nclosest: up to two established styles it comes nearest to\ncares: the three things its listeners come for, out of ${Object.keys(CARES).join(', ')}\n\n{"known":"...","closest":[],"cares":[],"takes":{"repeats":"...", ...}}` },
];

export const styleKey = (s) => String(s).normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}&+\- ]+/gu, ' ').replace(/\s+/g, ' ').trim().slice(0, 40);

export const jsonIn = (text) => { const s = String(text ?? ''); const a = s.indexOf('{'), b = s.lastIndexOf('}'); try { return a >= 0 && b > a ? JSON.parse(s.slice(a, b + 1)) : null; } catch { return null; } };

/** What came back, with everything that isn't one of the answers taken as "depends". */
export function readStyle(name, text) {
  const j = typeof text === 'object' ? text : jsonIn(text);
  if (!j?.takes) return null;
  const takes = {};
  for (const t of Object.keys(TRAITS)) takes[t] = ['wanted', 'fine', 'wrong'].includes(j.takes[t]) ? j.takes[t] : 'depends';
  return { name, known: ['yes', 'partly'].includes(j.known) ? j.known : 'no', closest: (Array.isArray(j.closest) ? j.closest : []).slice(0, 2).map((x) => styleKey(x)), cares: (Array.isArray(j.cares) ? j.cares : []).filter((c) => CARES[c]).slice(0, 3), takes };
}

const WORDS = new Set(['repeats', 'plain_words', 'dense_rhymes', 'few_rhymes', 'vague', 'uneven_lines', 'few_words', 'no_hook', 'late_hook']);

/** Several styles in one song: only what all of them call wrong is wrong, and what one of them wants is never a fault. */
function together(styles, t) {
  const say = styles.map((s) => (s.known === 'no' && s.takes[t] === 'wrong' ? 'depends' : s.takes[t]));
  if (!say.length) return 'depends';
  if (say.every((x) => x === 'wrong')) return 'wrong';
  if (say.includes('wrong')) return 'depends';
  return say.includes('wanted') ? 'wanted' : say.includes('fine') ? 'fine' : 'depends';
}

/**
 * One yardstick out of the styles of the sound, those of the writing, and what
 * the artist [meant]: that comes before any style.
 */
export function yardstick({ sound = [], writing = [], meant = [] }) {
  const takes = {}, on = meant.filter((t) => TRAITS[t]);
  for (const t of Object.keys(TRAITS)) {
    let s = together(sound, t);
    if (WORDS.has(t) && writing.length) {
      const w = together(writing, t);
      if (!sound.length || w === 'wanted') s = w;
      else if (w === 'wrong') s = s === 'wanted' ? 'depends' : 'wrong';
      else if (w === 'fine' && s === 'wrong') s = 'fine';
      else if (w === 'depends' && s === 'wrong') s = 'depends';
    }
    takes[t] = on.includes(t) ? 'wanted' : s;
  }
  const names = [...sound, ...writing];
  return { name: names.map((s) => s.name).join(', ') || null, unknown: names.filter((s) => s.known === 'no'), cares: [...new Set([...writing.flatMap((s) => s.cares), ...sound.flatMap((s) => s.cares)])].slice(0, 4), takes, meant: on };
}
