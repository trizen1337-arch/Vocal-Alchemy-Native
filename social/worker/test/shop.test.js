import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { world } from './harness.js';
import { wrongCounts } from './counts.js';

const DAY = 86400_000;
const SECRET = 'whsec_test_of_our_own';
const credits = (w, u) => w.sql(`SELECT credits c FROM users WHERE id = ?`, u.id).c;
const fine = (w) => assert.deepEqual(wrongCounts(w.env.DB.db), []);

/** Deivox with a shop, and a stand-in for Stripe that remembers what it was asked. */
async function shop(vars = {}) {
  const asked = [];
  const subs = new Map();
  const answers = { down: false };
  const w = world({
    PAYMENTS_ENABLED: 'true', SELLER_NAME: 'Test Seller', SITE_URL: 'https://deivox.win', STRIPE_KEY: 'sk_live_ours', STRIPE_WEBHOOK_SECRET: SECRET,
    STRIPE_FETCH: async (url, init) => {
      if (answers.down) return new Response('{}', { status: 500 });
      const path = url.replace('https://api.stripe.com', '');
      const form = init.body ? Object.fromEntries(new URLSearchParams(init.body)) : null;
      asked.push({ method: init.method, path, form, headers: init.headers });
      const [, id] = /subscriptions\/(.+)$/.exec(path) || [];
      if (id) {
        const s = subs.get(id);
        if (!s) return new Response('{"error":{}}', { status: 404 });
        if (init.method === 'DELETE') s.status = 'canceled';
        if (form?.cancel_at_period_end) s.cancel_at_period_end = form.cancel_at_period_end === 'true';
        return Response.json(s);
      }
      if (path.startsWith('/v1/charges/')) return Response.json(answers.charge);
      return Response.json({ id: `cs_${asked.length}`, url: `https://checkout.stripe.com/c/${asked.length}` });
    },
    ...vars,
  });
  const boss = await w.user('boss');
  w.lockOwner();
  const a = await w.user('artist');
  let n = 0;
  const say = (type, object, { secret = SECRET, at = Math.floor(w.now() / 1000), livemode = true, id = `evt_${++n}`, twist = (x) => x } = {}) => {
    const text = JSON.stringify({ id, type, livemode, data: { object } });
    const sig = createHmac('sha256', secret).update(`${at}.${text}`).digest('hex');
    return w.call('POST', '/v1/stripe', { bytes: new TextEncoder().encode(twist(text)), headers: { 'stripe-signature': `t=${at},v1=${'0'.repeat(64)},v1=${sig},v0=nope` } });
  };
  const buy = async (u, item) => {
    const r = await w.post('/v1/shop/checkout', u, { item, ageOk: true });
    assert.equal(r.status, 201, JSON.stringify(r.body));
    return { order: r.body.order, form: asked.at(-1).form };
  };
  const paidFor = (order, cents, more = {}) => ({ id: `cs_${order}`, mode: 'payment', payment_status: 'paid', client_reference_id: order, amount_total: cents, currency: 'usd', payment_intent: `pi_${order}`, ...more });
  const invoice = (sub, form, k = 0, more = {}) => {
    const start = Math.floor(w.now() / 1000);
    subs.set(sub, subs.get(sub) ?? { id: sub, status: 'active', cancel_at_period_end: false });
    return {
      id: `in_${sub}_${k}`, customer: `cus_${sub}`, amount_paid: 399, status: 'paid',
      parent: { subscription_details: { subscription: sub, metadata: { user: form['subscription_data[metadata][user]'], order: form['subscription_data[metadata][order]'] } } },
      lines: { data: [{ period: { start, end: start + 30 * 86400 } }] }, ...more,
    };
  };
  return { w, boss, a, asked, answers, subs, say, buy, paidFor, invoice };
}

