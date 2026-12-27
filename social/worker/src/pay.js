// The shop on the website. Two things cost money: a month of membership and
// credits; everything else costs credits. Nobody's card comes near this
// server: Stripe takes the payment on its own page and says so in a signed
// message, and only that message gives anything out. What people buy in the
// app from Google Play comes in through play.js and is given out here too.
//
// It opens when the owner has turned payments on and everything is in place:
// a way to be reached, an owner with a password, a seller's name, the keys.
// With Stripe's test keys it opens for the owner alone, to try it out.

import { fail, json, body, now, newId, flag, dayOf, HOUR, DAY } from './util.js';
import { requireUser } from './auth.js';
import { readiness } from './moderation.js';
import { notice, runAll } from './notices.js';
import { giftFor, told } from './gifts.js';
import { leadBack } from './pages.js';
import { playOpen, stopPlay } from './play.js';
import { RULES } from './rules.js';

const SHOP = RULES.shop;
const API = 'https://api.stripe.com';
/** The shapes this was written against, whatever the account's own setting. */
const VERSION = '2025-03-31.basil';

const testing = (env) => /^(sk|rk)_test_/.test(env.STRIPE_KEY || '');
const site = (env) => (/^https:\/\/[^/]+$|^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(env.SITE_URL || '') ? env.SITE_URL : null);
const keys = (env) => !!(env.STRIPE_KEY && env.STRIPE_WEBHOOK_SECRET && env.SELLER_NAME && site(env));

/** What is still missing before anything can be sold, for the owner's page. */
export async function shopReady(env) {
  const r = await readiness(env);
  return { ...r, seller: !!env.SELLER_NAME, keys: !!(env.STRIPE_KEY && env.STRIPE_WEBHOOK_SECRET), site: !!site(env), on: flag(env, 'PAYMENTS_ENABLED'), test: testing(env) };
}

export async function shopOpen(env, user) {
  if (!keys(env)) return false;
  if (testing(env)) return !!user?.owner;
  // Two-step sign-in keeps the owner's account safe, but whether they have it doesn't stop anyone from buying.
  const r = await readiness(env);
  return flag(env, 'PAYMENTS_ENABLED') && r.contact && r.ownerPassword;
}

export const itemOf = (id) => (id === 'member' ? { id, cents: SHOP.memberCents, credits: 0, name: 'Deivox membership' } : id === 'gift' ? { id, cents: SHOP.memberCents, credits: 0, name: 'A month of Deivox membership, as a gift' } : (() => {
  const p = SHOP.packs.find((x) => x.id === id);
  return p && { ...p, name: `${p.credits} Deivox credits` };
})());

/** Asks Stripe. With [gone], something it no longer knows is null instead of a failure; with [unless], so is a setting of that name it doesn't know. */
async function stripe(env, method, path, { form, key, gone, unless } = {}) {
  const ask = env.STRIPE_FETCH || fetch;
  let r;
  try {
    r = await ask(`${API}${path}`, {
      method,
      headers: { authorization: `Bearer ${env.STRIPE_KEY}`, 'stripe-version': VERSION, ...(form && { 'content-type': 'application/x-www-form-urlencoded' }), ...(key && { 'idempotency-key': key }) },
      body: form ? new URLSearchParams(form).toString() : undefined,
    });
  } catch {
    fail(502, 'pay_away', 'The payment page can’t be reached. Try again in a minute');
  }
  const o = await r.json().catch(() => null);
  if (gone && r.status === 404) return null;
  if (unless && r.status === 400 && o?.error?.code === 'parameter_unknown' && String(o.error.param).startsWith(unless)) return null;
  if (!r.ok || !o) {
    console.error(JSON.stringify({ at: 'stripe', path, status: r.status, kind: o?.error?.type, code: o?.error?.code }));
    fail(502, 'pay_away', 'The payment page can’t be reached. Try again in a minute');
  }
  return o;
}

