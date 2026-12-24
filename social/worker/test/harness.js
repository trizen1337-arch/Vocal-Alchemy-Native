import { handle } from '../src/index.js';
import { FakeD1, FakeR2, oggOpus } from './fakes.js';

export const T0 = Date.UTC(2026, 11, 21, 12, 0, 0); // Monday 21 Dec 2026, noon UTC

export function world(vars = {}) {
  let clock = T0;
  let seq = [];
  const env = {
    DB: new FakeD1(),
    MEDIA: new FakeR2(),
    TAKEDOWN_CONTACT: 'takedown@example.com',
    clock: () => clock,
    // Deterministic randomness: a queued value, else 0.5.
    random: () => (seq.length ? seq.shift() : 0.5),
    ...vars,
  };
  const w = {
    env,
    advance(ms) { clock += ms; },
    set(ms) { clock = ms; },
    now: () => clock,
    randoms(...values) { seq.push(...values); },
    async call(method, path, { token, json: payload, bytes, headers = {} } = {}) {
      const h = new Headers(headers);
      if (token) h.set('authorization', `Bearer ${token}`);
      let reqBody;
      if (payload !== undefined) {
        h.set('content-type', 'application/json');
        reqBody = JSON.stringify(payload);
      } else if (bytes) {
        h.set('content-length', String(bytes.length));
        reqBody = bytes;
      }
      const res = await handle(new Request(`https://social.test${path}`, { method, headers: h, body: reqBody }), env);
      const type = res.headers.get('content-type') || '';
      const out = type.includes('json') ? await res.json() : new Uint8Array(await res.arrayBuffer());
      return { status: res.status, body: out, headers: res.headers };
    },
    /** Signs up [handle]; the first account is the admin and needs no invite. */
    async user(handle, { invite } = {}) {
      let code = invite;
      if (!code && w._admin) {
        const inv = await w.call('POST', '/v1/invites', { token: w._admin.token, json: { uses: 1 } });
        code = inv.body.code;
      }
      const r = await w.call('POST', '/v1/signup', { json: { handle, password: 'test-pass-123', ageOk: true, inviteCode: code } });
      if (r.status !== 201) throw new Error(`signup ${handle}: ${r.status} ${JSON.stringify(r.body)}`);
      const u = { handle, token: r.body.token, id: r.body.user.id, recovery: r.body.recoveryCode };
      if (!w._admin) w._admin = u;
      return u;
    },
    /** Uploads and publishes a track for [u]. */
    async track(u, title = 'Song', durationMs = 180_000) {
      const c = await w.call('POST', '/v1/tracks', { token: u.token, json: { title, durationMs } });
      if (c.status !== 201) throw new Error(`track: ${c.status} ${JSON.stringify(c.body)}`);
      const up = await w.call('PUT', `/v1/tracks/${c.body.id}/audio`, { token: u.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } });
      if (up.status !== 200) throw new Error(`upload: ${up.status} ${JSON.stringify(up.body)}`);
      const p = await w.call('POST', `/v1/tracks/${c.body.id}/publish`, { token: u.token });
      if (p.status !== 200) throw new Error(`publish: ${p.status} ${JSON.stringify(p.body)}`);
      return c.body.id;
    },
    /** One full judging pass: next, listen long enough, rate. */
    async judgeOnce(u, score = 7, comment) {
      const n = await w.call('POST', '/v1/judge/next', { token: u.token });
      const a = n.body.assignment;
      if (!a) return null;
      w.advance(a.needMs + 1000);
      await w.call('POST', `/v1/judge/${a.id}/ping`, { token: u.token, json: { positionMs: a.needMs + 500 } });
      const r = await w.call('POST', `/v1/judge/${a.id}/rate`, { token: u.token, json: { score, comment } });
      return { assignment: a, result: r };
    },
  };
  return w;
}