test('the shop is shut until everything is in place, and with test keys it is open to the owner alone', async () => {
  const { w, boss, a } = await shop();
  const open = async (u) => (await w.get('/v1/shop', u)).body.open;
  assert.equal(await open(a), true);
  for (const [k, v] of [['PAYMENTS_ENABLED', ''], ['SELLER_NAME', ''], ['SITE_URL', 'http://site.test'], ['STRIPE_KEY', ''], ['STRIPE_WEBHOOK_SECRET', ''], ['TAKEDOWN_CONTACT', 'nobody']]) {
    const was = w.env[k];
    w.env[k] = v;
    assert.equal(await open(a), false, k);
    assert.equal((await w.post('/v1/shop/checkout', a, { item: 'member', ageOk: true })).body.error, 'payments_disabled', k);
    w.env[k] = was;
  }
  w.env.DB.db.exec(`UPDATE users SET totp_on = 0 WHERE owner = 1`);
  assert.equal(await open(a), true, 'the shop does without two-step');
  w.env.DB.db.exec(`UPDATE users SET password_hash = NULL WHERE owner = 1`);
  assert.equal(await open(a), false, 'password');
  w.lockOwner();
  w.env.STRIPE_KEY = 'sk_test_ours';
  w.env.PAYMENTS_ENABLED = '';
  assert.deepEqual([await open(a), await open(boss)], [false, true]);
  assert.equal((await w.get('/v1/shop', boss)).body.test, true);
  assert.equal((await w.get('/v1/shop')).status, 401);
});

test('paying from the app leads back into it, and into no other', async () => {
  const { w, a, asked } = await shop();
  const go = async (app) => { const r = await w.post('/v1/shop/checkout', a, { item: 'credits_200', ageOk: true, app }); return { order: r.body.order, form: asked.at(-1).form }; };
  const read = async (path) => { const r = await w.get(path); return { ...r, text: typeof r.body === 'object' && r.body.byteLength !== undefined ? new TextDecoder().decode(r.body) : JSON.stringify(r.body) }; };
  const { order, form } = await go('com.deivox');
  const there = new URL(form.success_url), left = new URL(form.cancel_url);
  assert.equal(there.pathname, `/paid/${order}`);
  const { status, headers, text } = await read(there.pathname + there.search);
  assert.equal(status, 200);
  assert.ok(text.includes(`href="intent://paid/${order}#Intent;scheme=deivox;package=com.deivox;end"`), text);
  assert.equal(headers.get('cache-control'), 'no-store');
  assert.match((await read(left.pathname + left.search)).text, /Nothing was charged/);
  // Another app's name is as good as none: it's the website then.
  assert.equal((await go('com.other.app')).form.success_url.startsWith('https://deivox.win/shop?done='), true);
  for (const bad of [`/paid/${order}?app=com.other.app`, `/paid/${order}`, '/paid/x%22onload?app=com.deivox']) assert.equal((await read(bad)).status, 404, bad);
});