const mode = (env) => (testing(env) ? 1 : 0);
const running = async (env, userId) => (await env.DB.prepare(`SELECT * FROM subscriptions WHERE user_id = ? AND status != 'ended' AND (test = ? OR via = 'play') ORDER BY status = 'on' DESC, paid_until DESC`).bind(userId, mode(env)).all()).results;

/** What renews, until when, and where it is stopped. */
const said = (sub) => (sub ? { on: sub.status === 'on', until: sub.paid_until, via: sub.via } : null);

/** GET /v1/shop */
export async function shop(request, env) {
  const user = await requireUser(request, env);
  const open = await shopOpen(env, user);
  const [orders, sub] = [
    (await env.DB.prepare(`SELECT o.id, o.item, o.cents, o.credits, o.status, o.back_cents, o.created_at, u.handle FROM orders o LEFT JOIN users u ON u.id = o.for_user AND u.deleted = 0 WHERE o.user_id = ? AND o.status != 'open' ORDER BY o.created_at DESC LIMIT 20`).bind(user.id).all()).results,
    (await running(env, user.id))[0],
  ];
  return json({
    open, test: open && testing(env), seller: env.SELLER_NAME || null, credits: user.credits, memberUntil: user.premium_until > now(env) ? user.premium_until : null,
    member: { cents: SHOP.memberCents, days: RULES.member.monthDays, credits: RULES.member.monthCost },
    packs: SHOP.packs,
    renews: said(sub),
    // Whether the app from Google Play can sell. It isn't told what stands above, which is for the page of Stripe.
    play: await playOpen(env),
    orders: orders.map((o) => ({ id: o.id, item: o.item, cents: o.cents, credits: o.credits, refunded: o.status === 'refunded', back: o.back_cents, at: o.created_at, to: o.handle ?? null })),
  });
}

// The apps that pay on Stripe's page, and are gone back to from there. The one from Google Play isn't one of them: it can't get here.
const APPS = /^com\.deivox(\.preview)?$/;

