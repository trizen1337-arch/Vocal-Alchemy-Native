// The whole of it for one song, in the order it happens. Not wired to anything
// yet: docs/barvis-feedback.md says where it goes.
//
// [env.AI] is Cloudflare's Workers AI. [styles] keeps what is known of a style:
// {get(key), put(key, value)}. Nothing in here can stop a song from going up.

import { RULES } from '../rules.js';
import { run, ReviewDeferred, reviewStage } from '../ai.js';
import { askStyle, readStyle, styleKey, yardstick, jsonIn, STYLE_MODEL, STYLE_OPTIONS } from './style.js';
import { askWords, askDeep, askMeant, WORDS_MODEL, WORDS_OPTIONS, MEANT_OPTIONS, DEEP_OPTIONS } from './words-ask.js';
import { TRAITS } from './traits.js';
import { readLyrics } from './words.js';
import { compare, asLines } from './heard.js';
import { leadsOf } from './sections.js';
import { check, checkDeep } from './check.js';
import { checkCraft, checkIdeas, craftReply, phrasingDetail, rhymeDetail } from './craft.js';
import { listen, listenDeep } from './listen.js';
import { aimLine, leansOf, sideOf, wantedBy } from './aim.js';
import { called, leadOf, wider } from './lead.js';
import { LEAST, gradeRows } from './ideas.js';
import { askAgain, readAgain, settle, settleDeep, AGAIN_OPTIONS } from './again.js';

const text = (r) => r?.choices?.[0]?.message?.content ?? r?.response ?? '';

/** Asks for JSON, and once more if what comes back isn't. */
export function ask(env, model, messages, options, meter, usable = (value) => !!value) {
  const input = { messages, response_format: { type: 'json_object' }, ...options };
  return reviewStage(env, [model, input], async () => {
    for (let i = 0; i < 2; i++) {
      try {
        const t = text(await run(env, model, input, meter)), j = typeof t === 'object' ? t : jsonIn(t);
        if (j) return j;
      } catch (e) {
        if (e instanceof ReviewDeferred) throw e;
        if (i) return null;
      }
    }
    return null;
  }, usable);
}

/** Await every started stage before releasing a processing claim. */
export async function allStages(stages) {
  const settled = await Promise.allSettled(stages);
  const error = settled.find((r) => r.status === 'rejected' && r.reason instanceof ReviewDeferred)
    ?? settled.find((r) => r.status === 'rejected');
  if (error) throw error.reason;
  return settled.map((r) => r.value);
}

/** Under which name a style is kept. */
export const keyOf = (name, kind, within = null) => `${kind === 'Style' ? 's' : 'w'}:${styleKey(name)}${within ? `@${styleKey(within)}` : ''}`;

/** What to call a tag when asking about it: people here say "melodic" and mean rap, a model may think of a choir. */
const CALLED = {
  melodic: 'melodic rap', 'lo-fi': 'lo-fi hip hop', underground: 'underground hip hop', club: 'club rap', 'west coast': 'west coast hip hop', southern: 'southern hip hop', rage: 'rage rap', gospel: 'contemporary gospel',
  latin: 'latin urban', alternative: 'alternative rock', indie: 'indie rock', emo: 'midwest emo', country: 'country', folk: 'singer-songwriter folk',
};

async function styleOf(env, styles, name, kind, within = null, tree = false) {
  const key = keyOf(name, kind, within);
  const kept = await styles.get(key);
  if (kept) return kept;
  const s = readStyle(name, await ask(env, STYLE_MODEL, askStyle((kind === 'Style' && CALLED[styleKey(name)]) || (tree ? called(kind === 'Style' ? 'sound' : 'writing', styleKey(name)) : styleKey(name)), kind, within ? CALLED[styleKey(within)] || styleKey(within) : kind === 'Style' ? null : 'hip hop'), STYLE_OPTIONS, undefined, (j) => j?.takes && !['yes', 'partly'].includes(j.known)));
  // What it doesn't know is taken for what it belongs to: flint rap is Detroit rap.
  if (tree && kind === 'Style' && s?.known === 'no') for (const up of wider(name)) { const w = await styleOf(env, styles, up, kind); if (w && w.known !== 'no') return { ...w, name }; }
  // One it doesn't know is asked about again another time.
  if (s && s.known !== 'no') await styles.put(key, s);
  return s;
}

