// The professional reviews of the first days, as the artist still reads them.
// Nobody can order or write one any more: a person of the team hears songs now
// (teamreviews.js), under the one check of who may review, and buying is in
// pay.js and play.js.

import { json } from './util.js';
import { requireUser } from './auth.js';
import { person, personCols } from './views.js';

/** GET /v1/tracks/:id/reviews */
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
