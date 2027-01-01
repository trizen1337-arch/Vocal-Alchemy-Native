// Activity: the list behind the bell, and the small poll that keeps the
// badges right and lets a closed app show a phone notification.

import { json, privateJson, now, newId } from './util.js';
import { requireUser } from './auth.js';
import { RULES } from './rules.js';
import { person, personCols, imagePath, show } from './views.js';
import { housekeeping } from './settle.js';
import { hiddenFromSql } from './graph.js';

/**
 * A line in [to]'s activity, as a statement for a batch. [key] says what it is
 * about: a newer one with the same key takes the older one's place, so forty
 * likes on one song are one line. Null when there is nobody to tell.
 */
export function notice(env, { to, key, kind, actor = null, track = null, ref = null, body = '', requireActor = false, only = null }) {
  if (!to || to === actor) return null;
  return env.DB.prepare(
    `INSERT INTO notices (id, user_id, key, kind, actor_id, track_id, ref, body, created_at)
     SELECT ?, ?, ?, ?, ?, ?, ?, ?, ? WHERE (? = 0 OR EXISTS (SELECT 1 FROM users WHERE id = ?))
       ${only ? `AND EXISTS (${only.sql})` : ''}
     ON CONFLICT (user_id, key) DO UPDATE SET kind = excluded.kind, actor_id = excluded.actor_id, track_id = excluded.track_id,
       ref = excluded.ref, body = excluded.body, created_at = excluded.created_at`,
  ).bind(newId('q_'), to, key, kind, actor, track, ref, String(body).slice(0, 200), now(env), requireActor ? 1 : 0, actor, ...(only?.args ?? []));
}

/** Runs the statements that aren't null, together. */
export async function runAll(env, stmts) {
  const real = stmts.filter(Boolean);
  return real.length ? env.DB.batch(real) : [];
}

const COLS = `n.id, n.kind, n.track_id, n.ref, n.body, n.created_at, t.title, t.cover, t.likes_n, t.judged_count, ${personCols('u', 'a')}`;
const FROM = `FROM notices n LEFT JOIN users u ON u.id = n.actor_id AND u.banned = 0 LEFT JOIN tracks t ON t.id = n.track_id`;
const CREW_ACCESS = (viewer) => `(r.kind != 'crew' OR EXISTS (
  SELECT 1 FROM crew_members cm JOIN crews c ON c.id = cm.crew_id
  WHERE cm.crew_id = r.crew_id AND cm.user_id = ${viewer} AND c.status = 'live'
))`;

const VISIBLE_NOTICE = `(n.actor_id IS NULL OR (EXISTS (SELECT 1 FROM users a WHERE a.id = n.actor_id AND a.banned = 0 AND a.deleted = 0)
  ${hiddenFromSql('n.actor_id')}))
  AND (NOT (n.kind = 'mention' AND n.track_id IS NULL AND substr(COALESCE(n.ref, ''), 1, 2) = 'm_')
    OR EXISTS (SELECT 1 FROM rooms r JOIN room_members m ON m.room_id = r.id AND m.user_id = n.user_id
      WHERE r.id = n.ref AND r.status = 'live' AND ${CREW_ACCESS('n.user_id')}))`;

const UNREAD_DM = `FROM dm_threads d JOIN users u ON u.id = d.other_id AND u.banned = 0 AND u.deleted = 0
  WHERE d.user_id = ?1 AND d.unread > 0 AND d.muted = 0 AND d.request < 2
  ${hiddenFromSql('d.other_id').replaceAll('?', '?1')}`;
const UNREAD_ROOM = `FROM room_members m JOIN rooms r ON r.id = m.room_id AND r.status = 'live'
  JOIN users u ON u.id = r.last_by AND u.banned = 0 AND u.deleted = 0
  WHERE m.user_id = ?1 AND m.muted = 0 AND r.last_at > m.last_read_at AND r.last_by != ?1
  ${hiddenFromSql('r.last_by').replaceAll('?', '?1')} AND ${CREW_ACCESS('?1')}`;

/** An app from before Barvis would call him "someone", and he is nobody's stand-in. So he is left out unless the app says it knows him. */
const knows = (url) => (url.searchParams.get('barvis') === '1' ? '' : ` AND n.kind NOT LIKE 'barvis%'`) + (url.searchParams.get('cypher') === '1' ? '' : ` AND n.kind NOT LIKE 'cypher%'`) + (url.searchParams.get('shared') === '1' ? '' : ` AND n.kind NOT LIKE 'shared%'`) + (url.searchParams.get('feedback') === '1' ? '' : ` AND n.kind NOT LIKE 'teamreview%' AND n.kind NOT IN ('gifted', 'gifted_quiet', 'gift_sent', 'sentup')`) + (url.searchParams.get('titles') === '1' ? '' : ` AND n.kind != 'title'`);