test('credits: an order, a page to pay on, and the credits only when Stripe says so, once', async () => {
  const { w, a, say, buy, paidFor, asked } = await shop();
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'credits_200' })).body.error, 'age');
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'credits_9', ageOk: true })).body.error, 'bad_product');
  const { order, form } = await buy(a, 'credits_200');
  assert.deepEqual([form.mode, form['line_items[0][price_data][unit_amount]'], form.client_reference_id, form.success_url], ['payment', '199', order, `https://deivox.win/shop?done=${order}`]);
  assert.equal(asked.at(-1).headers['idempotency-key'], order);
  assert.equal(credits(w, a), 0);
  assert.equal((await w.get(`/v1/shop/orders/${order}`, a)).body.order.paid, false);
  const x = paidFor(order, 199);
  // Whoever isn't Stripe gets nothing.
  assert.equal((await say('checkout.session.completed', x, { secret: 'whsec_other' })).body.error, 'bad_signature');
  assert.equal((await say('checkout.session.completed', x, { at: Math.floor(w.now() / 1000) - 400 })).body.error, 'bad_signature');
  assert.equal((await say('checkout.session.completed', x, { twist: (t) => t.replace('199', '1') })).body.error, 'bad_signature');
  assert.equal((await w.call('POST', '/v1/stripe', { json: { type: 'checkout.session.completed' } })).body.error, 'bad_signature');
  assert.equal((await say('checkout.session.completed', x, { livemode: false })).body.did, 'the other mode');
  assert.equal((await say('checkout.session.completed', { ...x, payment_status: 'unpaid' })).body.did, 'nothing');
  assert.equal((await say('checkout.session.completed', { ...x, amount_total: 1 })).body.did, 'another amount');
  assert.equal(credits(w, a), 0);
  // Stripe says it many times over, at once.
  w.env.DB.far = true;
  const r = await Promise.all([1, 2, 3, 4].map(() => say('checkout.session.completed', x)));
  w.env.DB.far = false;
  assert.deepEqual(r.map((q) => q.body.did).sort(), ['again', 'again', 'again', 'credits']);
  assert.equal((await say('checkout.session.async_payment_succeeded', x)).body.did, 'again');
  assert.equal(credits(w, a), 200);
  assert.equal((await w.get(`/v1/shop/orders/${order}`, a)).body.order.paid, true);
  assert.deepEqual((await w.get('/v1/activity', a)).body.items.map((n) => [n.kind, n.body]), [['bought', '200']]);
  assert.deepEqual((await w.get('/v1/shop', a)).body.orders.map((o) => [o.item, o.cents, o.refunded]), [['credits_200', 199, false]]);
  const b = await w.user('other');
  assert.equal((await w.get(`/v1/shop/orders/${order}`, b)).status, 404);
  fine(w);
});

test('money that goes back takes back what is left of the credits, once', async () => {
  const { w, a, say, buy, paidFor, answers } = await shop();
  const one = await buy(a, 'credits_200');
  await say('checkout.session.completed', paidFor(one.order, 199));
  await w.post('/v1/membership', a, { with: 'credits' });
  assert.equal(credits(w, a), 80);
  assert.equal((await say('charge.refunded', { id: 'ch_1', payment_intent: `pi_${one.order}`, refunded: false })).body.did, 'nothing', 'a part of it');
  assert.equal((await say('charge.refunded', { id: 'ch_1', payment_intent: `pi_${one.order}`, refunded: true })).body.did, 'taken back');
  assert.equal(credits(w, a), 0);
  const two = await buy(a, 'credits_550');
  await say('checkout.session.completed', paidFor(two.order, 499));
  assert.equal((await say('charge.refunded', { id: 'ch_1', payment_intent: `pi_${one.order}`, refunded: true })).body.did, 'nothing of ours');
  assert.equal(credits(w, a), 550);
  answers.charge = { id: 'ch_2', payment_intent: `pi_${two.order}` };
  assert.equal((await say('charge.dispute.created', { id: 'dp_1', charge: 'ch_2' })).body.did, 'taken back');
  assert.equal(credits(w, a), 0);
  // The word that it was paid, late and after the refund, brings nothing.
  await say('checkout.session.completed', paidFor(two.order, 499));
  assert.equal(credits(w, a), 0);
  fine(w);
});

