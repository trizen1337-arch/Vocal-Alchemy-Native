// Stage 7: Premium, labeled Hot feed boosts and paid professional reviews.
// All of it sits behind PAYMENTS_ENABLED, which is off, and stays shut even
// then until moderation is ready (moderation.js). Purchases are
// checked against Google Play on the server; until Play credentials exist
// the checker refuses everything, so nothing can be bought for real.

import { fail, json, body, now, newId, str, HOUR, DAY, forget } from './util.js';
import { requireUser } from './auth.js';
import { paymentsOpen } from './moderation.js';
import { person, personCols } from './views.js';
import { notice, runAll } from './notices.js';
import { RULES, PRODUCTS } from './rules.js';

// Shown in the app as suggestions only; Play Console sets the real prices.
const SUGGESTED = {
  premium_monthly: '$4.99 a month',
  boost_24h: '$1.99',
  boost_72h: '$4.99',
  boost_7d: '$9.99',
  pro_review: '$9.99',
};

export async function store(request, env) {
  return json({
    enabled: await paymentsOpen(env),
    products: Object.keys(PRODUCTS).map((id) => ({ id, kind: PRODUCTS[id].kind, suggestedPrice: SUGGESTED[id] })),
  });
}

/**
 * Asks Google Play whether [token] is a real, paid purchase of [productId].
 * Tests pass env.PLAY_VERIFIER. A deployed Worker needs a Play service
 * account (not set up), so for now this always says no.
 */
async function verifyWithPlay(env, productId, token) {
  if (typeof env.PLAY_VERIFIER === 'function') return env.PLAY_VERIFIER(productId, token);
  if (!env.PLAY_SERVICE_ACCOUNT) return { ok: false, reason: 'play_not_configured' };
  // Real check (androidpublisher purchases.products / purchases.subscriptionsv2)
  // goes here once a Play Console app and service account exist.
  return { ok: false, reason: 'play_not_configured' };
}

async function pickReviewer(env, artistId) {
  return env.DB.prepare(
    `SELECT u.id FROM users u WHERE u.role IN ('reviewer', 'admin') AND u.banned = 0 AND u.id != ?
      ORDER BY (SELECT COUNT(*) FROM reviews r WHERE r.reviewer_id = u.id AND r.status = 'waiting') ASC, u.created_at ASC LIMIT 1`,
  ).bind(artistId).first();
}

/** POST /v1/purchases {productId, purchaseToken, trackId?} */
export async function purchase(request, env) {
  if (!(await paymentsOpen(env))) fail(403, 'payments_disabled', 'Purchases are not open yet');
  const user = await requireUser(request, env);
  const b = await body(request);
  const productId = String(b.productId || '');
  const product = PRODUCTS[productId] || fail(400, 'bad_product');
  const token = str(b.purchaseToken, { min: 8, max: 4096, name: 'purchase token' });
  const existing = await env.DB.prepare(`SELECT * FROM purchases WHERE purchase_token = ?`).bind(token).first();
  if (existing) {
    // The same token twice grants once, and only to whoever sent it first.
    if (existing.user_id !== user.id) fail(409, 'token_used');
    return json({ ok: true, already: true });
  }
  let track = null;
  if (product.kind !== 'subscription') {
    track = await env.DB.prepare(`SELECT * FROM tracks WHERE id = ?`).bind(String(b.trackId || '')).first();
    if (!track || track.user_id !== user.id || track.status !== 'live') fail(404, 'no_track');
  }
  const check = await verifyWithPlay(env, productId, token);
  if (!check.ok) fail(402, check.reason || 'not_verified');
  const t = now(env);
  const pid = newId('p_');
  const stmts = [
    env.DB.prepare(`INSERT INTO purchases (id, user_id, product_id, purchase_token, track_id, state, created_at) VALUES (?, ?, ?, ?, ?, 'verified', ?)`)
      .bind(pid, user.id, productId, token, track?.id ?? null, t),
  ];
  const grant = { productId };
  if (product.kind === 'subscription') {
    const until = check.expiresAt || Math.max(t, user.premium_until) + 30 * DAY;
    stmts.push(env.DB.prepare(`UPDATE users SET premium_until = ? WHERE id = ?`).bind(until, user.id));
    stmts.push(env.DB.prepare(`INSERT INTO memberships (id, user_id, how, days, created_at, ends_at) VALUES (?, ?, 'paid', ?, ?, ?)`).bind(newId('mb_'), user.id, Math.round((until - t) / DAY), t, until));
    grant.premiumUntil = until;
  } else if (product.kind === 'boost') {
    const ends = t + RULES.boostHours[productId] * HOUR;
    stmts.push(env.DB.prepare(`INSERT INTO boosts (id, user_id, track_id, purchase_id, starts_at, ends_at) VALUES (?, ?, ?, ?, ?, ?)`)
      .bind(newId('o_'), user.id, track.id, pid, t, ends));
    stmts.push(forget(env, 'hot'));
    grant.boostEndsAt = ends;
  } else {
    const reviewer = await pickReviewer(env, user.id);
    const rid = newId('v_');
    stmts.push(env.DB.prepare(`INSERT INTO reviews (id, track_id, user_id, purchase_id, reviewer_id, due_at, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)`)
      .bind(rid, track.id, user.id, pid, reviewer?.id ?? null, t + RULES.reviewDays * DAY, t));
    grant.reviewId = rid;
    grant.dueAt = t + RULES.reviewDays * DAY;
  }
  await env.DB.batch(stmts);
  return json({ ok: true, grant }, 201);
}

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