/** Looks once more at every line that would be criticised. An empty Map when there is none, or no answer. */
async function secondLook(env, points, { lyrics, style, goal, about }) {
  const seen = points.filter(Boolean);
  if (!seen.length) return new Map();
  return readAgain(await ask(env, WORDS_MODEL, askAgain({ style, about, goal, lyrics, lines: seen.map((p) => p.line) }), AGAIN_OPTIONS, undefined, (j) => Array.isArray(j?.lines)), seen, { lyrics, style });
}

/** What it is judged by first. The artist's own tags count before anything Barvis guessed. */
function leadFor({ sound = [], writing = [], tags = {}, guess = null, heard }) {
  const voice = tags.voice || [], others = leansOf(tags);
  const own = { sound: guess?.sound ? [] : sound, writing: guess?.writing ? [] : writing }, said = own.sound.length || own.writing.length || voice.length || others.length;
  return leadOf(said ? { ...own, voice, others, heard } : { sound, writing, heard, guessed: true });
}

/** What a song is held against: its styles, and what its artist meant. */
async function yardstickOf(env, styles, song, goal) {
  // A blend needs every tag it has; before, only the first two of each counted.
  const most = song.leads ? RULES.barvis.tagsEach : 2, side = song.leads ? sideOf(song.sound || [], song.tags) : null;
  const [sound, writing, meant, near] = await allStages([
    allStages((song.sound || []).slice(0, most).map((n) => styleOf(env, styles, n, 'Style', null, !!song.leads))),
    allStages((song.writing || []).slice(0, most).map((n) => styleOf(env, styles, n, 'Kind of writing', song.sound?.[0] || null, !!song.leads))),
    goal ? ask(env, STYLE_MODEL, askMeant(goal), MEANT_OPTIONS, undefined, (j) => Array.isArray(j?.meant)) : null,
    // Country rap with a banjo is held against country as well.
    side && !(song.sound || []).includes(side) ? styleOf(env, styles, side, 'Style', null, true) : null,
  ]);
  const y = yardstick({ sound: [...sound, near].filter(Boolean), writing: writing.filter(Boolean), meant: [...(song.meant || []), ...(Array.isArray(meant?.meant) ? meant.meant : []).slice(0, 4)].filter((t) => TRAITS[t]) });
  // What a tag says is on purpose is no fault, whatever the style.
  if (song.leads) for (const t of wantedBy(song.tags)) y.takes[t] = 'wanted';
  return { most, asked: [...sound, ...writing].filter(Boolean).length, aim: song.leads ? aimLine(song.tags) : '', ...y };
}

/**
 * The full read of one song. It needs typed lyrics: on words that were only heard, every part would be half guesswork.
 * Gives null if the model couldn't be reached, so that nobody pays for nothing.
 */
