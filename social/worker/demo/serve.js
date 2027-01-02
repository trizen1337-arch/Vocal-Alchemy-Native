// The whole social server on this machine, with the demo town in it:
//   node social/worker/demo/serve.js [port]
// With --first-day there is only the owner's account, as after the update.
// Prints one line of JSON when it is ready: the port, everyone's sign-in
// token, and the ids of what is worth looking at.

import { createServer } from 'node:http';
import { createHmac } from 'node:crypto';
import { handle, scheduled } from '../src/index.js';
import { firstDay, town } from './town.js';

// In the first half hour after midnight UTC the town's evening would lie ahead of
// now, and what is said in it would be older than what was. So its clock runs fast then.
let ahead = Math.max(0, 3600_000 - (Date.now() % 86400_000));
const t = process.argv.includes('--first-day') ? firstDay(Date.now() + ahead) : await town(Date.now() + ahead);
t.w.env.clock = () => Date.now() + ahead;
async function quiet(who) {
  const { env } = t.w, { FakeR2 } = await import('../test/fakes.js'), { makeKeys } = await import('../../../web/public/js/hold.js'), k = await makeKeys();
  t.w.lockOwner();
  Object.assign(env, { SAFETY_DESK: 'true', FAMILY_PAGES: 'true', HOLD: new FakeR2(), HOLD_PUBLIC_KEY: k.locks });
  env.DB.db.prepare(`INSERT OR IGNORE INTO quiet_people (user_id, at) SELECT id, ? FROM users WHERE handle = ?`).run(Date.now() + ahead, who);
  return k.opens;
}
// From the start with --quiet, for the app's tests, and with everyone's password typed just now.
if (process.argv.includes('--quiet')) { await quiet('sots'); t.w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ?`).run(Date.now() + ahead + 3600_000); }
// Titles on, with some given out, for the pictures and the tests: --titles. Nova Slate hasn't seen hers yet.
if (process.argv.includes('--titles')) {
  const { env } = t.w, at = Date.now() + ahead, put = env.DB.db.prepare(`INSERT INTO user_titles (user_id, title_id, ref, earned_at, seen_at) SELECT id, ?, ?, ?, ? FROM users WHERE handle = ?`);
  env.TITLES = '1';
  const all = {
    sots: ['song_year:2026', 'buzzing', 'founder', 'fresh_press'], kaylo: ['heavy_hitter', 'first_w', 'stepped_up', 'founder'], minaray: ['vocal_week:2026-W52', 'locked_in'], beatdoctor: ['beat_smith'], quietstorm: ['all_ears'],
    big_lenox: ['beta_champ', 'deep_catalog'], rookiemarz: ['ambassador'], oldtown_jay: ['nominee:2026'], versace_v: ['cypher_spitter'],
  };
  for (const [who, list] of Object.entries(all)) {
    for (const k of list) { const [id, ref = ''] = k.split(':'); put.run(id, ref, at - 864e5, at - 8e7, who); }
    env.DB.db.prepare(`UPDATE users SET worn = ? WHERE handle = ?`).run([...new Set(list.map((k) => (/W\d/.test(k) ? k.split(':')[0] : k)))].slice(0, 3).join(','), who);
  }
  // What their songs and battles earned them comes on top, and they know of it.
  for (const who of Object.keys(all)) await handle(new Request('http://x/v1/me/titles', { headers: { authorization: `Bearer ${t.people[who].token}` } }), env, { waitUntil() {} });
  env.DB.db.prepare(`UPDATE user_titles SET seen_at = ?`).run(at);
  put.run('locked_in', '', at - 6e4, null, 'nova_slate'); put.run('first_w', '', at - 6e4, null, 'nova_slate');
}
const mailed = []; // what would have gone to a parent
const lately = []; // the last requests, for a test that wants to know what it asked
const server = createServer(async (req, res) => {
  const parts = [];
  // A phone that hangs up halfway is no reason to fall over.
  try { for await (const x of req) parts.push(x); } catch { return res.destroy(); }
  const body = parts.length ? Buffer.concat(parts) : undefined;
  // Lets a test wait out a song without waiting: POST /demo/later {"ms": 90000}
  if (req.url === '/demo/log') return res.end(lately.join('\n'));
  // And makes someone a member, or not: POST /demo/member {"handle": "sots", "days": 14}
  if (req.url === '/demo/member') {
    const { handle: who, days } = JSON.parse(body);
    t.w.env.DB.db.prepare(`UPDATE users SET premium_until = ? WHERE handle = ?`).run(days ? Date.now() + ahead + days * 86400_000 : 0, who);
    return res.end('{}');
  }
  // Or has so many credits: POST /demo/credits {"handle": "sots", "credits": 500}
  if (req.url === '/demo/credits') { const { handle: who, credits } = JSON.parse(body); t.w.env.DB.db.prepare(`UPDATE users SET credits = ? WHERE handle = ?`).run(credits, who); return res.end('{}'); }
  // A room of the team's own, for the chat under 18: POST /demo/room
  if (req.url === '/demo/room') { t.w.env.DB.db.prepare(`UPDATE rooms SET official = 1 WHERE id = (SELECT id FROM rooms WHERE kind = 'public' AND status = 'live' ORDER BY created_at LIMIT 1)`).run(); return res.end('{}'); }
  // What ages.js and young.js do, on: POST /demo/ages. {"plain": true} keeps feeds plain as well. GET /demo/mail is what would have gone to a parent last.
  if (req.url === '/demo/mail') return res.end(JSON.stringify(mailed.at(-1) ?? null));
  if (req.url === '/demo/ages') { Object.assign(t.w.env, { MAIL: { send: async (m) => { mailed.push(m); } }, MAIL_FROM: 'hello@deivox.test', SITE_URL: t.w.env.SITE_URL || 'http://localhost:8788', AGE_SIGNAL: 'true', YOUNG_ACCOUNTS: '13_15,16_17', YOUNG_PLACES: 'any', KIDS_SHELF: 'true', FEED_NEEDS_AGE: body.includes('plain') ? 'true' : '' }); t.w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ?`).run(Date.now() + ahead); return res.end('{}'); }
  // Somebody of 14 whose parent said yes to everything, with a song of a friend and a question in the chat. It answers with the token: POST /demo/young
  if (req.url === '/demo/young') {
    const { keyOf } = await import('../test/harness.js'), { oggOpus } = await import('../test/fakes.js'), w = t.w, must = async (x) => { const r = await x; if (r.status >= 300) throw new Error(JSON.stringify(r.body)); return r.body; }, boss = t.people.sots;
    Object.assign(w.env, { MAIL: { send: async (m) => { mailed.push(m); } }, MAIL_FROM: 'hello@deivox.test', SITE_URL: 'http://localhost', YOUNG_ACCOUNTS: '13_15,16_17', YOUNG_PLACES: 'any' });
    w.env.DB.db.prepare(`UPDATE rooms SET official = 1 WHERE id = (SELECT id FROM rooms WHERE kind = 'public' AND status = 'live' ORDER BY created_at LIMIT 1)`).run(); w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ?`).run(Date.now() + ahead); w.lockOwner();
    const { code } = await must(w.post('/v1/invites', boss, { uses: 2 })), born = new Date(); born.setUTCFullYear(born.getUTCFullYear() - 14); born.setUTCDate(1);
    const join = async (handle, displayName) => {
      const { token } = await must(w.post('/v1/signup', null, { handle, displayName, key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: born.toISOString().slice(0, 10) })), who = { token };
      await must(w.post('/v1/me/young/parent', who, { email: `${handle}@home.test` }));
      await must(w.post('/v1/parent/say', null, { key: /#k=([\w-]+)/.exec(mailed.at(-1).text)[1], agreed: true, words: '2', mayPost: true, mayChat: true }));
      await must(w.post('/v1/me/rules', who, { version: (await w.get('/v1/community-rules')).body.version, accepted: true }));
      return who;
    };
    const friend = await join('junebug', 'June Bug'), { audioUpload } = await must(w.post('/v1/young/songs', friend, { title: 'Paper Planes at Noon', durationMs: 154_000, agreed: true }));
    await must(w.call('PUT', audioUpload, { token: friend.token, bytes: oggOpus(2500), headers: { 'content-type': 'audio/ogg' } }));
    return res.end(JSON.stringify(await join('kidcomet', 'Kid Comet')));
  }
  // Joining as it is live: open to everybody, and by email where "mail" is true, with the day's mail used up where "full" is. POST /demo/join {"mail": true}; it answers with the last mail.
  if (req.url === '/demo/join') { t.w.lockOwner(); Object.assign(t.w.env, { OPEN_SIGNUPS: 'true', ...(body?.includes('mail') && { MAIL: { send: async (m) => { t.mail = m; } }, MAIL_FROM: 'hello@deivox.test', SITE_URL: 'http://localhost', CODE_MAILS_A_DAY: body.includes('full') ? '0' : undefined }) }); return res.end(JSON.stringify(t.mail ?? {})); }
  // Turns the safety desk and the quiet pages on, with a key made for it, and lets someone in: POST /demo/quiet {"handle": "sots"}. Answers with the half that opens.
  if (req.url === '/demo/quiet') return res.end(JSON.stringify({ opens: await quiet(JSON.parse(body).handle) }));
  // Opens the shop, with a stand-in for the payment company where whoever goes to pay has paid: POST /demo/shop {"site": "http://localhost:8788"}
  if (req.url === '/demo/shop') {
    const { site } = JSON.parse(body), { env } = t.w, SECRET = 'whsec_demo';
    if (site) t.w.lockOwner();
    Object.assign(env, { PAYMENTS_ENABLED: site ? 'true' : '', SELLER_NAME: site ? 'Trizen Studios' : '', SITE_URL: site || '', STRIPE_KEY: site ? 'sk_live_demo' : '', STRIPE_WEBHOOK_SECRET: site ? SECRET : '' });
    const say = (type, object) => {
      const text = JSON.stringify({ id: `evt_${Math.random()}`, type, livemode: true, data: { object } }), at = Math.floor(env.clock() / 1000);
      return handle(new Request('http://x/v1/stripe', { method: 'POST', headers: { 'stripe-signature': `t=${at},v1=${createHmac('sha256', SECRET).update(`${at}.${text}`).digest('hex')}` }, body: text }), env);
    };
    env.STRIPE_FETCH = async (url, init) => {
      const f = Object.fromEntries(new URLSearchParams(init.body || ''));
      if (!url.endsWith('/checkout/sessions')) return Response.json({ id: url.split('/').pop(), status: 'active', cancel_at_period_end: f.cancel_at_period_end === 'true', url: site });
      const order = f.client_reference_id, start = Math.floor(env.clock() / 1000), sub = `sub_${order}`;
      setTimeout(() => (f.mode === 'payment' ? say('checkout.session.completed', { id: `cs_${order}`, mode: 'payment', payment_status: 'paid', client_reference_id: order, amount_total: +f['line_items[0][price_data][unit_amount]'], currency: 'usd', payment_intent: `pi_${order}` })
        : say('invoice.paid', { id: `in_${order}`, customer: `cus_${order}`, amount_paid: 399, parent: { subscription_details: { subscription: sub, metadata: { user: f['subscription_data[metadata][user]'], order } } }, lines: { data: [{ period: { start, end: start + 30 * 86400 } }] } })), 1200);
      return Response.json({ id: `cs_${order}`, url: f.success_url });
    };
    return res.end('{}');
  }
  // Has Barvis listen to what is waiting: POST /demo/barvis
  if (req.url === '/demo/barvis') { await scheduled({}, t.w.env); return res.end('{}'); }
  if (req.url === '/demo/now') return res.end(String(Date.now() + ahead));
  if (req.url === '/demo/later') {
    ahead += JSON.parse(body).ms;
    return res.end('{}');
  }
  const out = await handle(new Request(`http://${req.headers.host}${req.url}`, { method: req.method, headers: Object.entries(req.headers).filter(([k]) => k !== 'connection' && k !== 'transfer-encoding'), body: ['GET', 'HEAD'].includes(req.method) ? undefined : body }), t.w.env);
  const data = Buffer.from(await out.arrayBuffer());
  const head = Object.fromEntries(out.headers);
  lately.push(`${req.method} ${req.url} ${out.status}`);
  if (lately.length > 25) lately.shift();
  if (out.status >= 500) console.error(req.method, req.url, out.status, data.toString().slice(0, 300));
  res.writeHead(out.status, { ...head, 'content-length': data.length });
  res.end(data);
});
server.listen(Number(process.argv[2]) || 0, '127.0.0.1', () => {
  const { w, people, ...ids } = t;
  console.log(JSON.stringify({ port: server.address().port, tokens: Object.fromEntries(Object.entries(people).map(([k, v]) => [k, v.token])), ...ids }));
});