/** A line for something that is about to be paid, once everything about it holds. */
export async function newOrder(env, user, b, via) {
  const item = itemOf(String(b.item || '')) || fail(400, 'bad_product');
  if (b.ageOk !== true) fail(400, 'age', 'You have to be 18, or have a parent’s okay');
  const t = now(env);
  if (item.id === 'member' && (await running(env, user.id))[0]?.status === 'on') fail(409, 'already_renews', 'Your membership renews by itself already');
  const to = item.id === 'gift' ? await giftFor(env, user, b.to) : null;
  if (to && to.premium_until > t + RULES.gift.aheadDays * DAY) fail(409, 'far_enough', 'They are a member for a good while already');
  const lately = (await env.DB.prepare(`SELECT COUNT(*) n FROM orders WHERE user_id = ? AND created_at > ?`).bind(user.id, t - HOUR).first()).n;
  if (lately >= SHOP.triesPerHour) fail(429, 'slow_down', 'That was a lot of tries. Wait an hour');
  const id = newId('or_');
  await env.DB.prepare(`INSERT INTO orders (id, user_id, item, cents, credits, test, created_at, for_user, quiet, via) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
    .bind(id, user.id, item.id, item.cents, item.credits, via === 'card' && testing(env) ? 1 : 0, t, to?.id ?? null, to && b.quiet === true ? 1 : 0, via).run();
  return { id, item, to };
}

/**
 * POST /v1/shop/checkout {item, ageOk, to?, quiet?, app?}: a line for it here, and the page to pay on. [to] and [quiet]
 * are for a gift, [app] is which Android app asks, so that people land in it again.
 */
export async function checkout(request, env) {
  const user = await requireUser(request, env);
  if (!(await shopOpen(env, user))) fail(403, 'payments_disabled', 'The shop isn’t open yet');
  const b = await body(request);
  const { id, item, to } = await newOrder(env, user, b, 'card');
  const month = item.id === 'member';
  const app = APPS.exec(String(b.app || ''))?.[0];
  const back = (how) => `${new URL(request.url).origin}/paid/${id}?app=${app}${how}`;
  // Whoever was a member before keeps their card and receipts in one place.
  const known = month ? await env.DB.prepare(`SELECT customer FROM subscriptions WHERE user_id = ? AND test = ? AND via = 'card' ORDER BY updated_at DESC LIMIT 1`).bind(user.id, mode(env)).first() : null;
  const form = {
    mode: month ? 'subscription' : 'payment',
    client_reference_id: id,
    'metadata[order]': id,
    [month ? 'subscription_data[metadata][order]' : 'payment_intent_data[metadata][order]']: id,
    [month ? 'subscription_data[metadata][user]' : 'payment_intent_data[metadata][user]']: user.id,
    'line_items[0][quantity]': '1',
    'line_items[0][price_data][currency]': 'usd',
    'line_items[0][price_data][unit_amount]': String(item.cents),
    'line_items[0][price_data][product_data][name]': to ? `A month of Deivox membership for @${to.handle}` : item.name,
    ...(month && { 'line_items[0][price_data][recurring][interval]': 'month' }),
    ...(known && { customer: known.customer }),
    success_url: app ? back('') : `${site(env)}/shop?done=${id}`,
    cancel_url: app ? back('&not=1') : to ? `${site(env)}/u/${to.handle}` : `${site(env)}/shop`,
  };
  // New accounts have Stripe sell in its own name unless told otherwise, and
  // then nothing without a tax category can be paid for. Deivox sells itself.
  const o = await stripe(env, 'POST', '/v1/checkout/sessions', { key: id, form: { ...form, 'managed_payments[enabled]': 'false' }, unless: 'managed_payments' })
    ?? await stripe(env, 'POST', '/v1/checkout/sessions', { key: `${id}:plain`, form });
  await env.DB.prepare(`UPDATE orders SET checkout = ? WHERE id = ?`).bind(o.id, id).run();
  return json({ order: id, url: o.url }, 201);
}

/** GET /paid/:order?app=: where Stripe sends people who came from the app. All it does is lead back into it, which asks for itself whether it was paid. */
export function backToApp(url, order) {
  const app = APPS.exec(url.searchParams.get('app') || '')?.[0];
  if (!app || !/^or_\w{1,60}$/.test(order)) fail(404, 'not_found');
  const not = url.searchParams.has('not');
  return leadBack(`intent://${not ? 'unpaid' : 'paid'}/${order}#Intent;scheme=deivox;package=${app};end`, not);
}

/** GET /v1/shop/orders/:id: whether it has come through, for the page someone comes back to. */
export async function order(request, env, id) {
  const user = await requireUser(request, env);
  const o = await env.DB.prepare(`SELECT * FROM orders WHERE id = ?`).bind(id).first();
  if (!o || o.user_id !== user.id) fail(404, 'no_order');
  const to = o.for_user && (await env.DB.prepare(`SELECT handle FROM users WHERE id = ? AND deleted = 0`).bind(o.for_user).first())?.handle;
  return json({ order: { id: o.id, item: o.item, credits: o.credits, paid: o.status === 'paid', to: to || null }, credits: user.credits });
}

/** PUT and DELETE /v1/shop/renewal: goes on every month, or stops at the end of the one that's paid. */
export async function renewal(request, env, on) {
  const user = await requireUser(request, env);
  const subs = await running(env, user.id);
  if (!subs.length) fail(404, 'no_subscription', 'There’s no membership that renews');
  if (on && subs[0].via === 'play') fail(409, 'in_play', 'You pay for it through Google Play. It goes on from your subscriptions there');
  if (!env.STRIPE_KEY && subs.some((x) => x.via !== 'play')) fail(403, 'payments_disabled');
  // Stopping stops all there are, should someone have paid in two windows; going on needs only one.
  for (const sub of on ? subs.slice(0, 1) : subs) {
    if (sub.via === 'play') await stopPlay(env, sub.id);
    const o = sub.via === 'play' ? { cancel_at_period_end: true } : await stripe(env, 'POST', `/v1/subscriptions/${encodeURIComponent(sub.id)}`, { form: { cancel_at_period_end: String(!on) }, gone: true });
    await env.DB.prepare(`UPDATE subscriptions SET status = ?, updated_at = ? WHERE id = ?`).bind(stateOf(o), now(env), sub.id).run();
  }
  const [left] = await running(env, user.id);
  if (on && left?.status !== 'on') fail(409, 'over', 'That membership has ended. Start a new one');
  return json({ renews: said(left) });
}

/** POST /v1/shop/card: Stripe's own page to change the card and see the receipts. */
export async function card(request, env) {
  const user = await requireUser(request, env);
  const sub = (await running(env, user.id)).find((x) => x.via === 'card');
  if (!sub) fail(404, 'no_subscription', 'There’s no membership that renews');
  if (!env.STRIPE_KEY || !site(env)) fail(403, 'payments_disabled');
  const o = await stripe(env, 'POST', '/v1/billing_portal/sessions', { form: { customer: sub.customer, return_url: `${site(env)}/shop` } });
  return json({ url: o.url });
}

/** Whoever deletes their account isn't charged again. Refuses to go on when that can't be made sure of. */
export async function stopRenewing(env, userId) {
  for (const s of await running(env, userId)) {
    if (s.via === 'play') await stopPlay(env, s.id, 'DEVELOPER_REQUESTED_STOP_PAYMENTS');
    else await stripe(env, 'DELETE', `/v1/subscriptions/${encodeURIComponent(s.id)}`, { gone: true });
    await env.DB.prepare(`UPDATE subscriptions SET status = 'ended', updated_at = ? WHERE id = ?`).bind(now(env), s.id).run();
  }
}

/** Nobody pays for an account that was closed either. Tried again until Stripe has heard of it. */
export async function stopForBanned(env) {
  if (!env.STRIPE_KEY && !env.PLAY_SERVICE_ACCOUNT) return;
  const due = (await env.DB.prepare(`SELECT DISTINCT s.user_id id FROM subscriptions s JOIN users u ON u.id = s.user_id WHERE s.status != 'ended' AND (s.test = ? OR s.via = 'play') AND u.banned = 1 LIMIT 5`).bind(mode(env)).all()).results;
  for (const u of due) await stopRenewing(env, u.id).catch((e) => console.error(JSON.stringify({ at: 'stop renewing', user: u.id, code: e.code })));
}

const stateOf = (o) => (!o || ['canceled', 'incomplete_expired', 'unpaid'].includes(o.status) ? 'ended' : o.cancel_at_period_end || o.cancel_at ? 'ending' : 'on');

// What Stripe says ---------------------------------------------------------

const hex = (b) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, '0')).join('');
const same = (a, b) => { let d = a.length ^ b.length; for (let i = 0; i < Math.min(a.length, b.length); i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i); return d === 0; };