test('a part of the money takes a matching part, however it is told', async () => {
  const { w, boss, a, say, buy, paidFor, invoice, answers } = await shop();
  const { order } = await buy(a, 'credits_200');
  await say('checkout.session.completed', paidFor(order, 217, { amount_subtotal: 199 }));
  assert.equal(credits(w, a), 200, 'with sales tax on top');
  const part = (cents, more = {}) => say('charge.refunded', { id: 'ch_1', payment_intent: `pi_${order}`, amount: 217, amount_refunded: cents, refunded: cents === 217, ...more });
  assert.equal((await part(108)).body.did, 'taken back');
  assert.equal(credits(w, a), 101);
  assert.equal((await part(108)).body.did, 'again');
  await part(163);
  assert.equal(credits(w, a), 51);
  // An older message that comes late takes nothing more.
  await part(50);
  assert.equal(credits(w, a), 51);
  assert.deepEqual((({ refunded, back }) => [refunded, back])((await w.get('/v1/shop', a)).body.orders[0]), [false, 149]);
  await part(217);
  assert.equal(credits(w, a), 0);
  assert.equal((await w.get('/v1/shop', a)).body.orders[0].refunded, true);
  // Half a month's money, half a month.
  const { form } = await buy(a, 'member');
  await say('invoice.paid', invoice('sub_1', form));
  const until = () => w.sql(`SELECT premium_until u FROM users WHERE id = ?`, a.id).u;
  const was = until();
  const month = { id: 'ch_2', payment_intent: 'pi_m', customer: 'cus_sub_1', amount: 399 };
  await say('charge.refunded', { ...month, amount_refunded: 200, refunded: false });
  assert.ok(Math.abs(was - until() - 17 * DAY) < DAY / 5);
  await say('charge.refunded', { ...month, amount_refunded: 399, refunded: true });
  assert.equal(until(), w.now());
  // A card that fails is told once, to who pays; a stolen one to the owner.
  const bad = invoice('sub_1', form, 1);
  assert.deepEqual([(await say('invoice.payment_failed', bad)).body.did, (await say('invoice.payment_failed', bad)).body.did], ['told', 'again']);
  assert.equal((await say('invoice.payment_failed', invoice('sub_9', form))).body.did, 'no membership yet');
  const kinds = async (u) => (await w.get('/v1/activity', u)).body.items.map((x) => x.kind);
  assert.equal((await kinds(a)).filter((k) => k === 'card').length, 1);
  answers.charge = { id: 'ch_2', payment_intent: 'pi_m', customer: 'cus_sub_1' };
  assert.equal((await say('radar.early_fraud_warning.created', { id: 'issfr_1', charge: 'ch_2', payment_intent: null })).body.did, 'told');
  assert.equal((await say('radar.early_fraud_warning.created', { id: 'issfr_2', charge: 'ch_1', payment_intent: `pi_${order}` })).body.did, 'told');
  assert.equal((await kinds(boss)).filter((k) => k === 'fraud').length, 2);
  answers.charge = { id: 'ch_x', payment_intent: 'pi_else', customer: null };
  assert.equal((await say('radar.early_fraud_warning.created', { id: 'issfr_3', charge: 'ch_x' })).body.did, 'nothing of ours');
  fine(w);
});

test('the shop sells in its own name, and still opens the page where Stripe doesn’t know that setting', async () => {
  const { w, a, buy, asked } = await shop();
  assert.equal((await buy(a, 'credits_200')).form['managed_payments[enabled]'], 'false');
  const was = w.env.STRIPE_FETCH;
  w.env.STRIPE_FETCH = async (url, init) => (/managed_payments/.test(init.body || '') ? Response.json({ error: { code: 'parameter_unknown', param: 'managed_payments' } }, { status: 400 }) : was(url, init));
  const { order, form } = await buy(a, 'credits_200');
  assert.equal(form['managed_payments[enabled]'], undefined);
  assert.equal(asked.at(-1).headers['idempotency-key'], `${order}:plain`);
});

