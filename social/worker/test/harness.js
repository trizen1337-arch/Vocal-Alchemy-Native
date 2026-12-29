import { handle } from '../src/index.js';
import { createHash } from 'node:crypto';
import { FakeD1, FakeR2, oggOpus } from './fakes.js';

/** Stands in for what the app makes of a password: 32 bytes, base64url. */
export const keyOf = (password) => createHash('sha256').update(`app:${password}`).digest('base64url');

export const T0 = Date.UTC(2026, 11, 21, 12, 0, 0); // Monday 21 Dec 2026, noon UTC

export function world(vars = {}) {
  let clock = T0;
  let seq = [];
  const env = {
    DB: new FakeD1(),
    MEDIA: new FakeR2(),
    TAKEDOWN_CONTACT: 'takedown@example.com',
    AUTH_ADDRESS_KEY: 'test-only-rate-limit-key',
    OWNER_CODE: 'open-sesame-owner',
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
    async call(method, path, { token, json: payload, bytes, headers = {}, cf } = {}) {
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
      const req = new Request(`https://social.test${path}`, { method, headers: h, body: reqBody });
      if (cf) Object.defineProperty(req, 'cf', { value: cf }); // where Cloudflare says it comes from
      const res = await handle(req, env);
      const type = res.headers.get('content-type') || '';
      const out = type.includes('json') ? await res.json() : new Uint8Array(await res.arrayBuffer());
      return { status: res.status, body: out, headers: res.headers };
    },
    /** Signs up [handle]; the first account is the owner's and needs the owner code. */
    async user(handle, { invite, ip, acceptedRules = true } = {}) {
      let code = invite ?? (w._admin ? undefined : env.OWNER_CODE);
      if (!code && w._admin) {
        const inv = await w.call('POST', '/v1/invites', { token: w._admin.token, json: { uses: 1 } });
        code = inv.body.code;
      }
      const r = await w.call('POST', '/v1/signup', {
        headers: ip ? { 'cf-connecting-ip': ip } : {},
        json: { handle, key: keyOf('test-pass-123'), dateOfBirth: '1990-01-01', inviteCode: code },
      });
      if (r.status !== 201) throw new Error(`signup ${handle}: ${r.status} ${JSON.stringify(r.body)}`);
      const u = { handle, token: r.body.token, id: r.body.user.id, recovery: r.body.recoveryCode };
      if (acceptedRules) {
        const { version } = (await w.get('/v1/community-rules')).body;
        const accepted = await w.post('/v1/me/rules', u, { version, accepted: true });
        if (accepted.status !== 200) throw new Error(`rules ${handle}: ${accepted.status}`);
      }
      if (!w._admin) w._admin = u;
      return u;
    },
    /** The owner has a password and two-step sign-in, which opening up asks for. */
    lockOwner() { env.DB.db.exec(`UPDATE users SET totp_on = 1 WHERE owner = 1`); },
    get: (path, u) => w.call('GET', path, { token: u?.token }),
    post: (path, u, payload = {}) => w.call('POST', path, { token: u?.token, json: payload }),
    put: (path, u, payload) => w.call('PUT', path, { token: u?.token, json: payload }),
    patch: (path, u, payload) => w.call('PATCH', path, { token: u?.token, json: payload }),
    del: (path, u) => w.call('DELETE', path, { token: u?.token }),
    /** Makes two people follow each other. */
    async mutual(a, b) {
      await w.put(`/v1/users/${b.handle}/follow`, a);
      await w.put(`/v1/users/${a.handle}/follow`, b);
    },
    sql: (text, ...p) => env.DB.db.prepare(text).get(...p),
    /** Uploads and publishes a track for [u]. */
    async track(u, title = 'Song', durationMs = 180_000, more = {}) {
      const c = await w.call('POST', '/v1/tracks', { token: u.token, json: { title, durationMs, ...more } });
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