/** Whether [text] is Stripe's own words, said in the last minutes. */
async function signed(env, header, text) {
  const parts = (header || '').split(',').map((x) => x.split('='));
  const t = parts.find(([k]) => k === 't')?.[1];
  const given = parts.filter(([k]) => k === 'v1').map(([, v]) => v || '');
  if (!/^\d{1,12}$/.test(t || '') || !given.length) return false;
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(env.STRIPE_WEBHOOK_SECRET), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  const want = hex(await crypto.subtle.sign('HMAC', key, new TextEncoder().encode(`${t}.${text}`)));
  return given.some((g) => same(g, want)) && Math.abs(now(env) / 1000 - Number(t)) <= 300;
}

/**
 * Runs [stmts] with what they are for written down among them: a second time it
 * runs into itself and nothing happens. [what] is the thing itself, an order or
 * a month, not the message: Stripe can tell of one thing in two messages.
 */
export async function once(env, what, stmts) {
  try {
    await env.DB.batch([env.DB.prepare(`INSERT INTO pay_events (id, at) VALUES (?, ?)`).bind(what, now(env)), ...stmts.filter(Boolean)]);
    return true;
  } catch (x) {
    if (/UNIQUE constraint failed: pay_events/i.test(String(x?.message || x))) return false;
    throw x;
  }
}

const idOf = (x) => (typeof x === 'string' ? x : x?.id ?? null);

