// Deivox Radio: what the team picked, and between that the best of the week and
// songs that still wait for their first listeners. Everyone hears the same song
// at about the same time: the line is shuffled once a day, and where it is
// follows from the clock. The stations beside it are in music/listening.js.
//
// Free, no ads, skip as much as you like. Nothing that is paid for gets a song
// on here, and a listen from here counts for no chart.

import { fail, json, body, now, str, dayOf, weekOf, sha256, cached, forget, DAY } from './util.js';
import { requireUser, requireTeam, rank } from './auth.js';
import { logged } from './team.js';
import { trackViews, person, personCols } from './views.js';
import { hiddenIds } from './graph.js';
import { ranking } from './top.js';
import { notice, runAll } from './notices.js';
import { RULES } from './rules.js';
import { isIndependent, requireIndependent } from './editorialConflicts.js';

const LIVE = `t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0`;

/** Today's line for everyone: [id, artist, length, why it's on: 1 picked by the team, 0 from the chart, 2 waiting for listeners]. */
async function line(env) {
  const t = now(env);
  const day = dayOf(t);
  return cached(env, 'radio', RULES.radio.cacheMs, async () => {
    const { results: picks } = await env.DB.prepare(
      `SELECT t.id, t.user_id, t.duration_ms FROM radio r JOIN tracks t ON t.id = r.track_id JOIN users u ON u.id = t.user_id WHERE ${LIVE} ORDER BY r.added_at DESC LIMIT ${RULES.radio.picksMax}`,
    ).all();
    const line = picks.map((p) => [p.id, p.user_id, p.duration_ms, 1]);
    const seen = new Set(picks.map((p) => p.id));
    // The best of the app fills what the picks leave open.
    const charted = [...(await ranking(env, 'songs', weekOf(t))), ...(await ranking(env, 'songs', weekOf(t - 7 * DAY)))].slice(0, 60).map((s) => s.id);
    const lengths = charted.length
      ? (await env.DB.prepare(`SELECT t.id, t.user_id, t.duration_ms FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id IN (${charted.map(() => '?').join(', ')}) AND ${LIVE}`).bind(...charted).all()).results : [];
    const best = charted.map((id) => lengths.find((r) => r.id === id)).filter(Boolean);
    // Not all of it: a chart that also filled the radio would only ever make the known better known.
    const most = Math.max(RULES.radio.size, picks.length), kept = Math.round((most - picks.length) * RULES.radio.newShare), theirs = new Map();
    for (const s of best) {
      if (line.length >= most - kept) break;
      const n = theirs.get(s.user_id) ?? 0;
      if (!seen.has(s.id) && n < RULES.radio.chartEach) { seen.add(s.id); theirs.set(s.user_id, n + 1); line.push([s.id, s.user_id, s.duration_ms, 0]); }
    }
    // One each, by artists who aren't on yet, drawn anew every day.
    const on = new Set(line.map((s) => s[1]));
    const { results: waiting } = await env.DB.prepare(`SELECT id, user_id, duration_ms FROM (
        SELECT t.id, t.user_id, t.duration_ms, (t.rowid * 7919 + ?1 * 104729) % 100003 dice, ROW_NUMBER() OVER (PARTITION BY t.user_id ORDER BY t.plays_n, t.rowid) nth
          FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${LIVE} AND t.audio_key IS NOT NULL AND t.plays_n < ?2 AND u.followers_n < ?3
      ) WHERE nth = 1 ORDER BY dice, id LIMIT 200`).bind(Math.floor(t / DAY), RULES.music.quietPlays, RULES.music.quietFollowers).all();
    for (const s of waiting) {
      if (line.length >= most) break;
      if (!seen.has(s.id) && !on.has(s.user_id)) { seen.add(s.id); on.add(s.user_id); line.push([s.id, s.user_id, s.duration_ms, 2]); }
    }
    const order = new Map();
    for (const [id] of line) order.set(id, await sha256(`${day}|${id}`));
    return line.sort((a, b) => (order.get(a[0]) < order.get(b[0]) ? -1 : 1));
  });
}