test('membership: the first month, renewing, stopping, starting again, and weeks from credits on top', async () => {
  const { w, boss, a, say, buy, invoice, asked, subs } = await shop();
  await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 10 });
  const { order, form } = await buy(a, 'member');
  assert.deepEqual([form.mode, form['line_items[0][price_data][unit_amount]'], form['line_items[0][price_data][recurring][interval]']], ['subscription', '399', 'month']);
  const until = async () => (await w.get('/v1/me', a)).body.user.memberUntil;
  const first = invoice('sub_1', form);
  const r = [await say('invoice.paid', first), await say('invoice.paid', first)];
  assert.deepEqual(r.map((x) => x.body.did), ['month', 'again']);
  assert.equal(await until(), w.now() + (10 + 30 + 3) * DAY);
  assert.equal((await w.get('/v1/membership', a)).body.membership.how, 'paid');
  assert.equal((await w.get(`/v1/shop/orders/${order}`, a)).body.order.paid, true);
  assert.deepEqual((await w.get('/v1/shop', a)).body.renews, { on: true, until: Math.floor(w.now() / 1000) * 1000 + 30 * DAY, via: 'card' });
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'member', ageOk: true })).body.error, 'already_renews');
  const was = await until();
  w.advance(30 * DAY);
  assert.equal((await say('invoice.paid', invoice('sub_1', form, 1))).body.did, 'month');
  assert.equal(await until(), was + 30 * DAY);
  assert.equal((await w.get('/v1/shop', a)).body.orders.length, 2);
  // Stops with one tap, and can be taken back.
  assert.equal((await w.del('/v1/shop/renewal', a)).body.renews.on, false);
  assert.deepEqual([asked.at(-1).path, asked.at(-1).form], ['/v1/subscriptions/sub_1', { cancel_at_period_end: 'true' }]);
  assert.equal((await w.get('/v1/shop', a)).body.renews.on, false);
  assert.equal((await w.put('/v1/shop/renewal', a)).body.renews.on, true);
  // What Stripe says about it comes in any order; what holds is asked for.
  subs.get('sub_1').cancel_at_period_end = true;
  await say('customer.subscription.updated', { id: 'sub_1', status: 'active', cancel_at_period_end: false });
  assert.equal((await w.get('/v1/shop', a)).body.renews.on, false);
  subs.get('sub_1').status = 'canceled';
  await say('customer.subscription.deleted', { id: 'sub_1' });
  await say('customer.subscription.updated', { id: 'sub_1', status: 'active' });
  assert.equal((await w.get('/v1/shop', a)).body.renews, null);
  assert.equal((await w.del('/v1/shop/renewal', a)).body.error, 'no_subscription');
  assert.ok((await until()) > w.now(), 'what is paid stays');
  // A new one keeps the same customer; a refund takes that month away.
  const next = await buy(a, 'member');
  assert.equal(next.form.customer, 'cus_sub_1');
  const before = await until();
  await say('invoice.paid', invoice('sub_2', next.form, 0, { customer: 'cus_sub_1' }));
  assert.equal(await until(), before + 33 * DAY);
  assert.equal((await say('charge.refunded', { id: 'ch_9', customer: 'cus_sub_1', refunded: true })).body.did, 'taken back');
  assert.equal(await until(), before - DAY);
  fine(w);
});

test('nobody goes on paying for a deleted account, and an outage at Stripe stops the deleting', async () => {
  const { w, a, say, buy, invoice, answers, subs } = await shop();
  const { form } = await buy(a, 'member');
  await say('invoice.paid', invoice('sub_1', form));
  answers.down = true;
  assert.equal((await w.del('/v1/me', a)).body.error, 'pay_away');
  assert.equal((await w.get('/v1/me', a)).status, 200);
  answers.down = false;
  assert.equal((await w.del('/v1/me', a)).status, 200);
  assert.equal(subs.get('sub_1').status, 'canceled');
  assert.equal(w.sql(`SELECT COUNT(*) n FROM subscriptions`).n, 0);
  assert.equal((await say('invoice.paid', invoice('sub_1', form, 1))).body.did, 'no such person');
});