/** What Stripe says was paid for an order, once the amount is the one asked for. */
async function giveCredits(env, s) {
  const o = await env.DB.prepare(`SELECT * FROM orders WHERE id = ?`).bind(String(s.client_reference_id || s.metadata?.order || '')).first();
  if (!o || !(o.credits || o.item === 'gift')) return 'no such order';
  // Sales tax, should there ever be any, comes on top of the price.
  if ((s.amount_subtotal ?? s.amount_total) !== o.cents || s.amount_total < o.cents || s.currency !== 'usd') { console.error(JSON.stringify({ at: 'pay', order: o.id, odd: [s.amount_total, s.currency] })); return 'another amount'; }
  return give(env, o, { payment: idOf(s.payment_intent), checkout: s.id });
}

/** Credits, or a gift, for a paid order. The order is asked again inside the batch, so what was refunded meanwhile gives nothing. */
export async function give(env, o, s) {
  if (o.item === 'gift') return giveGift(env, o, s);
  const t = now(env);
  const did = await once(env, `paid:${o.id}`, [
    env.DB.prepare(`UPDATE orders SET status = 'paid', paid_at = ?, payment = ?, checkout = ? WHERE id = ? AND status = 'open'`).bind(t, s.payment, s.checkout, o.id),
    env.DB.prepare(
      `INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref) SELECT ?1, user_id, credits, 'bought', ?2, ?3, id FROM orders WHERE id = ?4 AND status = 'paid'`,
    ).bind(newId('l_'), dayOf(t), t, o.id),
  ]);
  if (did) await runAll(env, [notice(env, { to: o.user_id, key: `order:${o.id}`, kind: 'bought', body: String(o.credits) })]);
  return did ? 'credits' : 'again';
}

/**
 * A month for somebody else, paid once. Whoever isn't there any more can't have
 * it: then the one who paid gets what it costs in credits.
 */
async function giveGift(env, o, s) {
  const t = now(env), days = RULES.member.monthDays;
  const to = await env.DB.prepare(`SELECT id FROM users WHERE id = ? AND deleted = 0 AND banned = 0`).bind(o.for_user).first();
  const paid = env.DB.prepare(`UPDATE orders SET status = 'paid', paid_at = ?, payment = ?, checkout = ?, credits = ? WHERE id = ? AND status = 'open'`).bind(t, s.payment, s.checkout, to ? 0 : RULES.member.monthCost, o.id);
  const did = await once(env, `paid:${o.id}`, to ? [
    paid,
    env.DB.prepare(`INSERT INTO memberships (id, user_id, how, days, by_user, created_at, ends_at) SELECT ?1, id, 'gift', ?2, ?3, ?4, MAX(premium_until, ?4) + ?5 FROM users WHERE id = ?6`).bind(`mb_${o.id}`, days, o.user_id, t, days * DAY, to.id),
    env.DB.prepare(`UPDATE users SET premium_until = MAX(premium_until, ?1) + ?2 WHERE id = ?3`).bind(t, days * DAY, to.id),
    told(env, o.user_id, to.id, days, !!o.quiet, o.id),
    notice(env, { to: o.user_id, key: `order:${o.id}`, kind: 'gift_sent', actor: to.id, body: String(days) }),
  ] : [
    paid,
    env.DB.prepare(`INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref) SELECT ?1, user_id, credits, 'bought', ?2, ?3, id FROM orders WHERE id = ?4 AND status = 'paid'`).bind(newId('l_'), dayOf(t), t, o.id),
    notice(env, { to: o.user_id, key: `order:${o.id}`, kind: 'bought', body: String(RULES.member.monthCost) }),
  ]);
  return did ? (to ? 'gift' : 'credits') : 'again';
}

/** A month that Stripe says was paid. */
async function monthPaid(env, v) {
  const about = v.parent?.subscription_details ?? v.subscription_details ?? {};
  const sub = idOf(about.subscription ?? v.subscription);
  const customer = idOf(v.customer);
  if (!sub || !customer) return 'not a membership';
  const span = (v.lines?.data ?? []).map((l) => l.period).filter((p) => p?.end > p?.start).sort((a, b) => b.end - a.end)[0];
  if (!span) return 'no month in it';
  return giveMonth(env, { sub, customer, userId: about.metadata?.user, via: 'card', key: v.id, start: span.start * 1000, end: span.end * 1000, order: about.metadata?.order, cents: v.amount_paid ?? 0, payment: null, test: mode(env) });
}

