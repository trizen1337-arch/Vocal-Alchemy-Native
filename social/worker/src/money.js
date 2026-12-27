// The professional reviews of the first days: a reviewer's line of songs, and
// what they wrote. Nobody can order one any more; a person of the team hears
// songs now (teamreviews.js), and buying is in pay.js and play.js.

import { fail, json, body, now, str } from './util.js';
import { requireUser } from './auth.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';

/** GET /v1/reviews/queue: what a reviewer owes. */
export async function reviewQueue(request, env) {
  const user = await requireUser(request, env);
  if (!['reviewer', 'admin'].includes(user.role)) fail(403, 'reviewers_only');
  const rows = (await env.DB.prepare(
    `SELECT r.id, r.track_id, r.due_at, t.title FROM reviews r JOIN tracks t ON t.id = r.track_id
      WHERE r.reviewer_id = ? AND r.status = 'waiting' ORDER BY r.due_at`,
  ).bind(user.id).all()).results;
  return json({ reviews: rows.map((r) => ({ id: r.id, trackId: r.track_id, title: r.title, dueAt: r.due_at, audio: `/v1/media/${r.track_id}/audio` })) });
}

/** POST /v1/reviews/:id {body}: the written review. It never feeds a chart. */
export async function deliverReview(request, env, id) {
  const user = await requireUser(request, env);
  const r = await env.DB.prepare(`SELECT * FROM reviews WHERE id = ?`).bind(id).first();
  if (!r || r.reviewer_id !== user.id) fail(404, 'no_review');
  if (r.status !== 'waiting') fail(409, 'already_delivered');
  const b = await body(request);
  const text = str(b.body, { min: 200, max: 5000, name: 'review' });
  await runAll(env, [
    env.DB.prepare(`UPDATE reviews SET body = ?, status = 'delivered', delivered_at = ? WHERE id = ?`).bind(text, now(env), id),
    notice(env, { to: r.user_id, key: `review:${id}`, kind: 'review', actor: user.id, track: r.track_id, body: text }),
  ]);
  return json({ ok: true });
}

export async function myReviews(request, env, trackId) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT r.*, ${personCols('u', 'u')} FROM reviews r LEFT JOIN users u ON u.id = r.reviewer_id
      WHERE r.track_id = ? AND r.user_id = ? ORDER BY r.created_at DESC`,
  ).bind(trackId, user.id).all()).results;
  return json({
    reviews: rows.map((r) => ({
      id: r.id, status: r.status, dueAt: r.due_at, body: r.body, deliveredAt: r.delivered_at,
      // Paid reviewers are named; they're verified, not anonymous judges.
      reviewer: person(r, 'u'),
    })),
  });
}