test('a closed account isn’t charged again, paying twice in two windows stops with one tap, and trying it out stays apart', async () => {
  const { w, boss, a, say, buy, invoice, subs, answers, asked } = await shop();
  const [one, two] = [await buy(a, 'member'), await buy(a, 'member')];
  await say('invoice.paid', invoice('sub_1', one.form));
  await say('invoice.paid', invoice('sub_2', two.form));
  assert.equal((await w.del('/v1/shop/renewal', a)).body.renews.on, false);
  assert.deepEqual([...subs.values()].map((s) => s.cancel_at_period_end), [true, true]);
  assert.equal((await w.put('/v1/shop/renewal', a)).body.renews.on, true);
  answers.down = true;
  assert.equal((await w.post('/v1/admin/actions', boss, { action: 'ban', targetType: 'user', targetId: a.id })).status, 200);
  await w.get('/v1/pulse', boss);
  assert.equal(subs.get('sub_1').status, 'active');
  answers.down = false;
  w.advance(4 * 60_000);
  await w.get('/v1/pulse', boss);
  assert.deepEqual([...subs.values()].map((s) => s.status), ['canceled', 'canceled']);
  // The owner tried it with test money first; the real keys know nothing of that customer.
  w.env.STRIPE_KEY = 'sk_test_ours';
  const t = await buy(boss, 'member');
  await say('invoice.paid', invoice('sub_t', t.form), { livemode: false });
  assert.equal((await w.get('/v1/shop', boss)).body.renews.on, true);
  w.env.STRIPE_KEY = 'sk_live_ours';
  assert.equal((await w.get('/v1/shop', boss)).body.renews, null);
  await buy(boss, 'member');
  assert.equal(asked.at(-1).form.customer, undefined);
  assert.equal((await w.get('/v1/admin/stats', boss)).body.takings.sales, 2, 'test money is no money');
});

test('another shop on the same Stripe account: its payments, refunds and disputes are none of ours', async () => {
  const { w, a, say, buy, invoice, answers } = await shop();
  const { form } = await buy(a, 'member');
  await say('invoice.paid', invoice('sub_1', form));
  const before = JSON.stringify([(await w.get('/v1/me', a)).body.user, w.sql(`SELECT COUNT(*) n, SUM(status = 'paid') p FROM orders`)]);
  const theirs = { id: 'cs_live_game', mode: 'payment', payment_status: 'paid', client_reference_id: 'web:42:abc', metadata: { order: 'web:42:abc' }, amount_total: 499, currency: 'usd', payment_intent: 'pi_game' };
  const charge = { id: 'ch_game', payment_intent: 'pi_game', customer: null, metadata: { order: 'web:42:abc' }, refunded: true };
  answers.charge = charge;
  const r = [await say('checkout.session.completed', theirs), await say('charge.refunded', charge), await say('charge.dispute.created', { id: 'dp_game', charge: 'ch_game' }), await say('charge.dispute.closed', { id: 'dp_game', charge: 'ch_game' })];
  assert.deepEqual(r.map((x) => [x.status, x.body.did]), [[200, 'no such order'], [200, 'nothing of ours'], [200, 'nothing of ours'], [200, 'nothing']]);
  assert.equal(JSON.stringify([(await w.get('/v1/me', a)).body.user, w.sql(`SELECT COUNT(*) n, SUM(status = 'paid') p FROM orders`)]), before);
});

test('what the shop takes in is for the owner to see, and the pages say what holds', async () => {
  const { w, boss, a, say, buy, paidFor } = await shop();
  const { order } = await buy(a, 'credits_1200');
  await say('checkout.session.completed', paidFor(order, 999));
  assert.deepEqual((await w.get('/v1/admin/stats', boss)).body.takings, { monthCents: 999, totalCents: 999, sales: 1 });
  await w.post('/v1/admin/roles', boss, { handle: 'artist', role: 'admin' });
  const s = (await w.get('/v1/admin/stats', a)).body;
  assert.deepEqual([s.rank, s.takings, s.shop, s.payments], [2, undefined, undefined, true]);
  const page = new TextDecoder().decode((await w.get('/terms')).body);
  for (const x of ['$3.99', '1,200 credits: $9.99', 'Test Seller', 'takedown@example.com', '72 hours', '60 credits: $0.99', 'takes 60 credits']) assert.ok(page.includes(x), x);
  assert.match(new TextDecoder().decode((await w.get('/privacy')).body), /Your card number never reaches Deivox/);
  for (let i = 0; i < 9; i++) await buy(a, 'credits_200');
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'credits_200', ageOk: true })).body.error, 'slow_down');
});

