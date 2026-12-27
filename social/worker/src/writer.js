// Barvis beside somebody who writes: bars they could say next, from a model, weighed
// before anyone sees them (listener/bars.js). A few a day for everybody and more for members,
// inside what Cloudflare gives for nothing (ai.js).
//
// Rhymes, syllables and what a beat holds are worked out on the phone and ask
// nothing of us. This is only asked with a tap, and only then the lines come here.
// They go to the model and are kept nowhere: not in the database, not in a log.

import { fail, json, body, now, dayOf, DAY } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { kindsOf } from './kinds.js';
import { here } from './barvis.js';
import { isMember } from './members.js';
import { take, settle } from './ai.js';
import { ask } from './listener/job.js';
import { readLyrics, wordsIn } from './listener/words.js';
import { askBars, askPick, craftOf, BARS_MODEL, BARS_OPTIONS, PICK_OPTIONS } from './listener/bars-ask.js';
import { sift, chosen, depthOf, plainLine } from './listener/bars.js';

const W = RULES.writer;
const PARTS = ['hook', 'chorus', 'verse', 'bridge', 'intro', 'outro'];
const between = (v, lo, hi, or) => (Number.isFinite(v) ? Math.min(hi, Math.max(lo, Math.round(v))) : or);

/** How deep the best of a style are written here: vowels in a rhyme, as a whole number to aim for. */
async function aimOf(env, style, craft) {
  const least = craft?.deep ?? 2;
  if (!style) return least;
  const r = await env.DB.prepare(
    `SELECT AVG(rhyme) AS deep, COUNT(*) AS n FROM (SELECT d.rhyme FROM writer_depth d JOIN tracks t ON t.id = d.track_id WHERE d.style = ? AND t.status = 'live' ORDER BY d.rhyme DESC LIMIT ?)`,
  ).bind(style, W.deepest).first();
  return r?.n >= 3 ? Math.min(4, Math.max(least, Math.round(r.deep))) : least;
}

/** A few lines of their own from other songs, the ones with the most in them: so that he talks as they do. Nobody else's, ever. */
async function voiceOf(env, user) {
  if (user.barvis_off) return [];
  const { results } = await env.DB.prepare(`SELECT lyrics FROM tracks WHERE user_id = ? AND status = 'live' AND kind = 'song' AND lyrics != '' ORDER BY created_at DESC LIMIT 4`).bind(user.id).all();
  return results.flatMap(({ lyrics }) => { const l = readLyrics(lyrics); return l.short || !l.english ? [] : l.lines.filter((x) => !x.first && x.words.length >= 5 && x.text.length <= W.lineMax).sort((a, b) => (b.rhyme + b.inside) - (a.rhyme + a.inside)).slice(0, 2).map((x) => x.text); }).slice(0, W.voice);
}