/** GET /v1/radio: what is on, and what comes after it. */
export async function radio(request, env) {
  const viewer = await requireUser(request, env);
  const all = await line(env);
  const hidden = await hiddenIds(env, viewer.id);
  // The line can be minutes old. What was hidden or deleted since isn't on it any more.
  const there = new Set((await env.DB.prepare(`SELECT t.id FROM tracks t JOIN users u ON u.id = t.user_id WHERE ${LIVE} AND t.id IN (SELECT value FROM json_each(?))`).bind(JSON.stringify(all.map((s) => s[0]))).all()).results.map((r) => r.id));
  const total = all.reduce((n, s) => n + s[2], 0);
  let left = total ? now(env) % total : 0;
  let at = 0;
  while (at < all.length && left >= all[at][2]) left -= all[at++][2];
  const from = [...all.slice(at), ...all.slice(0, at)].filter((s) => !hidden.has(s[1]) && there.has(s[0])).slice(0, RULES.radio.ahead);
  const songs = await trackViews(env, from.map((s) => s[0]), viewer.id, { slots: Object.fromEntries(from.map((s) => [s[0], 'radio'])) });
  const picked = from.filter((s) => s[3] === 1).map((s) => s[0]);
  const why = picked.length
    ? (await env.DB.prepare(`SELECT r.track_id, r.note, ${personCols('u', 'u')} FROM radio r JOIN users u ON u.id = r.added_by WHERE r.track_id IN (${picked.map(() => '?').join(', ')})`).bind(...picked).all()).results : [];
  return json({ team: rank(viewer) > 0, line: songs, picks: Object.fromEntries(why.map((r) => [r.track_id, { by: person(r, 'u'), note: r.note }])),
    // Said of every song, so that a pick by a person is never taken for a count, or the other way round.
    why: Object.fromEntries(from.map((s) => [s[0], s[3] === 1 ? { kind: 'team', text: 'Picked by the team' } : s[3] === 2 ? { kind: 'fresh', text: 'Not many have heard this one yet' } : { kind: 'chart', text: 'From this week’s chart' }])) });
}

/** GET /v1/radio/picks: all of them, for the team. */
export async function picks(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const rows = (await env.DB.prepare(
    `SELECT r.track_id, r.note, r.added_at, ${personCols('u', 'u')} FROM radio r JOIN tracks t ON t.id = r.track_id AND t.status = 'live' LEFT JOIN users u ON u.id = r.added_by ORDER BY r.added_at DESC LIMIT ${RULES.radio.picksMax}`,
  ).all()).results;
  const songs = await trackViews(env, rows.map((r) => r.track_id), user.id);
  return json({ most: RULES.radio.picksMax, picks: rows.map((r) => ({ track: songs.find((t) => t.id === r.track_id), by: person(r, 'u'), note: r.note, at: r.added_at })).filter((p) => p.track) });
}

/** PUT /v1/radio/:id {note?} and DELETE */
export async function pick(request, env, id, on) {
  const user = await requireUser(request, env);
  requireTeam(user);
  if (!on) {
    const r = await env.DB.prepare(`DELETE FROM radio WHERE track_id = ?`).bind(id).run();
    if (r.meta.changes) await env.DB.batch([forget(env, 'radio'), logged(env, user, 'unradio', 'track', id)]);
    return json({ ok: true });
  }
  const b = await body(request);
  const note = b.note ? str(b.note, { max: 140, name: 'note' }) : '';
  const t = await env.DB.prepare(`SELECT t.id, t.user_id FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id = ? AND ${LIVE}`).bind(id).first();
  if (!t) fail(404, 'no_track');
  requireIndependent(await isIndependent(env, user, id));
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO radio (track_id, added_by, note, added_at) SELECT ?1, ?2, ?3, ?4 WHERE (SELECT COUNT(*) FROM radio r JOIN tracks t ON t.id = r.track_id AND t.status = 'live') < ?5`)
    .bind(id, user.id, note, now(env), RULES.radio.picksMax).run();
  if (!r.meta.changes) {
    const there = await env.DB.prepare(`UPDATE radio SET note = ?1 WHERE track_id = ?2`).bind(note, id).run();
    if (!there.meta.changes) fail(409, 'radio_full', `Up to ${RULES.radio.picksMax} picks. Take one off first`);
    return json({ ok: true });
  }
  await runAll(env, [
    forget(env, 'radio'), logged(env, user, 'radio', 'track', id, { note }),
    t.user_id !== user.id && notice(env, { to: t.user_id, key: `radio:${id}`, kind: 'radio', track: id, body: note }),
  ]);
  return json({ ok: true }, 201);
}
