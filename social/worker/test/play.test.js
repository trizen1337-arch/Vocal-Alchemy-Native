// Buying in the app from Google Play, against a Google that answers the way the
// real one is documented to.
import test from 'node:test';
import assert from 'node:assert/strict';
import { generateKeyPairSync, createVerify } from 'node:crypto';
import { world } from './harness.js';
import { lookAfter } from '../src/play.js';

const DAY = 86400_000, MONTH = 30 * DAY;
const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048, privateKeyEncoding: { type: 'pkcs8', format: 'pem' }, publicKeyEncoding: { type: 'spki', format: 'pem' } });
const KEY = JSON.stringify({ type: 'service_account', client_email: 'deivox@play.iam.gserviceaccount.com', private_key: privateKey });

async function play(vars = {}) {
  const things = new Map(), subs = new Map(), asked = [], voided = [], answers = {};
  let passes = 0;
  const w = world({
    PAYMENTS_ENABLED: 'true', TAKEDOWN_CONTACT: 'mail@site.test', PLAY_SERVICE_ACCOUNT: KEY,
    PLAY_FETCH: async (url, init) => {
      if (url === 'https://oauth2.googleapis.com/token') {
        const jwt = new URLSearchParams(init.body).get('assertion'), [h, c, s] = jwt.split('.');
        assert.ok(createVerify('RSA-SHA256').update(`${h}.${c}`).verify(publicKey, Buffer.from(s, 'base64url')), 'signed with the owner’s key');
        const said = JSON.parse(Buffer.from(c, 'base64url'));
        assert.deepEqual([said.iss, said.aud, said.scope, said.exp - said.iat], ['deivox@play.iam.gserviceaccount.com', url, 'https://www.googleapis.com/auth/androidpublisher', 3600]);
        passes++;
        return Response.json({ access_token: `pass-${passes}`, expires_in: 3599 });
      }
      assert.match(init.headers.authorization, /^Bearer pass-\d+$/);
      const path = url.replace('https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.deivox/purchases/', '');
      assert.notEqual(path, url);
      asked.push(`${init.method} ${path}`);
      if (answers.down) return new Response('no', { status: 503 });
      let m;
      if ((m = /^productsv2\/tokens\/(.+)$/.exec(path))) return things.has(m[1]) ? Response.json(things.get(m[1])) : new Response('{}', { status: 400 });
      if ((m = /^subscriptionsv2\/tokens\/([^:]+)$/.exec(path))) return subs.has(m[1]) ? Response.json(subs.get(m[1])) : new Response('{}', { status: 404 });
      if ((m = /^products\/([^/]+)\/tokens\/(.+):consume$/.exec(path))) { if (answers.noConsume) return new Response('', { status: 500 }); const p = things.get(m[2]); assert.equal(p.productLineItem[0].productId, m[1]); p.productLineItem[0].productOfferDetails.consumptionState = 'CONSUMPTION_STATE_CONSUMED'; return new Response(''); }
      if ((m = /^subscriptions\/member\/tokens\/(.+):acknowledge$/.exec(path))) { subs.get(m[1]).acknowledgementState = 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED'; return new Response(''); }
      if ((m = /^subscriptionsv2\/tokens\/(.+):cancel$/.exec(path))) { asked.push(JSON.parse(init.body).cancellationContext.cancellationType); subs.get(m[1]).subscriptionState = 'SUBSCRIPTION_STATE_CANCELED'; return new Response(''); }
      if (path.startsWith('voidedpurchases?type=1&startTime=')) return Response.json({ voidedPurchases: voided.map((orderId) => ({ orderId })) });
      throw new Error(`nobody knows ${path}`);
    },
    ...vars,
  });
  const boss = await w.user('boss');
  w.lockOwner();
  const a = await w.user('artist'), b = await w.user('fan');
  let n = 0;
  const start = async (u, item, more = {}) => { const r = await w.post('/v1/play/orders', u, { item, ageOk: true, ...more }); assert.equal(r.status, 201, JSON.stringify(r.body)); return r.body; };
  const buys = (o, item, more = {}) => {
    const token = `bought-token-${++n}`;
    things.set(token, { orderId: `GPA.${n}`, purchaseStateContext: { purchaseState: 'PURCHASED' }, acknowledgementState: 'ACKNOWLEDGEMENT_STATE_PENDING', productLineItem: [{ productId: item, productOfferDetails: { quantity: 1, consumptionState: 'CONSUMPTION_STATE_YET_TO_BE_CONSUMED' } }], ...(o && { obfuscatedExternalAccountId: o.account, obfuscatedExternalProfileId: o.order }), ...more });
    return token;
  };
  const joins = (o, more = {}) => {
    const token = `member-token-${++n}`;
    subs.set(token, { subscriptionState: 'SUBSCRIPTION_STATE_ACTIVE', startTime: new Date(w.now()).toISOString(), acknowledgementState: 'ACKNOWLEDGEMENT_STATE_PENDING', lineItems: [{ productId: 'member', expiryTime: new Date(w.now() + MONTH).toISOString(), latestSuccessfulOrderId: `GPA.S${n}`, autoRenewingPlan: { autoRenewEnabled: true } }], ...(o && { externalAccountIdentifiers: { obfuscatedExternalAccountId: o.account, obfuscatedExternalProfileId: o.order } }), ...more });
    return token;
  };
  const renews = (token, k) => { const l = subs.get(token).lineItems[0]; l.expiryTime = new Date(Date.parse(l.expiryTime) + MONTH).toISOString(); l.latestSuccessfulOrderId = `${l.latestSuccessfulOrderId.split('..')[0]}..${k}`; };
  const tell = (u, token, sub = false) => w.post('/v1/play/purchases', u, { token, renews: sub });
  const me = async (u) => (await w.get('/v1/me', u)).body.user;
  return { w, boss, a, b, things, subs, asked, voided, answers, start, buys, joins, renews, tell, me, tick: () => lookAfter(w.env), passes: () => passes };
}

test('credits: an order, Google asked about it, given out once and handed over', async () => {
  const { w, a, b, start, buys, tell, me, asked } = await play();
  assert.equal((await w.get('/v1/shop', a)).body.play, true);
  assert.equal((await w.get('/v1/shop', a)).body.open, false, 'the page of Stripe is another matter');
  assert.equal((await w.post('/v1/play/orders', a, { item: 'credits_200' })).body.error, 'age');
  const had = (await me(a)).credits, hadB = (await me(b)).credits, o = await start(a, 'credits_200'), token = buys(o, 'credits_200');
  assert.ok(!o.account.includes(a.id) && o.account.length <= 64);
  assert.deepEqual((await tell(a, token)).body, { state: 'done', order: o.order });
  assert.equal((await me(a)).credits, had + 200);
  assert.deepEqual(asked, [`GET productsv2/tokens/${token}`, `POST products/credits_200/tokens/${token}:consume`]);
  const seen = (await w.get(`/v1/shop/orders/${o.order}`, a)).body.order;
  assert.deepEqual([seen.paid, seen.credits], [true, 200]);
  // The phone tells of it again, and so does another account on it: nobody gets it twice.
  await tell(a, token); await tell(b, token);
  assert.equal((await me(a)).credits, had + 200);
  assert.equal((await me(b)).credits, hadB);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM orders WHERE status = 'paid'`).n, 1);
});

test('what nobody paid for gives nothing', async () => {
  const { w, a, b, start, buys, tell, me, things } = await play();
  const had = (await me(a)).credits;
  assert.equal((await tell(a, 'made-up-token')).body.error, 'not_bought');
  const o = await start(a, 'credits_60');
  const waits = buys(o, 'credits_60', { purchaseStateContext: { purchaseState: 'PENDING' } });
  assert.equal((await tell(a, waits)).body.state, 'pending');
  assert.equal((await tell(a, buys(o, 'credits_60', { purchaseStateContext: { purchaseState: 'CANCELLED' } }))).body.state, 'cancelled');
  assert.equal((await tell(a, buys(o, 'something_else'))).body.error, 'bad_product');
  assert.equal((await me(a)).credits, had);
  // Paid in the shop round the corner an hour later.
  things.get(waits).purchaseStateContext.purchaseState = 'PURCHASED';
  assert.equal((await tell(a, waits)).body.state, 'done');
  assert.equal((await me(a)).credits, had + 60);
  // A cheap thing bought under the name of a dear one is worth what was paid.
  const dear = await start(b, 'credits_1200'), hadB = (await me(b)).credits;
  await tell(b, buys(dear, 'credits_60'));
  assert.equal((await me(b)).credits, hadB + 60);
  assert.equal(w.sql(`SELECT status FROM orders WHERE id = ?`, dear.order).status, 'open');
});

test('a purchase stays with who paid, whoever is signed in on the phone by then', async () => {
  const { a, b, start, buys, tell, me } = await play();
  const o = await start(a, 'credits_200'), hadA = (await me(a)).credits, hadB = (await me(b)).credits;
  await tell(b, buys(o, 'credits_200'));
  assert.deepEqual([(await me(a)).credits, (await me(b)).credits], [hadA + 200, hadB]);
  // Bought in the Play Store itself, with a code: whoever's phone tells of it.
  await tell(b, buys(null, 'credits_60'));
  assert.equal((await me(b)).credits, hadB + 60);
});

test('Google out of reach: nothing is lost, and it is handed over later without the phone', async () => {
  const { w, a, start, buys, tell, me, answers, asked, tick } = await play();
  const o = await start(a, 'credits_200'), token = buys(o, 'credits_200'), had = (await me(a)).credits;
  answers.down = true;
  assert.equal((await tell(a, token)).status, 502);
  assert.equal((await me(a)).credits, had);
  answers.down = false; answers.noConsume = true;
  assert.equal((await tell(a, token)).status, 502);
  assert.equal((await me(a)).credits, had + 200, 'paid is paid');
  answers.noConsume = false; asked.length = 0;
  w.advance(3 * 60_000);
  await tick();
  assert.ok(asked.includes(`POST products/credits_200/tokens/${token}:consume`), asked.join());
  assert.equal((await me(a)).credits, had + 200);
  asked.length = 0; w.advance(3 * 60_000); await tick();
  assert.deepEqual(asked, []);
});

test('membership: the first month, the next ones by themselves, a card that fails, and the end', async () => {
  const { w, a, start, joins, renews, tell, me, tick, subs, asked } = await play();
  const o = await start(a, 'member'), token = joins(o);
  assert.equal((await tell(a, token, true)).body.state, 'done');
  assert.ok(asked.includes(`POST subscriptions/member/tokens/${token}:acknowledge`));
  assert.equal((await me(a)).premium, true);
  const until = () => w.sql(`SELECT premium_until n FROM users WHERE id = ?`, a.id).n, first = until();
  assert.equal(first, w.now() + MONTH + 3 * DAY);
  assert.deepEqual((await w.get('/v1/shop', a)).body.renews, { on: true, until: w.now() + MONTH, via: 'play' });
  assert.equal((await w.post('/v1/play/orders', a, { item: 'member', ageOk: true })).body.error, 'already_renews');
  // Told of again on every start of the app: still one month.
  await tell(a, token, true); assert.equal(until(), first);
  // The card fails at first. Google moves the end by a few days, and that is no month.
  subs.get(token).subscriptionState = 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD';
  const end = Date.parse(subs.get(token).lineItems[0].expiryTime);
  subs.get(token).lineItems[0].expiryTime = new Date(end + 2 * DAY).toISOString();
  w.advance(MONTH + 60_000); await tick(); assert.equal(until(), first);
  // Then it goes through.
  subs.get(token).subscriptionState = 'SUBSCRIPTION_STATE_ACTIVE';
  subs.get(token).lineItems[0].expiryTime = new Date(end).toISOString(); renews(token, 0);
  w.advance(11 * 60_000); await tick();
  assert.equal(until(), first + MONTH);
  await tick(); w.advance(DAY + 60_000); await tick();
  assert.equal(until(), first + MONTH);
  const paid = w.env.DB.db.prepare(`SELECT payment, via, status FROM orders WHERE item = 'member' ORDER BY created_at`).all();
  assert.equal(paid.length, 2); assert.ok(paid.every((x) => x.via === 'play' && x.status === 'paid')); assert.match(paid[1].payment, /\.\.0$/);
  // Stopped from here: Google hears of it, and the time that's paid stays.
  assert.deepEqual((await w.call('DELETE', '/v1/shop/renewal', { token: a.token })).body.renews.on, false);
  assert.ok(asked.includes('USER_REQUESTED_STOP_RENEWALS'));
  assert.equal(until(), first + MONTH);
  assert.equal((await w.call('PUT', '/v1/shop/renewal', { token: a.token })).body.error, 'in_play');
  subs.get(token).subscriptionState = 'SUBSCRIPTION_STATE_EXPIRED';
  w.advance(MONTH + 5 * DAY); await tick();
  assert.equal((await w.get('/v1/shop', a)).body.renews, null);
  assert.equal((await me(a)).premium, false);
  asked.length = 0; w.advance(2 * DAY); await tick();
  assert.deepEqual(asked.filter((x) => x.includes('subscriptions')), [], 'one that has ended isn’t asked about');
});

test('money that went back takes along what it bought', async () => {
  const { w, a, b, start, buys, joins, tell, me, tick, voided, things, subs } = await play();
  const o = await start(a, 'credits_200'), token = buys(o, 'credits_200'), had = (await me(a)).credits;
  await tell(a, token);
  const s = joins(await start(b, 'member')); await tell(b, s, true);
  voided.push(things.get(token).orderId, subs.get(s).lineItems[0].latestSuccessfulOrderId, 'GPA.somebody-else');
  w.advance(2 * 3600_000); await tick();
  assert.equal((await me(a)).credits, had);
  assert.equal((await me(b)).premium, false);
  w.advance(2 * 3600_000); await tick();
  assert.equal((await me(a)).credits, had, 'once');
});

test('a month for somebody else', async () => {
  const { a, b, start, buys, tell, me } = await play();
  await tell(a, buys(await start(a, 'gift', { to: 'fan' }), 'gift'));
  assert.deepEqual([(await me(a)).premium, (await me(b)).premium], [false, true]);
});

test('deleting the account stops it at Google, and without the key nothing opens', async () => {
  const { w, a, start, joins, tell, asked, subs } = await play();
  const token = joins(await start(a, 'member')); await tell(a, token, true);
  assert.equal((await w.call('DELETE', '/v1/me', { token: a.token })).status, 200);
  assert.ok(asked.includes('DEVELOPER_REQUESTED_STOP_PAYMENTS'));
  assert.equal(subs.get(token).subscriptionState, 'SUBSCRIPTION_STATE_CANCELED');
  for (const vars of [{ PLAY_SERVICE_ACCOUNT: undefined }, { PLAY_SERVICE_ACCOUNT: 'not json' }, { PAYMENTS_ENABLED: 'false' }]) {
    const x = await play(vars);
    assert.equal((await x.w.get('/v1/shop', x.a)).body.play, false);
    assert.equal((await x.w.post('/v1/play/orders', x.a, { item: 'credits_60', ageOk: true })).body.error, 'payments_disabled');
  }
});