test('a member is one wherever people see them, and no longer than it lasts', async () => {
  const { w, boss, a } = await shop();
  const id = await w.track(a);
  const seen = async () => [(await w.get(`/v1/tracks/${id}`, boss)).body.track.artist.member, (await w.get('/v1/users/artist', boss)).body.user.premium];
  assert.deepEqual(await seen(), [false, false]);
  await w.post('/v1/admin/membership', boss, { handle: 'artist', days: 7 });
  assert.deepEqual(await seen(), [true, true]);
  w.advance(8 * DAY);
  assert.deepEqual(await seen(), [false, false]);
});

test('a month for somebody else: paid once, no renewal, theirs at once, and gone again with a refund', async () => {
  const { w, a, say, buy, paidFor, asked } = await shop();
  const b = await w.user('friend');
  const until = (u) => w.sql(`SELECT premium_until p FROM users WHERE id = ?`, u.id).p;
  assert.deepEqual((await w.get('/v1/gift/friend', a)).body.card, { cents: 399, days: 30 });
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'gift', ageOk: true, to: 'artist' })).body.error, 'yourself');
  assert.equal((await w.post('/v1/shop/checkout', a, { item: 'gift', ageOk: true, to: 'nobody_here' })).status, 404);
  const r = await w.post('/v1/shop/checkout', a, { item: 'gift', ageOk: true, to: 'friend' });
  const form = asked.at(-1).form, x = paidFor(r.body.order, 399);
  assert.deepEqual([form.mode, form['line_items[0][price_data][product_data][name]'], form['line_items[0][price_data][recurring][interval]'], form.cancel_url], ['payment', 'A month of Deivox membership for @friend', undefined, 'https://deivox.win/u/friend']);
  assert.equal(until(b), 0);
  assert.deepEqual([(await say('checkout.session.completed', x)).body.did, (await say('checkout.session.completed', x)).body.did], ['gift', 'again']);
  assert.deepEqual([until(b), until(a)], [w.now() + 30 * DAY, 0]);
  assert.deepEqual((await w.get(`/v1/shop/orders/${r.body.order}`, a)).body.order, { id: r.body.order, item: 'gift', credits: 0, paid: true, to: 'friend' });
  assert.equal((await w.get('/v1/shop', a)).body.orders[0].to, 'friend');
  assert.deepEqual((await w.get('/v1/activity?feedback=1', b)).body.items.map((n) => [n.kind, n.who.handle]), [['gifted', 'artist']]);
  assert.deepEqual((await w.get('/v1/activity?feedback=1', a)).body.items.map((n) => [n.kind, n.who.handle]), [['gift_sent', 'friend']]);
  // Weeks they have themselves stay theirs.
  w.env.DB.db.exec(`UPDATE users SET premium_until = premium_until + ${7 * DAY} WHERE handle = 'friend'`);
  await say('charge.refunded', { id: 'ch_g', payment_intent: x.payment_intent, refunded: true, amount: 399, amount_refunded: 399 });
  assert.equal(until(b), w.now() + 7 * DAY);
  // Gone before the money came: the one who paid gets its worth in credits.
  const c = await w.user('leaver');
  const s = await w.post('/v1/shop/checkout', a, { item: 'gift', ageOk: true, to: 'leaver', quiet: true });
  w.env.DB.db.exec(`UPDATE users SET deleted = 1, banned = 1 WHERE id = '${c.id}'`);
  assert.equal((await say('checkout.session.completed', paidFor(s.body.order, 399))).body.did, 'credits');
  assert.equal(credits(w, a), 400);
  fine(w);
});