function view(r, seenAt, t) {
  return {
    id: r.id,
    kind: r.kind,
    at: r.created_at,
    fresh: r.created_at > seenAt,
    who: person(r, 'a', t),
    // "Kay and 11 others": how many more there are behind the newest.
    more: Math.max(0, (r.kind === 'like' ? r.likes_n || 0 : r.kind === 'judged' ? r.judged_count || 0 : 0) - 1),
    trackId: r.track_id,
    title: r.title,
    cover: imagePath(r.cover),
    ref: r.ref,
    body: r.body,
  };
}

/** GET /v1/activity?before=ms */
export async function activity(request, env, url) {
  const user = await requireUser(request, env);
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const known = knows(url);
  const rows = (await env.DB.prepare(
    `SELECT ${COLS} ${FROM} WHERE n.user_id = ? AND n.created_at < ? AND ${VISIBLE_NOTICE}${known} ORDER BY n.created_at DESC LIMIT 40`,
  ).bind(user.id, before, user.id, user.id).all()).results;
  const t = now(env);
  return privateJson({
    items: rows.map((r) => view(r, user.notices_seen_at, t)),
    next: rows.length === 40 ? rows[rows.length - 1].created_at : null,
  });
}

/** POST /v1/activity/seen */
export async function seen(request, env) {
  const user = await requireUser(request, env);
  await env.DB.prepare(`UPDATE users SET notices_seen_at = ? WHERE id = ?`).bind(now(env), user.id).run();
  return json({ ok: true });
}

/**
 * GET /v1/pulse?detail=1: how many conversations and activity lines are new.
 * With detail, the newest of each, for a notification while the app is closed.
 */
export async function pulse(request, env, url) {
  const user = await requireUser(request, env);
  await housekeeping(env);
  const detail = url.searchParams.get('detail') === '1', known = knows(url);
  const t = now(env);
  const stmts = [
    env.DB.prepare(`SELECT COUNT(*) n FROM notices n WHERE n.user_id = ? AND n.created_at > ? AND ${VISIBLE_NOTICE}${known}`)
      .bind(user.id, user.notices_seen_at, user.id, user.id),
    env.DB.prepare(`SELECT COUNT(*) n ${UNREAD_DM}`).bind(user.id),
    env.DB.prepare(`SELECT COUNT(*) n ${UNREAD_ROOM}`).bind(user.id),
  ];
  if (detail) {
    stmts.push(
      env.DB.prepare(`SELECT ${COLS} ${FROM} WHERE n.user_id = ? AND n.created_at > ? AND ${VISIBLE_NOTICE}${known} ORDER BY n.created_at DESC LIMIT 5`)
        .bind(user.id, user.notices_seen_at, user.id, user.id),
      env.DB.prepare(`SELECT d.last_at, d.last_body, d.unread, ${personCols('u', 'a')}
        ${UNREAD_DM} AND d.last_mine = 0 ORDER BY d.last_at DESC LIMIT 5`).bind(user.id),
      env.DB.prepare(`SELECT r.id, r.name, r.last_at, r.last_body, ${personCols('u', 'a')}
        ${UNREAD_ROOM} ORDER BY r.last_at DESC LIMIT 5`).bind(user.id),
    );
  }
  stmts.push(env.DB.prepare(`SELECT COUNT(*) fresh FROM user_titles WHERE user_id = ? AND seen_at IS NULL`).bind(show.titles ? user.id : ''));
  const r = await env.DB.batch(stmts);
  const out = {
    activity: r[0].results[0].n,
    chats: r[1].results[0].n + r[2].results[0].n,
    credits: user.credits,
    ...(r.at(-1).results[0]?.fresh && { titles: r.at(-1).results[0].fresh }),
  };
  if (detail) {
    out.items = r[3].results.map((x) => view(x, user.notices_seen_at, t));
    out.messages = [
      ...r[4].results.map((x) => ({ at: x.last_at, who: person(x, 'a', t), body: x.last_body, unread: x.unread })),
      ...r[5].results.map((x) => ({ at: x.last_at, who: person(x, 'a', t), body: x.last_body, room: { id: x.id, name: x.name } })),
    ].sort((a, b) => b.at - a.at).slice(0, 5);
  }
  return privateJson(out);
}

/** The plays a song is congratulated for. */
export function milestone(plays) {
  return RULES.playMilestones.includes(plays) ? plays : null;
}