/** A month that was paid, the first or a later one, by whichever way: [key] is that one payment's own name. */
export async function giveMonth(env, { sub, customer, userId: said, via, key, start, end, order, cents, payment, test }) {
  const known = await env.DB.prepare(`SELECT user_id FROM subscriptions WHERE id = ?`).bind(sub).first();
  const userId = known?.user_id ?? said;
  const user = userId && await env.DB.prepare(`SELECT id, premium_until FROM users WHERE id = ? AND deleted = 0`).bind(userId).first();
  if (!user) return 'no such person';
  const t = now(env), long = end - start;
  // Goes on top of what they have, so weeks paid with credits aren't lost. The
  // first month has some days more: a card that needs a second try later
  // doesn't end it on the day.
  const until = Math.max(t, user.premium_until) + long + (known ? 0 : SHOP.graceDays * DAY);
  const did = await once(env, `month:${key}`, [
    env.DB.prepare(
      `INSERT INTO subscriptions (id, user_id, customer, status, paid_until, created_at, updated_at, test, via) VALUES (?1, ?2, ?3, 'on', ?4, ?5, ?5, ?6, ?7)
         ON CONFLICT (id) DO UPDATE SET paid_until = MAX(paid_until, excluded.paid_until), updated_at = excluded.updated_at`,
    ).bind(sub, user.id, customer, end, t, via === 'card' ? test : 0, via),
    env.DB.prepare(`UPDATE users SET premium_until = ? WHERE id = ?`).bind(until, user.id),
    env.DB.prepare(`INSERT INTO memberships (id, user_id, how, days, created_at, ends_at) VALUES (?, ?, 'paid', ?, ?, ?)`).bind(newId('mb_'), user.id, Math.round(long / DAY), t, until),
    known ? env.DB.prepare(`INSERT INTO orders (id, user_id, item, cents, status, test, checkout, created_at, paid_at, payment, via) VALUES (?, ?, 'member', ?, 'paid', ?, ?, ?, ?, ?, ?)`)
      .bind(newId('or_'), user.id, cents, test, via === 'card' ? key : null, t, t, payment, via)
      : order && env.DB.prepare(`UPDATE orders SET status = 'paid', paid_at = ?, payment = ? WHERE id = ? AND user_id = ? AND status = 'open'`).bind(t, payment, order, user.id),
  ]);
  if (did && !known) await runAll(env, [notice(env, { to: user.id, key: 'member', kind: 'bought', body: '' })]);
  return did ? 'month' : 'again';
}

/**
 * Money that went back, by a refund or because the card's owner said no: what
 * it bought goes as well, as far as it is still there. [part] is how much of
 * the price went back in all, up to 1: half the money takes half of it.
 */
