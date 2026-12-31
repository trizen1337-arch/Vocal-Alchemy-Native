// Battles: one verse calls, another answers on the same beat, and everyone
// else votes. The score so far stays hidden until you vote, and a vote only
// counts once both sides were heard, checked against the clock like judging.

import { fail, json, body, now, newId, str, int, marks, HOUR, DAY } from './util.js';
import { requireUser, rank } from './auth.js';
import { RULES } from './rules.js';
import { trackViews, person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { blockedEither, hiddenIds, userByHandle } from './graph.js';
import { commentList, writeComment } from './tracks.js';
import { baseWeight } from './judge.js';
import { crown, prize } from './rewards.js';

/** What must be heard of one side before a vote counts. */
export const earMs = (durationMs) => Math.min(Math.ceil(durationMs * RULES.battleHearFraction), RULES.battleHearCapMs);

const winnerSide = (b) => (b.status !== 'done' ? null : b.winner_id === null ? 'draw' : b.winner_id === b.by_id ? 'by' : 'to');

/** Battles as [viewer] sees them, in the order of [rows]. */
export async function battleViews(env, rows, viewer) {
  if (!rows.length) return [];
  const t = now(env);
  const m = marks(rows);
  const called = rows.filter((r) => r.to_id && !r.to_track).map((r) => r.to_id);
  const [votes, ears, tallies, people] = (await env.DB.batch([
    env.DB.prepare(`SELECT battle_id, side FROM battle_votes WHERE user_id = ? AND battle_id IN (${m})`).bind(viewer.id, ...rows.map((r) => r.id)),
    env.DB.prepare(`SELECT battle_id, side, heard_ms FROM battle_ears WHERE user_id = ? AND battle_id IN (${m})`).bind(viewer.id, ...rows.map((r) => r.id)),
    env.DB.prepare(
      `SELECT battle_id, SUM(CASE WHEN side = 'by' THEN weight ELSE 0 END) b, SUM(weight) w FROM battle_votes WHERE battle_id IN (${m}) GROUP BY battle_id`,
    ).bind(...rows.map((r) => r.id)),
    env.DB.prepare(`SELECT ${personCols('u', 'u')} FROM users u WHERE u.id IN (${marks(called.length ? called : [''])})`).bind(...(called.length ? called : [''])),
  ])).map((r) => r.results);
  const songs = new Map((await trackViews(env, rows.flatMap((r) => [r.by_track, r.to_track]).filter(Boolean), viewer.id)).map((s) => [s.id, s]));
  // What somebody reported the team has to be able to hear.
  const closed = rank(viewer) > 0 ? rows.filter((r) => songs.get(r.by_track)?.sealed).map((r) => r.id) : [];
  if (closed.length) for (const { target_id } of (await env.DB.prepare(`SELECT DISTINCT target_id FROM reports WHERE target_type = 'battle' AND target_id IN (${marks(closed)})`).bind(...closed).all()).results) {
    const s = songs.get(rows.find((r) => r.id === target_id).by_track); s.audio = `/v1/media/${s.id}/audio`;
  }
  return rows.map((r) => {
    const vote = votes.find((v) => v.battle_id === r.id)?.side ?? null;
    const heard = (side) => ears.find((e) => e.battle_id === r.id && e.side === side)?.heard_ms ?? 0;
    const tally = tallies.find((x) => x.battle_id === r.id);
    const by = songs.get(r.by_track) ?? null;
    const to = r.to_track ? songs.get(r.to_track) ?? null : null;
    const yourSide = r.by_id === viewer.id ? 'by' : r.to_id === viewer.id ? 'to' : null;
    const open = r.status === 'done' || !!vote || !!yourSide;
    return {
      id: r.id,
      title: r.title,
      status: r.status,
      direct: !!r.direct,
      blind: !!r.blind, // nobody hears the first verse until it is answered
      createdAt: r.created_at,
      answerBy: r.answer_by,
      votingEnds: r.voting_ends,
      by,
      to,
      calledOut: person(people.find((p) => p.u_id === r.to_id && !r.to_track), 'u', t),
      votes: r.votes_n,
      comments: r.comments_n,
      yourSide,
      yourVote: vote,
      // The score so far would lead the next voter, so it shows after your own vote.
      byShare: !open ? null : r.status === 'done' ? r.by_share : tally?.w ? tally.b / tally.w : null,
      winner: winnerSide(r),
      heard: { by: heard('by'), to: heard('to') },
      need: { by: by ? earMs(by.durationMs) : 0, to: to ? earMs(to.durationMs) : 0 },
    };
  });
}

export async function battleView(env, id, viewer) {
  const row = await env.DB.prepare(`SELECT * FROM battles WHERE id = ?`).bind(id).first();
  if (!row || row.status === 'removed') fail(404, 'no_battle');
  return (await battleViews(env, [row], viewer))[0];
}

async function battleRow(env, id) {
  const row = await env.DB.prepare(`SELECT * FROM battles WHERE id = ?`).bind(id).first();
  if (!row || row.status === 'removed') fail(404, 'no_battle');
  return row;
}

async function myVerse(env, user, trackId) {
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(String(trackId || '')).first();
  if (!track || track.user_id !== user.id || track.status !== 'live') fail(404, 'no_track');
  const busy = await env.DB.prepare(`SELECT 1 FROM battles WHERE status IN ('open', 'voting') AND (by_track = ?1 OR to_track = ?1)`).bind(track.id).first();
  if (await env.DB.prepare('SELECT 1 FROM league_verses WHERE track=?').bind(track.id).first()) fail(409,'league_verse');
  if (busy) fail(409, 'track_in_battle', 'That song is already in a battle');
  return track;
}

/** POST /v1/battles {trackId, to?: handle, title?}: a call-out, or a call open to anyone. */
export async function createBattle(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  const title = b.title ? str(b.title, { max: 60, name: 'title' }) : '';
  const open = (await env.DB.prepare(`SELECT COUNT(*) n FROM battles WHERE by_id = ? AND status = 'open'`).bind(user.id).first()).n;
  if (open >= RULES.battlesOpenPerUser) fail(409, 'battle_limit', `You can have ${RULES.battlesOpenPerUser} calls waiting at a time`);
  const track = await myVerse(env, user, b.trackId);
  // A song that is out can be heard already, and saying otherwise would be a lie.
  if (b.blind === true && !track.battle_only) fail(409, 'not_blind', 'People can hear that song already, so it can’t be sent blind');
  let to = null;
  if (b.to) {
    to = await userByHandle(env, b.to);
    if (to.id === user.id) fail(400, 'self');
    if (await blockedEither(env, user.id, to.id)) fail(404, 'no_user');
  }
  const id = newId('w_');
  const t = now(env);
  await runAll(env, [
    env.DB.prepare(
      `INSERT INTO battles (id, title, beat_id, by_id, by_track, to_id, direct, created_at, answer_by, blind) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(id, title, track.beat_id, user.id, track.id, to?.id ?? null, to ? 1 : 0, t, t + (to ? RULES.battleAnswerHours * HOUR : RULES.battleOpenDays * DAY), b.blind === true ? 1 : 0),
    to && notice(env, { to: to.id, key: `battle:${id}`, kind: 'called_out', actor: user.id, track: track.id, ref: id, body: title }),
  ]);
  return json({ battle: await battleView(env, id, user) }, 201);
}

/** POST /v1/battles/:id/answer {trackId}: the other verse, and voting opens. */
export async function answerBattle(request, env, id) {
  const user = await requireUser(request, env);
  const row = await battleRow(env, id);
  const t = now(env);
  if (row.status !== 'open' || row.answer_by <= t) fail(409, 'battle_closed', 'This call is closed');
  if (row.by_id === user.id) fail(400, 'self', "You can't answer your own call");
  if (row.direct && row.to_id !== user.id) fail(403, 'not_yours', 'This call is for someone else');
  if (await blockedEither(env, user.id, row.by_id)) fail(404, 'no_battle');
  const b = await body(request);
  const track = await myVerse(env, user, b.trackId);
  // The condition keeps two people from answering the same open call.
  const r = await env.DB.prepare(
    `UPDATE battles SET to_id = ?, to_track = ?, status = 'voting', answered_at = ?, voting_ends = ? WHERE id = ? AND status = 'open'`,
  ).bind(user.id, track.id, t, t + RULES.battleVoteHours * HOUR, id).run();
  if (!r.meta.changes) fail(409, 'battle_closed', 'Someone answered first');
  await runAll(env, [notice(env, { to: row.by_id, key: `battle:${id}`, kind: 'battle_on', actor: user.id, track: track.id, ref: id })]);
  return json({ battle: await battleView(env, id, user) });
}

/** POST /v1/battles/:id/decline: whoever was called out says no. DELETE takes your own call back. */
export async function endBattle(request, env, id, decline) {
  const user = await requireUser(request, env);
  const row = await battleRow(env, id);
  if (row.status !== 'open') fail(409, 'battle_closed', 'This battle is already on');
  if (decline ? row.to_id !== user.id : row.by_id !== user.id) fail(403, 'not_yours');
  await runAll(env, [
    env.DB.prepare(`UPDATE battles SET status = ? WHERE id = ? AND status = 'open'`).bind(decline ? 'declined' : 'cancelled', id),
    decline
      ? notice(env, { to: row.by_id, key: `battle:${id}`, kind: 'battle_declined', actor: user.id, track: row.by_track, ref: id })
      : env.DB.prepare(`DELETE FROM notices WHERE key = ?`).bind(`battle:${id}`),
  ]);
  return json({ ok: true });
}

const LISTS = {
  live: [`status = 'voting'`, 'answered_at'],
  open: [`status = 'open' AND direct = 0`, 'created_at'],
  done: [`status = 'done'`, 'settled_at'],
};

export async function visibleBattles(env, rows, viewer) {
  const hidden = await hiddenIds(env, viewer.id);
  return battleViews(env, rows.filter((r) => !hidden.has(r.by_id) && !hidden.has(r.to_id)), viewer);
}

/** GET /v1/battles?tab=live|open|done|mine&before=ms */
export async function listBattles(request, env, url) {
  const viewer = await requireUser(request, env);
  await settleBattles(env);
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const tab = url.searchParams.get('tab') || 'live';
  let rows;
  let at = 'created_at';
  if (tab === 'mine') {
    rows = (await env.DB.prepare(
      `SELECT * FROM battles WHERE (by_id = ?1 OR to_id = ?1) AND status IN ('open', 'voting', 'done') AND created_at < ?2 ORDER BY created_at DESC LIMIT 20`,
    ).bind(viewer.id, before).all()).results;
  } else {
    const [where, col] = LISTS[tab] || fail(400, 'bad_tab');
    at = col;
    rows = (await env.DB.prepare(`SELECT * FROM battles WHERE ${where} AND ${col} < ? ORDER BY ${col} DESC LIMIT 20`).bind(before).all()).results;
  }
  return json({ battles: await visibleBattles(env, rows, viewer), next: rows.length === 20 ? rows[19][at] : null });
}

/** GET /v1/users/:handle/battles: the ones that are on or over. */
export async function userBattles(request, env, handle) {
  const viewer = await requireUser(request, env);
  const u = await userByHandle(env, handle, { young: true });
  const rows = (await env.DB.prepare(
    `SELECT * FROM battles WHERE (by_id = ?1 OR to_id = ?1) AND status IN ('voting', 'done') ORDER BY created_at DESC LIMIT 50`,
  ).bind(u.id).all()).results;
  return json({ battles: await visibleBattles(env, rows, viewer) });
}

export async function getBattle(request, env, id) {
  const viewer = await requireUser(request, env);
  await settleBattles(env, id);
  const row = await battleRow(env, id);
  const hidden = await hiddenIds(env, viewer.id);
  if (hidden.has(row.by_id) || hidden.has(row.to_id)) fail(404, 'no_battle');
  return json({ battle: await battleView(env, id, viewer) });
}

async function votable(env, id, viewer) {
  const row = await battleRow(env, id);
  if (row.status !== 'voting' || row.voting_ends <= now(env)) fail(409, 'voting_closed', 'Voting is over');
  if (row.by_id === viewer.id || row.to_id === viewer.id) fail(403, 'self', "You're in this one");
  return row;
}

/** POST /v1/battles/:id/heard {side, ms}: how far into one side the voter is. */
export async function heard(request, env, id) {
  const viewer = await requireUser(request, env);
  const b = await body(request);
  const side = ['by', 'to'].includes(b.side) ? b.side : fail(400, 'bad_side');
  const row = await votable(env, id, viewer);
  const t = now(env);
  const [track, ears] = await env.DB.batch([
    env.DB.prepare(`SELECT duration_ms FROM tracks WHERE id = ?`).bind(side === 'by' ? row.by_track : row.to_track),
    env.DB.prepare(`SELECT side, started_at, heard_ms FROM battle_ears WHERE battle_id = ? AND user_id = ?`).bind(id, viewer.id),
  ]);
  const duration = track.results[0]?.duration_ms ?? fail(410, 'track_gone');
  const ms = int(b.ms, { min: 0, max: duration + 1000, name: 'position' });
  const mine = ears.results.find((e) => e.side === side);
  const other = ears.results.find((e) => e.side !== side);
  const startedAt = mine?.started_at ?? t;
  // Neither side can run ahead of the clock, nor can both together.
  const both = t - Math.min(startedAt, other?.started_at ?? startedAt) + 2 * RULES.pingSlackMs - (other?.heard_ms ?? 0);
  const got = Math.max(mine?.heard_ms ?? 0, Math.min(ms, t - startedAt + RULES.pingSlackMs, both, duration));
  await env.DB.prepare(
    `INSERT INTO battle_ears (battle_id, user_id, side, started_at, heard_ms) VALUES (?, ?, ?, ?, ?)
     ON CONFLICT (battle_id, user_id, side) DO UPDATE SET heard_ms = excluded.heard_ms`,
  ).bind(id, viewer.id, side, startedAt, got).run();
  return json({ heardMs: got, needMs: earMs(duration), ready: got >= earMs(duration) });
}

/** POST /v1/battles/:id/vote {side}: once, and only after hearing both. */
export async function vote(request, env, id) {
  const viewer = await requireUser(request, env);
  const b = await body(request);
  const side = ['by', 'to'].includes(b.side) ? b.side : fail(400, 'bad_side');
  const row = await votable(env, id, viewer);
  const t = now(env);
  const [tracks, ears, feat, crews] = (await env.DB.batch([
    env.DB.prepare(`SELECT id, duration_ms FROM tracks WHERE id IN (?, ?)`).bind(row.by_track, row.to_track),
    env.DB.prepare(`SELECT side, heard_ms FROM battle_ears WHERE battle_id = ? AND user_id = ?`).bind(id, viewer.id),
    env.DB.prepare(`SELECT 1 FROM track_feats WHERE user_id = ? AND track_id IN (?, ?)`).bind(viewer.id, row.by_track, row.to_track),
    env.DB.prepare(
      `SELECT EXISTS(SELECT 1 FROM crew_members x JOIN crew_members y ON x.crew_id = y.crew_id WHERE x.user_id = ?1 AND y.user_id = ?2) b,
              EXISTS(SELECT 1 FROM crew_members x JOIN crew_members y ON x.crew_id = y.crew_id WHERE x.user_id = ?1 AND y.user_id = ?3) t`,
    ).bind(viewer.id, row.by_id, row.to_id),
  ])).map((r) => r.results);
  if (feat.length) fail(403, 'self', "You're on one of these songs");
  for (const [s, tid] of [['by', row.by_track], ['to', row.to_track]]) {
    const duration = tracks.find((x) => x.id === tid)?.duration_ms ?? fail(410, 'track_gone');
    if ((ears.find((e) => e.side === s)?.heard_ms ?? 0) < earMs(duration)) fail(409, 'keep_listening', 'Hear both sides first');
  }
  const weight = baseWeight(viewer, t) * (crews[0].b !== crews[0].t ? RULES.battleCrewFactor : 1);
  const r = await env.DB.prepare(`INSERT OR IGNORE INTO battle_votes (battle_id, user_id, side, weight, created_at) VALUES (?, ?, ?, ?, ?)`)
    .bind(id, viewer.id, side, weight, t).run();
  if (!r.meta.changes) fail(409, 'already_voted', 'You voted on this one');
  return json({ battle: await battleView(env, id, viewer) });
}

export async function battleComments(request, env, id) {
  const viewer = await requireUser(request, env);
  await battleRow(env, id);
  return json({ comments: await commentList(env, viewer, id, null), pinned: null });
}

export async function commentOnBattle(request, env, id) {
  const viewer = await requireUser(request, env);
  const row = await battleRow(env, id);
  if ((await blockedEither(env, viewer.id, row.by_id)) || (row.to_id && (await blockedEither(env, viewer.id, row.to_id)))) fail(404, 'no_battle');
  const cid = await writeComment(env, viewer, await body(request), { target: id, tellIds: [row.by_id, row.to_id].filter(Boolean), ref: id });
  return json({ id: cid }, 201);
}

/** Closes what is due: counts the votes, pays the crowns, tells both sides. */
export async function settleBattles(env, id = null) {
  const t = now(env);
  const due = (await env.DB.prepare(
    `SELECT * FROM battles WHERE ((status = 'voting' AND voting_ends <= ?1) OR (status = 'open' AND answer_by <= ?1)) ${id ? 'AND id = ?2' : ''} LIMIT 20`,
  ).bind(...(id ? [t, id] : [t])).all()).results;
  for (const b of due) {
    if (b.status === 'open') {
      await runAll(env, [
        env.DB.prepare(`UPDATE battles SET status = 'expired' WHERE id = ? AND status = 'open'`).bind(b.id),
        notice(env, { to: b.by_id, key: `battle:${b.id}`, kind: 'battle_expired', actor: b.to_id, track: b.by_track, ref: b.id }),
      ]);
      continue;
    }
    const v = await env.DB.prepare(
      `SELECT COUNT(*) n, COALESCE(SUM(CASE WHEN side = 'by' THEN weight ELSE 0 END), 0) b, COALESCE(SUM(weight), 0) w FROM battle_votes WHERE battle_id = ?`,
    ).bind(b.id).first();
    const share = v.w > 0 ? v.b / v.w : 0.5;
    const winner = Math.abs(share - 0.5) < 1e-9 ? null : share > 0.5 ? b.by_id : b.to_id;
    const tell = (to, other, track) => notice(env, {
      to, key: `battle:${b.id}`, kind: winner === null ? 'battle_draw' : winner === to ? 'battle_won' : 'battle_lost', actor: other, track, ref: b.id,
      body: String(Math.round((to === b.by_id ? share : 1 - share) * 100)),
    });
    await runAll(env, [
      env.DB.prepare(`UPDATE battles SET status = 'done', settled_at = ?, winner_id = ?, by_share = ? WHERE id = ? AND status = 'voting'`)
        .bind(t, winner, share, b.id),
      ...(winner && v.n >= RULES.battleCrownVotes ? [...crown(env, winner, RULES.crowns.battle, 'battle', b.id), prize(env, winner, RULES.prizes.battle, 'battle', b.id, RULES.prizes.battlesPerDay)] : []),
      tell(b.by_id, b.to_id, b.by_track),
      tell(b.to_id, b.by_id, b.to_track),
    ]);
  }
}