export async function readSong(env, styles, song) {
  const goal = String(song.goal || '').slice(0, 200).trim(), lyrics = readLyrics(song.lyrics || '');
  if (lyrics.count < 12 || !lyrics.english) return null;
  const style = await yardstickOf(env, styles, song, goal), heard = song.heard ? compare(lyrics, song.heard, song.facts?.seconds) : null;
  const useful = (found) => found && found.parts.filter((p) => p.does || p.best).length >= Math.ceil(found.parts.length / 2);
  const prepare = (j) => checkCraft(j, { lyrics, full: true, goal });
  const usefulCraft = (r) => r.path || r.parts.some((p) => {
    if (p.best) return true;
    const lines = lyrics.lines.slice(p.from - 1, p.to);
    return rhymeDetail(lines) || phrasingDetail(lines);
  });
  const raw = await ask(env, WORDS_MODEL, askDeep({ style, goal, lyrics }), DEEP_OPTIONS, undefined,
    (j) => craftReply(j) ? usefulCraft(prepare(j)) : j && useful(checkDeep(j, { lyrics, style })));
  if (craftReply(raw)) {
    const words = prepare(raw);
    return usefulCraft(words) ? listenDeep({ facts: song.facts || null, lyrics, heard, words, style }) : null;
  }
  const found = raw ? checkDeep(raw, { lyrics, style }) : null;
  const words = found && settleDeep(found, await secondLook(env, found.parts.map((p) => p.work), { lyrics, style, goal, about: found.about }));
  if (!useful(words)) return null;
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
  const graded = new Map(); // how each line can be used, when nobody typed them
  const heard = song.heard ? compare(own ? typed : null, song.heard, song.facts?.seconds) : null;
  // Nobody has seen these lines, so a number means nothing to them; the time does. readLyrics leaves out what has no words, so they are matched up by their text.
  if (heard && !own) { let i = 0; const rows = made.text.split('\n'); heard.at = {}; const rate = song.ideas ? gradeRows(made) : []; for (const l of lyrics.lines) { while (i < rows.length && rows[i].trim() !== l.text) i++; if (i < rows.length) { graded.set(l.n, rate[i]); heard.at[l.n] = made.at[i++]; } } }
  const whole = song.leads ? leadFor(song) : null, by = whole && leadsOf(song.heard, whole.lead, whole.worked);
  // A song can be sung in one part and rapped in the next: then each part goes by its own.
  const lead = whole && { ...whole, lead: by.lead, parts: by.parts };
  const ideas = !!song.ideas && (own || [...graded.values()].filter((g) => g === 'clear' || g === 'sense').length >= LEAST), grades = ideas && !own ? graded : null;
  let words = null;
  // Judged by its sound, and there is something to say about that: the words aren't read, and nothing is spent on them.
  if (lead?.lead === 'sound' && song.facts?.map) words = { good: [], weak: [], details: [], craft: true, skipped: true };
  else if (lyrics.count >= 12 && lyrics.english) {
    const raw = await ask(env, WORDS_MODEL, askWords({ style, goal, lyrics, typed: own, ideas, grades }), WORDS_OPTIONS, undefined,
      (j) => craftReply(j) || [j?.strong, j?.weak, j?.details].some(Array.isArray));
    const legacy = raw && raw.craft === undefined && [raw.strong, raw.weak, raw.details].some(Array.isArray);
    words = craftReply(raw) ? ideas ? checkIdeas(raw, { lyrics, grades }) : checkCraft(raw, { lyrics, typed: own, goal })
      : legacy ? check(own ? raw : { ...raw, weak: [] }, { lyrics, style })
      : { good: [], weak: [], details: [], failed: true, dropped: [] };
    if (words.weak.length) words = settle(words, await secondLook(env, words.weak, { lyrics, style, goal, about: words.about }));
  }
  const r = listen({ facts: song.facts || null, lyrics, heard, words, style, typed: own, guessed: song.guessed || null, lead, segments: song.heard, tags: song.leads ? song.tags : null, ideas: !!song.ideas });
  if (!own && typed.count) r.unsure.push(heard?.words
    ? 'The supplied fragment was brief. Any reading of words here is provisional and based on the transcription.'
    : 'The supplied fragment was too brief for a developed lyric reading.');
  // What a model that was away has left out, for whoever wants to try again.
  r.missed = [words?.failed && 'words', [...(song.sound || []).slice(0, style.most), ...(song.writing || []).slice(0, style.most)].length > style.asked && 'style'].filter(Boolean);
  return r;
}
