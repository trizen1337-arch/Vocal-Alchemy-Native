// Deivox Radio: what the team picked, and between that the best of the week.
// Everyone hears the same song at about the same time: the line is shuffled
// once a day, and where it is follows from the clock.

import { fail, json, body, now, str, dayOf, weekOf, sha256, cached, forget, DAY } from './util.js';
import { requireUser, requireTeam, rank } from './auth.js';
import { logged } from './team.js';
import { trackViews, person, personCols } from './views.js';
import { hiddenIds } from './graph.js';
import { ranking } from './top.js';
import { notice, runAll } from './notices.js';
import { RULES } from './rules.js';

const LIVE = `t.status = 'live' AND t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0 AND u.banned = 0`;

/** Today's line for everyone: [id, artist, length, picked]. */
async function line(env) {
  const t = now(env);
  const day = dayOf(t);
  return cached(env, 'radio', RULES.radio.cacheMs, async () => {
    const [picks, featured] = (await env.DB.batch([
      env.DB.prepare(`SELECT t.id, t.user_id, t.duration_ms FROM radio r JOIN tracks t ON t.id = r.track_id JOIN users u ON u.id = t.user_id WHERE ${LIVE} ORDER BY r.added_at DESC LIMIT ${RULES.radio.picksMax}`),
      env.DB.prepare(`SELECT t.id, t.user_id, t.duration_ms FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.featured_at IS NOT NULL AND ${LIVE} ORDER BY t.featured_at DESC LIMIT 20`),
    ])).map((r) => r.results);
    const line = picks.map((p) => [p.id, p.user_id, p.duration_ms, 1]);
    const seen = new Set(picks.map((p) => p.id));
    // The best of the app fills what the picks leave open.
    const charted = [...(await ranking(env, 'songs', weekOf(t))), ...(await ranking(env, 'songs', weekOf(t - 7 * DAY)))].slice(0, 60).map((s) => s.id);
    const lengths = charted.length
      ? (await env.DB.prepare(`SELECT t.id, t.user_id, t.duration_ms FROM tracks t JOIN users u ON u.id = t.user_id WHERE t.id IN (${charted.map(() => '?').join(', ')}) AND ${LIVE}`).bind(...charted).all()).results : [];
    const best = [...featured, ...charted.map((id) => lengths.find((r) => r.id === id)).filter(Boolean)];
    for (const s of best) {
      if (line.length >= Math.max(RULES.radio.size, picks.length)) break;
      if (!seen.has(s.id)) { seen.add(s.id); line.push([s.id, s.user_id, s.duration_ms, 0]); }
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
  const total = all.reduce((n, s) => n + s[2], 0);
  let left = total ? now(env) % total : 0;
  let at = 0;
  while (at < all.length && left >= all[at][2]) left -= all[at++][2];
  const from = [...all.slice(at), ...all.slice(0, at)].filter((s) => !hidden.has(s[1])).slice(0, RULES.radio.ahead);
  const songs = await trackViews(env, from.map((s) => s[0]), viewer.id, { slots: Object.fromEntries(from.map((s) => [s[0], 'radio'])) });
  const picked = from.filter((s) => s[3]).map((s) => s[0]);
  const why = picked.length
    ? (await env.DB.prepare(`SELECT r.track_id, r.note, ${personCols('u', 'u')} FROM radio r JOIN users u ON u.id = r.added_by WHERE r.track_id IN (${picked.map(() => '?').join(', ')})`).bind(...picked).all()).results : [];
  return json({ team: rank(viewer) > 0, line: songs, picks: Object.fromEntries(why.map((r) => [r.track_id, { by: person(r, 'u'), note: r.note }])) });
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
