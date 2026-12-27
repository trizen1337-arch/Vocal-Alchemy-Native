// Buying in the app from Google Play. That app has no other way to pay, and
// the one people get from us has no Google in it: each sells through its own.
//
// A phone says "this was bought" and hands over Google's token for it. That is
// taken for nothing but a hint: Google is asked, with a key of the owner's,
// what was bought, whether it's paid and which order of ours it is for. Then it
// is given out the way everything else that was paid is (pay.js), and Google is
// told that it was. Membership that renews is looked after from here too: when
// a month is over Google is asked whether the next one was paid.

import { fail, json, body, now, newId, flag, str, sha256, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { readiness } from './moderation.js';
import { newOrder, give, giveMonth, once, itemOf, takeBack, takeBackMonth } from './pay.js';
import { RULES } from './rules.js';

const MINUTE = 60_000;
const APP = 'com.deivox';
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${APP}/purchases`;
const TOKENS = 'https://oauth2.googleapis.com/token';
const AWAY = 'Google Play can’t be reached. Try again in a minute, nothing is lost';

/** The key of the owner's service account, put in by hand as the secret PLAY_SERVICE_ACCOUNT: the JSON file Google gives out. */
function account(env) {
  try {
    const a = JSON.parse(env.PLAY_SERVICE_ACCOUNT || 'null');
    return a?.client_email && a?.private_key ? a : null;
  } catch { return null; }
}

export async function playOpen(env) {
  if (!account(env) || !flag(env, 'PAYMENTS_ENABLED')) return false;
  const r = await readiness(env);
  return r.contact && r.ownerPassword;
}

// Asking Google ------------------------------------------------------------

const b64 = (x) => btoa(typeof x === 'string' ? x : String.fromCharCode(...new Uint8Array(x))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const der = (pem) => Uint8Array.from(atob(pem.replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0));
/** Good for an hour, and kept while this Worker lives. */
let pass = { until: 0 };

async function passFor(env) {
  const a = account(env) || fail(403, 'payments_disabled'), t = now(env);
  if (pass.who === a.client_email && pass.until > t + 5 * MINUTE) return pass.token;
  const at = Math.floor(t / 1000);
  const said = `${b64(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))}.${b64(JSON.stringify({ iss: a.client_email, scope: 'https://www.googleapis.com/auth/androidpublisher', aud: TOKENS, iat: at, exp: at + 3600 }))}`;
  const key = await crypto.subtle.importKey('pkcs8', der(a.private_key), { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const jwt = `${said}.${b64(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, new TextEncoder().encode(said)))}`;
  const r = await (env.PLAY_FETCH || fetch)(TOKENS, { method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: jwt }).toString() });
  const o = await r.json().catch(() => null);
  if (!r.ok || !o?.access_token) { console.error(JSON.stringify({ at: 'play pass', status: r.status, code: o?.error })); fail(502, 'pay_away', AWAY); }
  pass = { who: a.client_email, token: o.access_token, until: t + (o.expires_in || 3600) * 1000 };
  return pass.token;
}

/** What Google says about [path]. Null for something it doesn't know. */
async function google(env, method, path, send) {
  let r;
  try {
    r = await (env.PLAY_FETCH || fetch)(`${API}/${path}`, { method, headers: { authorization: `Bearer ${await passFor(env)}`, ...(send && { 'content-type': 'application/json' }) }, body: send ? JSON.stringify(send) : undefined });
  } catch (e) {
    if (e.code) throw e;
    fail(502, 'pay_away', AWAY);
  }
  if (r.status === 401) pass = { until: 0 };
  // A token that was never Google's, or is long over.
  if ([400, 404, 410].includes(r.status)) return null;
  const text = await r.text();
  if (!r.ok) { console.error(JSON.stringify({ at: 'play', path: path.split('/tokens/')[0], status: r.status })); fail(502, 'pay_away', AWAY); }
  return text.trim() ? JSON.parse(text) : {};
}
const T = encodeURIComponent;

// Selling --------------------------------------------------------------------

/** Who somebody is to Google: nothing it could look up. */
const alias = async (user) => (await sha256(`play:${user}`)).slice(0, 40);

/** POST /v1/play/orders {item, ageOk, to?, quiet?}: a line for it here before Google's own window opens. */
export async function order(request, env) {
  const user = await requireUser(request, env);
  if (!(await playOpen(env))) fail(403, 'payments_disabled', 'The shop isn’t open yet');
  const { id } = await newOrder(env, user, await body(request), 'play');
  return json({ order: id, account: await alias(user.id) }, 201);
}

/**
 * POST /v1/play/purchases {token, renews}: something was bought, or is there
 * still from before. Sent again until it says it's done, which costs nothing.
 */
export async function bought(request, env) {
  const user = await requireUser(request, env);
  if (!account(env)) fail(403, 'payments_disabled');
  const b = await body(request);
  const token = str(b.token, { min: 8, max: 4096, name: 'purchase token' });
  return json(b.renews === true ? await membership(env, token, user) : await thing(env, token, user));
}

/** Which order of ours it is for, and whose. What was started some other way, as in the Play Store itself, is for whoever's phone tells of it first. */
async function orderFor(env, token, user, item, ids, test) {
  const known = await env.DB.prepare(`SELECT o.* FROM play_purchases p JOIN orders o ON o.id = p.order_id WHERE p.token = ?`).bind(token).first();
  if (known) return known;
  let o = ids.order && await env.DB.prepare(`SELECT * FROM orders WHERE id = ? AND via = 'play'`).bind(ids.order).first();
  if (o && (o.item !== item.id || (ids.account && ids.account !== await alias(o.user_id)))) { console.error(JSON.stringify({ at: 'play', order: o.id, odd: item.id })); o = null; }
  // Somebody else's purchase, on a phone that is signed in as another by now, stays with who paid.
  const id = o?.id ?? newId('or_'), t = now(env);
  await env.DB.batch([
    ...(o ? [] : [env.DB.prepare(`INSERT INTO orders (id, user_id, item, cents, credits, created_at, via) SELECT ?1, ?2, ?3, ?4, ?5, ?6, 'play' WHERE NOT EXISTS (SELECT 1 FROM play_purchases WHERE token = ?7)`).bind(id, user.id, item.id === 'gift' ? 'member' : item.id, item.cents, item.credits, t, token)]),
    env.DB.prepare(`INSERT OR IGNORE INTO play_purchases (token, user_id, order_id, product, created_at) VALUES (?, ?, ?, ?, ?)`).bind(token, o?.user_id ?? user.id, id, item.id, t),
    ...(test ? [env.DB.prepare(`UPDATE orders SET test = 1 WHERE id = ?`).bind(id)] : []),
  ]);
  return env.DB.prepare(`SELECT o.* FROM play_purchases p JOIN orders o ON o.id = p.order_id WHERE p.token = ?`).bind(token).first();
}

const finished = (env, token) => env.DB.prepare(`UPDATE play_purchases SET finished = 1 WHERE token = ?`).bind(token).run();

/** Credits, or a month for somebody else. */
async function thing(env, token, user) {
  const p = await google(env, 'GET', `productsv2/tokens/${T(token)}`) || fail(404, 'not_bought', 'Google doesn’t know that purchase');
  const state = p.purchaseStateContext?.purchaseState, line = p.productLineItem?.[0];
  if (state === 'PENDING') return { state: 'pending' };
  if (state !== 'PURCHASED') return { state: 'cancelled' };
  const item = itemOf(String(line?.productId || ''));
  if (!item || item.id === 'member') fail(400, 'bad_product');
  const o = await orderFor(env, token, user, item, { order: p.obfuscatedExternalProfileId, account: p.obfuscatedExternalAccountId }, !!p.testPurchaseContext);
  await give(env, o, { payment: p.orderId ?? null, checkout: null });
  // Handed over. Google can sell the same thing again only when it has heard that.
  if (line.productOfferDetails?.consumptionState !== 'CONSUMPTION_STATE_CONSUMED') await google(env, 'POST', `products/${T(item.id)}/tokens/${T(token)}:consume`);
  await finished(env, token);
  return { state: 'done', order: o.id };
}

const LIVES = { SUBSCRIPTION_STATE_ACTIVE: 'on', SUBSCRIPTION_STATE_IN_GRACE_PERIOD: 'on', SUBSCRIPTION_STATE_ON_HOLD: 'ending', SUBSCRIPTION_STATE_PAUSED: 'ending', SUBSCRIPTION_STATE_CANCELED: 'ending', SUBSCRIPTION_STATE_EXPIRED: 'ended' };

/** Membership: whatever months were paid since it was last looked at, and whether it goes on. [user] is who tells of it, for one that isn't known yet. */
async function membership(env, token, user) {
  const known = await env.DB.prepare(`SELECT * FROM subscriptions WHERE id = ?`).bind(token).first();
  const s = await google(env, 'GET', `subscriptionsv2/tokens/${T(token)}`);
  const t = now(env);
  if (!s) {
    if (!known) fail(404, 'not_bought', 'Google doesn’t know that purchase');
    await env.DB.prepare(`UPDATE subscriptions SET status = 'ended', checked_at = ?1, updated_at = ?1 WHERE id = ?2`).bind(t, token).run();
    return { state: 'cancelled' };
  }
  if (s.subscriptionState === 'SUBSCRIPTION_STATE_PENDING') return { state: 'pending' };
  const line = s.lineItems?.[0], status = LIVES[s.subscriptionState], ends = Date.parse(line?.expiryTime || '');
  if (!status || !(ends > 0) || line.productId !== 'member') return { state: 'cancelled' };
  const ids = s.externalAccountIdentifiers ?? {};
  const o = known || user ? await orderFor(env, token, user ?? { id: known.user_id }, itemOf('member'), { order: ids.obfuscatedExternalProfileId, account: ids.obfuscatedExternalAccountId }, !!s.testPurchase) : fail(404, 'not_bought');
  const paid = line.latestSuccessfulOrderId;
  // While a card is tried again Google moves the end by some days without a new order: those are no month.
  if (paid && (status === 'on' || ends > t)) {
    const from = known?.paid_until || Date.parse(s.startTime || '') || t;
    await giveMonth(env, { sub: token, customer: '', userId: o.user_id, via: 'play', key: paid, start: Math.min(from, ends), end: ends, order: o.id, cents: RULES.shop.memberCents, payment: paid, test: s.testPurchase ? 1 : 0 });
  }
  await env.DB.prepare(`UPDATE subscriptions SET status = ?1, checked_at = ?2, updated_at = ?2 WHERE id = ?3`).bind(status, t, token).run();
  if (s.acknowledgementState !== 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED' && status !== 'ended') await google(env, 'POST', `subscriptions/member/tokens/${T(token)}:acknowledge`, {});
  await finished(env, token);
  // Going from one plan to another, or signing up again, starts a new one and ends the one before.
  if (s.linkedPurchaseToken) await env.DB.prepare(`UPDATE subscriptions SET status = 'ended', updated_at = ? WHERE id = ? AND via = 'play'`).bind(t, s.linkedPurchaseToken).run();
  return { state: status === 'ended' ? 'over' : 'done', order: o.id };
}

/** Stops it at the end of the month that is paid. */
export async function stopPlay(env, token, cancellationType = 'USER_REQUESTED_STOP_RENEWALS') {
  await google(env, 'POST', `subscriptionsv2/tokens/${T(token)}:cancel`, { cancellationContext: { cancellationType } });
}

// Without anybody asking -------------------------------------------------------

/**
 * Once a minute, a few at a time: months that are over, those not looked at for
 * a day, what a phone told of and Google hasn't heard was handed over, and once
 * an hour the money that went back.
 */
export async function lookAfter(env) {
  if (!account(env)) return;
  const t = now(env);
  const quiet = (at, f) => f().catch((e) => console.error(JSON.stringify({ at, code: e.code ?? String(e) })));
  const due = (await env.DB.prepare(
    `SELECT id FROM subscriptions WHERE via = 'play' AND status != 'ended' AND ((paid_until < ?1 AND checked_at < ?1 - ?2) OR checked_at < ?1 - ?3) ORDER BY checked_at LIMIT 4`,
  ).bind(t, 10 * MINUTE, DAY).all()).results;
  for (const s of due) {
    // Written down first: one that Google chokes on doesn't hold up the others.
    await env.DB.prepare(`UPDATE subscriptions SET checked_at = ? WHERE id = ?`).bind(t, s.id).run();
    await quiet('play month', () => membership(env, s.id, null));
  }
  const open = (await env.DB.prepare(`SELECT token, user_id, product FROM play_purchases WHERE finished = 0 AND created_at BETWEEN ?1 - ?2 AND ?1 - ?3 ORDER BY RANDOM() LIMIT 2`).bind(t, 3 * DAY, 2 * MINUTE).all()).results;
  for (const p of open) await quiet('play finish', () => (p.product === 'member' ? membership : thing)(env, p.token, { id: p.user_id }));
  if (await hourly(env, t)) await quiet('play voided', () => voided(env, t));
}

const hourly = async (env, t) => (await env.DB.prepare(`INSERT INTO pay_events (id, at) VALUES ('play:voided', ?1) ON CONFLICT (id) DO UPDATE SET at = excluded.at WHERE at < ?1 - ?2`).bind(t, HOUR).run()).meta.changes > 0;

/** Refunds, and cards whose owner said no: what it bought goes as well. */
async function voided(env, t) {
  let next = null;
  for (let page = 0; page < 5; page++) {
    const r = await google(env, 'GET', `voidedpurchases?type=1&startTime=${t - 3 * DAY}${next ? `&token=${T(next)}` : ''}`);
    for (const v of r?.voidedPurchases ?? []) {
      const o = v.orderId && await env.DB.prepare(`SELECT id, item FROM orders WHERE payment = ? AND via = 'play' AND status = 'paid'`).bind(v.orderId).first();
      if (o) await (o.item === 'member' ? takeBackMonth(env, o.id) : takeBack(env, { payment_intent: v.orderId }));
    }
    next = r?.tokenPagination?.nextPageToken;
    if (!next) break;
  }
}