export async function takeBack(env, charge, part = 1) {
  if (!(part > 0)) return 'nothing';
  const all = part >= 1;
  const payment = idOf(charge.payment_intent);
  const t = now(env);
  const o = payment && await env.DB.prepare(`SELECT * FROM orders WHERE payment = ? AND status = 'paid'`).bind(payment).first();
  if (o) {
    // Stripe says how much in all, not how much more. What was taken before
    // counts, asked inside the batch, whichever message comes first.
    const back = all ? o.cents : Math.min(o.cents, Math.round(o.cents * part));
    return (await once(env, all ? `back:${o.id}` : `back:${o.id}:${back}`, [
      env.DB.prepare(
        `INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
           SELECT ?1, u.id, -MIN(u.credits, o.credits * CAST(?2 AS INTEGER) / o.cents - o.credits * o.back_cents / o.cents), 'refund', ?3, ?4, ?5
             FROM orders o JOIN users u ON u.id = o.user_id WHERE o.id = ?6 AND o.status = 'paid' AND o.back_cents < ?2`,
      ).bind(newId('l_'), back, dayOf(t), t, all ? o.id : `${o.id}:${back}`, o.id),
      // A gift's days go from whoever has them, as far as they still have them.
      o.item === 'gift' && !o.credits && o.for_user && env.DB.prepare(
        `UPDATE users SET premium_until = MAX(?1, premium_until - (SELECT CAST(?2 AS INTEGER) * MAX(0, CAST(?3 AS INTEGER) - back_cents) / MAX(1, cents) FROM orders WHERE id = ?4)) WHERE id = ?5 AND premium_until > ?1`,
      ).bind(t, RULES.member.monthDays * DAY, back, o.id, o.for_user),
      gone(env, o.id, back, all, t),
    ])) ? 'taken back' : 'again';
  }
  const sub = charge.customer && await env.DB.prepare(`SELECT * FROM subscriptions WHERE customer = ? ORDER BY paid_until DESC LIMIT 1`).bind(idOf(charge.customer)).first();
  if (!sub) return 'nothing of ours';
  const m = await env.DB.prepare(`SELECT id, cents FROM orders WHERE user_id = ? AND item = 'member' AND status = 'paid' ORDER BY paid_at DESC LIMIT 1`).bind(sub.user_id).first();
  if (!m && !all) return 'nothing of ours';
  const back = m && (all ? m.cents : Math.min(m.cents, Math.round(m.cents * part)));
  return monthBack(env, charge.id, sub.user_id, m, back, all);
}

/** The same for a month from Google Play, where every month is an order with a name of its own. */
export async function takeBackMonth(env, id) {
  const m = await env.DB.prepare(`SELECT id, user_id, cents FROM orders WHERE id = ? AND item = 'member' AND status = 'paid'`).bind(id).first();
  return m ? monthBack(env, id, m.user_id, m, m.cents, true) : 'nothing of ours';
}

async function monthBack(env, key, userId, m, back, all) {
  const t = now(env), days = (31 + SHOP.graceDays) * DAY;
  // The month that was paid goes, or its share, not weeks they have from credits.
  return (await once(env, all ? `back:${key}` : `back:${key}:${back}`, [
    m ? env.DB.prepare(
      `UPDATE users SET premium_until = MAX(?1, premium_until - (SELECT CAST(?2 AS INTEGER) * MAX(0, CAST(?3 AS INTEGER) - back_cents) / MAX(1, cents) FROM orders WHERE id = ?4)) WHERE id = ?5 AND premium_until > ?1`,
    ).bind(t, days, back, m.id, userId)
      : env.DB.prepare(`UPDATE users SET premium_until = MAX(?1, premium_until - ?2) WHERE id = ?3 AND premium_until > ?1`).bind(t, days, userId),
    all && env.DB.prepare(`INSERT INTO memberships (id, user_id, how, days, created_at, ends_at) SELECT ?1, id, 'ended', 0, ?2, premium_until FROM users WHERE id = ?3`).bind(newId('mb_'), t, userId),
    m && gone(env, m.id, back, all, t),
  ])) ? 'taken back' : 'again';
}

/** Writes down that [back] cents of an order went back, never less than before. */
const gone = (env, id, back, all, t) => env.DB.prepare(
  `UPDATE orders SET back_cents = MAX(back_cents, CAST(?1 AS INTEGER)), status = CASE WHEN ?2 THEN 'refunded' ELSE status END, refunded_at = ?3 WHERE id = ?4`,
).bind(back, all ? 1 : 0, t, id);

/** A month that couldn't be paid. Stripe tries again for some days; the member hears of it once, in time to change the card. */
async function cardFailed(env, v) {
  const about = v.parent?.subscription_details ?? v.subscription_details ?? {};
  const sub = idOf(about.subscription ?? v.subscription);
  const known = sub && await env.DB.prepare(`SELECT user_id FROM subscriptions WHERE id = ? AND status != 'ended'`).bind(sub).first();
  // The first month's card is on Stripe's page, and so is what went wrong with it.
  if (!known) return 'no membership yet';
  return (await once(env, `failed:${v.id}`, [notice(env, { to: known.user_id, key: 'card', kind: 'card' })])) ? 'told' : 'again';
}

