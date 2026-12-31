// What to try next. Off unless BARVIS_IDEAS is on (barvis.js), and nothing here asks a model.
//
// Without typed lyrics Barvis used to suggest nothing at all, because he can't be sure which words he heard right. Two
// things he already has tell him where he can be: a line that he heard the same way at another place in the song, and how
// sure the recognizer was. On those lines, and only there, he may say what to try. For a song that is judged by its sound
// the idea comes from what the sound does over time (map.js).

import { soundOf, wordsIn } from './words.js';

const time = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

/** The recognizer's own certainty. On songs whose words are known, 74 of 100 words were right above it and 42 below. */
export const SURE = -0.4;
/** With fewer lines than this to go by, the words get no idea. */
export const LEAST = 3;
/** The same words again within these seconds may be the recognizer going in circles, not the song. */
const APART = 10;

const isWord = (w) => { const s = soundOf(w); return !!s && !s.guessed; };

/** Which rows of asLines() can be trusted, as booleans. */
export function sureRows({ text, at, sure = [] }) {
  const rows = text.split('\n').map(wordsIn), seen = new Map();
  rows.forEach((w, r) => { for (let i = 0; i + 3 < w.length; i++) { const k = w.slice(i, i + 4).join(' '); if (!seen.has(k)) seen.set(k, []); seen.get(k).push(at[r]); } });
  return rows.map((w, r) => {
    if (w.length < 4) return false;
    // The recognizer can be sure of a whole stretch and still make up a word in it.
    if (sure[r] >= SURE && w.every(isWord)) return true;
    const again = new Uint8Array(w.length);
    for (let i = 0; i + 3 < w.length; i++) if (seen.get(w.slice(i, i + 4).join(' ')).some((t) => Math.abs(t - at[r]) >= APART)) again.fill(1, i, i + 4);
    return again.reduce((n, x) => n + x, 0) >= w.length * 0.9;
  });
}

const DOES = /^(?:(?:right )?(?:after|before|in|at|on|for|between|when)\b[^,.]{0,90}, )?(?:try (?:to )?)?(?:repeat|bring|cut|swap|move|hold|end|open|start|close|put|add|drop|leave|let|turn|give|save|double|stretch|shorten|extend|delay|return|carry|break|pause|stop|say|sing|switch|replace|trim|use|flip|lead|pull|push|set)\w*\b/i;
const HOMEWORK = /\b(?:compare|contrast|consider|explore|think about|reflect|notice|analy[sz]e|examine|see (?:if|whether|which|how))\b|^(?:leave|let) (?:it |this |that |the \w+ )?(?:alone|be)\b|\bas (?:it )?is\b/i;
/** A change that can be made in the next take or draft, not a task to think about. */
export const isIdea = (text) => DOES.test(text.replace(/[“"][^“”"]*[”"]/g, 'it')) && !HOMEWORK.test(text);
/** No idea makes more of a line like these. What the song says stays the artist's. */
const LEAVE = /\b(?:suicid\w*|overdos\w*|kill(?:ing)? myself|end(?:ing)? (?:it all|my life)|(?:want|wanna|wish|ready|trying) (?:to |i could |i was )?(?:\w+ )?(?:die|dead)|(?:cut|hang|hurt)(?:ting|ing)? myself)\b/i;
const NOT = /\b(?:not|never|don'?t|ain'?t|didn'?t|won'?t)\b/i;
export const leaveIt = (line) => LEAVE.test(line) && !NOT.test(line);

/** "It sounds like a plea" is a way of saying what words do. It says nothing of a voice. */
export const asSaid = (text) => text.replace(/\bsounds? (?:like|as (?:if|though))\b/gi, 'reads like');
/** An idea may name these. It says what to do with them and what people get from it, not how the song sounds now. */
export const mayName = (text) => (typeof text === 'string' ? asSaid(text).replace(/\b(?:beat|voices?|ad-?libs?|hears?|listen(?:s|ing)?)\b/gi, 'part') : text);

// What to try on the sound, by what it does. The first of these that he said is the one he has an idea for.
const TRY = {
  hook_same: (m, voice) => (voice ? 'To make the hook feel bigger, take something out in the last bar before it, or save your doubles and harmonies for the hook.' : 'To make that part feel bigger, take something out in the last bar before it, or save one layer for it.'),
  hook_down: (m, voice) => `If the hook should be the big moment, bring what leads into it down a little${voice ? ', or add a double on the hook’s main line' : ', or add a layer to the hook'}.`,
  drops: (m, voice) => `Make the last of those drops different from the others. Leave it out, or let ${voice ? 'only your voice' : 'one sound alone'} carry it, so the ending has something of its own.`,
  drop: (m, voice) => `Leave ${voice ? 'one word or ad-lib' : 'one short sound'} on its own right before ${time(m.back)}, so what comes back hits harder.`,
  thin: (m) => `Let one sound from the fuller part run on past ${time(m.at)}, so the song gets smaller without letting go.`,
  lift: (m, voice) => `Hold one thing back until ${time(m.at)}, like ${voice ? 'a harmony or a double' : 'a second melody'}, so there is something new in it when the song opens up.`,
  hook_up: () => 'Save one new layer for the last hook, so it tops the ones before it.',
  steady: (m, voice) => `Take one layer out for a few bars before the last ${voice ? 'hook' : 'section'}, then bring it back. One moment like that gives people something to wait for.`,
};

/** One idea for the sound, from [moves] (map.js soundOf), or null. What was meant to stay the same is left alone. */
export function soundIdea(moves, { voice = true, meant = [] } = {}) {
  const id = Object.keys(TRY).find((k) => moves.some((m) => m.id === k)), m = moves.find((x) => x.id === id);
  if (!m || (id === 'steady' && ['repeats', 'quiet_parts'].some((t) => meant.includes(t)))) return null;
  return { id: 'idea_sound', at: id === 'drop' ? m.back : id === 'drops' ? null : m.at, text: TRY[id](m, voice) };
}