/** POST /v1/barvis/bars */
export async function bars(request, env) {
  const user = await requireUser(request, env);
  if (!here(env)) fail(503, 'not_here', "Barvis can't write right now. His rhymes still work");
  const b = await body(request);
  const want = ['next', 'finish', 'start'].includes(b.want) ? b.want : fail(400, 'bad_want');
  const all = (Array.isArray(b.lines) ? b.lines : []).map((l) => plainLine(l).slice(0, W.lineMax)).filter(Boolean), lines = all.slice(-W.lines);
  const line = plainLine(b.line).slice(0, W.lineMax), about = plainLine(b.about).slice(0, W.aboutMax);
  if (want === 'next' && !lines.length) fail(400, 'no_lines', 'Write a line first, and he goes on from there');
  if (want === 'finish' && !line) fail(400, 'no_lines', 'Begin the line, and he finishes it');
  const beat = b.beat && typeof b.beat === 'object' ? b.beat : {};
  const style = String(beat.style || '').toLowerCase(), craft = craftOf(style);
  const lo = between(beat.lo, 3, 24, 8), hi = between(beat.hi, lo + 1, 28, lo + 5), part = PARTS.includes(String(beat.part || '').toLowerCase()) ? beat.part.toLowerCase() : null;

  // Counted before he is asked, so that many taps at once can't get past it. Given back when nothing came of it.
  const member = isMember(env, user), most = member ? W.memberPerDay : W.perDay;
  const day = dayOf(now(env)), rest = "His rhymes still work, and he's back tomorrow";
  const mine = await env.DB.prepare(`INSERT INTO writer_days (day, user_id, n) VALUES (?1, ?2, 1) ON CONFLICT (day, user_id) DO UPDATE SET n = n + 1 WHERE n < ?3 RETURNING n`).bind(day, user.id, most).first();
  if (!mine) fail(429, 'enough_today', member ? `That's ${most} for today. ${rest}` : `That's your ${most} for today. Members get up to ${W.memberPerDay} a day. His rhymes still work`);
  const back = () => env.DB.prepare(`UPDATE writer_days SET n = n - 1 WHERE day = ? AND user_id = ?`).bind(day, user.id).run();
  if (!(await take(env, RULES.ai.bars, member))) { await back(); fail(429, 'enough_today', `Barvis has written all he can for today. ${rest}`); }
  let took = 0;
  const meter = { tell: (n) => { took += n; } };

  const [aim, voice] = await Promise.all([aimOf(env, craft && style, craft), voiceOf(env, user)]);
  // The end of the line it answers. In the middle of a pair that is the line above; one that stands alone rhymes on to it as well.
  const above = lines.at(-1), rhyme = want === 'start' || !above ? null : wordsIn(above).slice(-3).join(' ');
  const bpm = between(beat.bpm, 40, 300, 0), mood = ['minor', 'major'].includes(beat.mood) ? beat.mood : '';
  const song = { want, lines, line, about, voice, craft, aim, part, beat: [bpm && `${bpm} BPM`, mood && `in a ${mood} key, ${mood === 'minor' ? 'darker' : 'brighter'}`].filter(Boolean).join(', ') || 'not known', room: [lo, hi], rhyme };
  const raw = (await Promise.all(['sense', 'sound'].map((lean) => ask(env, BARS_MODEL, askBars(song, lean), BARS_OPTIONS, meter)))).flatMap((r) => (Array.isArray(r?.bars) ? r.bars : []));
  const pile = sift(raw, song);
  if (!pile.length) { await settle(env, RULES.ai.bars, took); await back(); fail(raw.length ? 422 : 503, raw.length ? 'nothing_good' : 'not_here', raw.length ? "Nothing he'd put his name to. Try again, or change the line above" : "Barvis can't write right now. His rhymes still work"); }
  const out = chosen(pile.length > 1 ? await ask(env, BARS_MODEL, askPick(song, pile), PICK_OPTIONS, meter) : null, pile);
  await settle(env, RULES.ai.bars, took);
  return json({ bars: out, left: Math.max(0, most - mine.n), of: most, member });
}

/** After he has listened to a song: how deep it is written, in numbers. [tags]: what it is said to be; the first he knows the craft of counts. */
export async function learn(env, track, tags) {
  const s = tags.map((x) => String(x).toLowerCase()).find(craftOf) || '', d = s && track.lyrics ? depthOf(readLyrics(track.lyrics)) : null;
  // One that says nothing is written down as well, so that it isn't read again every hour.
  await env.DB.prepare(`INSERT OR REPLACE INTO writer_depth (track_id, style, rhyme, inside, syllables) VALUES (?, ?, ?, ?, ?)`).bind(track.id, d ? s : '', d?.rhyme ?? 0, d?.inside ?? 0, d?.syllables ?? 0).run();
}

/** Songs he heard before he learned to write, a few at a time. */
export async function catchUp(env, most = 10) {
  const { results } = await env.DB.prepare(
    `SELECT t.* FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.status = 'live' AND t.kind = 'song' AND t.barvis_off = 0 AND u.barvis_off = 0
       AND EXISTS (SELECT 1 FROM barvis_notes n WHERE n.track_id = t.id AND n.state = 'done') AND NOT EXISTS (SELECT 1 FROM writer_depth d WHERE d.track_id = t.id) LIMIT ?`,
  ).bind(most).all();
  for (const t of results) { const k = kindsOf(t); await learn(env, t, [...k.sound, ...k.writing]); }
  return results.length;
}

/** Old days are of no use to anybody. */
export const tidyDays = (env) => env.DB.prepare(`DELETE FROM writer_days WHERE day < ?`).bind(dayOf(now(env) - 2 * DAY)).run();