/** A bank says that a card may be stolen, usually days before it takes the money back. The owner hears whose payment it was. */
async function maybeStolen(env, w) {
  let payment = idOf(w.payment_intent), who = payment && await env.DB.prepare(`SELECT user_id FROM orders WHERE payment = ?`).bind(payment).first();
  if (!who && w.charge) {
    const c = await stripe(env, 'GET', `/v1/charges/${encodeURIComponent(idOf(w.charge))}`, { gone: true });
    payment = idOf(c?.payment_intent);
    who = (payment && await env.DB.prepare(`SELECT user_id FROM orders WHERE payment = ?`).bind(payment).first())
      || (c?.customer && await env.DB.prepare(`SELECT user_id FROM subscriptions WHERE customer = ? LIMIT 1`).bind(idOf(c.customer)).first());
  }
  if (!who) return 'nothing of ours';
  const owner = await env.DB.prepare(`SELECT id FROM users WHERE owner = 1`).first();
  return (await once(env, `fraud:${w.id}`, [notice(env, { to: owner?.id, key: `fraud:${w.id}`, kind: 'fraud', actor: who.user_id })])) ? 'told' : 'again';
}

/** POST /v1/stripe */
export async function hook(request, env) {
  if (!env.STRIPE_WEBHOOK_SECRET || !env.STRIPE_KEY) fail(404, 'not_found');
  const text = await request.text();
  if (text.length > 1_000_000 || !(await signed(env, request.headers.get('stripe-signature'), text))) fail(400, 'bad_signature');
  const e = JSON.parse(text);
  const x = e.data?.object ?? {};
  // Test money never buys anything where the real keys are, nor the other way round.
  if (!!e.livemode === testing(env)) return json({ ok: true, did: 'the other mode' });
  let did = 'nothing';
  if (['checkout.session.completed', 'checkout.session.async_payment_succeeded'].includes(e.type)) {
    if (x.mode === 'payment' && x.payment_status === 'paid') did = await giveCredits(env, x);
  } else if (e.type === 'invoice.paid') {
    did = await monthPaid(env, x);
  } else if (['customer.subscription.updated', 'customer.subscription.deleted'].includes(e.type)) {
    // These come in any order, so what holds is asked for. An ended one never comes back to life.
    did = stateOf(e.type.endsWith('deleted') ? null : await stripe(env, 'GET', `/v1/subscriptions/${encodeURIComponent(x.id)}`, { gone: true }));
    await env.DB.prepare(`UPDATE subscriptions SET status = ?, updated_at = ? WHERE id = ? AND status != 'ended'`).bind(did, now(env), x.id).run();
  } else if (e.type === 'charge.refunded') {
    did = await takeBack(env, x, x.refunded === true ? 1 : x.amount_refunded / x.amount || 0);
  } else if (e.type === 'charge.dispute.created') {
    const charge = x.charge && await stripe(env, 'GET', `/v1/charges/${encodeURIComponent(idOf(x.charge))}`, { gone: true });
    if (charge) did = await takeBack(env, charge);
  } else if (e.type === 'invoice.payment_failed') {
    did = await cardFailed(env, x);
  } else if (e.type === 'radar.early_fraud_warning.created') {
    did = await maybeStolen(env, x);
  }
  return json({ ok: true, did });
}

/** What came in, for the owner. */
export async function takings(env) {
  const month = new Date(now(env)).toISOString().slice(0, 7);
  const from = Date.parse(`${month}-01T00:00:00Z`);
  const r = await env.DB.prepare(
    `SELECT COALESCE(SUM(CASE WHEN paid_at >= ?1 THEN cents - back_cents END), 0) month, COALESCE(SUM(cents - back_cents), 0) total, COUNT(*) n FROM orders WHERE status = 'paid' AND test = 0`,
  ).bind(from).first();
  return { monthCents: r.month, totalCents: r.total, sales: r.n };
}
