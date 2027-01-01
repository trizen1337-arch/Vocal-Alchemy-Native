// Signing in and joining with Google, in Cloudflare's own runtime (workerd), with Google played by this script.
// The server's tests run in Node, whose fetch takes options that a Worker of our compatibility date refuses:
// that is how a callback that could never work passed them (Beta 7). Nothing leaves the machine.
//
//   mkdir /tmp/wr && (cd /tmp/wr && npm init -y && npm i wrangler)
//   WRANGLER=/tmp/wr/node_modules/.bin/wrangler node tools/rehearsal/google.mjs
import { spawn, spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, sign } from 'node:crypto';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

const ROOT = resolve(fileURLToPath(new URL('../../social/worker', import.meta.url))), WRANGLER = process.env.WRANGLER || 'wrangler';
const dir = mkdtempSync(join(tmpdir(), 'deivox-google-')), PORT = 8793, AT = `http://127.0.0.1:${PORT}`;
const env = { ...process.env, WRANGLER_SEND_METRICS: 'false', CI: '1', NO_COLOR: '1', HTTP_PROXY: '', HTTPS_PROXY: '', http_proxy: '', https_proxy: '' };
const date = /^compatibility_date\s*=\s*"([^"]+)"/m.exec(readFileSync(join(ROOT, 'wrangler.toml'), 'utf8'))[1];

// Google: a key, a token for whoever is next, and a detour when told to.
const pair = generateKeyPairSync('rsa', { modulusLength: 2048 }), encode = (x) => Buffer.from(JSON.stringify(x)).toString('base64url');
let next = null, detour = false, elsewhere = 0;
const google = createServer((q, a) => {
  const json = (x) => { a.writeHead(200, { 'content-type': 'application/json' }); a.end(JSON.stringify(x)); };
  if (q.url === '/elsewhere') { elsewhere++; return json({}); }
  if (q.url.endsWith('/certs')) return json({ keys: [{ ...pair.publicKey.export({ format: 'jwk' }), kid: 'k', alg: 'RS256' }] });
  if (detour) { a.writeHead(307, { location: '/elsewhere' }); return a.end(); }
  const t = Math.floor(Date.now() / 1000), input = `${encode({ alg: 'RS256', kid: 'k' })}.${encode({ iss: 'https://accounts.google.com', aud: 'id', iat: t, exp: t + 100, email_verified: true, ...next })}`;
  return json({ id_token: `${input}.${sign('sha256', Buffer.from(input), pair.privateKey).toString('base64url')}` });
});
await new Promise((r) => google.listen(0, '127.0.0.1', r));
const there = `http://127.0.0.1:${google.address().port}`;

writeFileSync(join(dir, 'main.mjs'), `import { handle } from '${ROOT}/src/index.js';
// The Worker's own fetch with the server's own options: only the address is ours.
const near = (env) => new Proxy(env, { get: (e, k) => (k === 'googleFetch' ? (url, o) => fetch('${there}' + new URL(url).pathname, o) : e[k]) });
export default { fetch: (r, env) => handle(r, near(env)) };`);
writeFileSync(join(dir, 'c.json'), JSON.stringify({
  name: 'deivox-google', main: 'main.mjs', compatibility_date: date,
  vars: { OPEN_SIGNUPS: 'true', TAKEDOWN_CONTACT: 'a@example.com', OWNER_CODE: 'open-sesame-owner', AUTH_PEPPER: 'p'.repeat(64), GOOGLE_CLIENT_ID: 'id', GOOGLE_CLIENT_SECRET: 'not-a-secret', GOOGLE_REDIRECT_URI: 'https://deivox.example/v1/google/callback' },
  d1_databases: [{ binding: 'DB', database_name: 'g', database_id: 'g', migrations_dir: join(ROOT, 'migrations') }], r2_buckets: [{ binding: 'MEDIA', bucket_name: 'google' }],
}));
const common = ['--local', '--persist-to', join(dir, 'state'), '-c', 'c.json'], log = [];
const moved = spawnSync(WRANGLER, ['d1', 'migrations', 'apply', 'g', ...common], { cwd: dir, env, encoding: 'utf8' });
if (moved.status) throw new Error(moved.stdout + moved.stderr);
const run = spawn(WRANGLER, ['dev', ...common, '--port', String(PORT), '--ip', '127.0.0.1', '--inspector-port', '0', '--show-interactive-dev-session=false'], { cwd: dir, env, detached: true });
for (const s of [run.stdout, run.stderr]) s.on('data', (d) => log.push(String(d)));

const call = async (method, path, json, token) => {
  const r = await fetch(AT + path, { method, headers: { 'content-type': 'application/json', ...(token && { authorization: `Bearer ${token}` }) }, body: json && JSON.stringify(json) });
  const text = await r.text(); let body; try { body = JSON.parse(text); } catch { body = text; }
  return { status: r.status, body };
};
const post = (path, json, token) => call('POST', path, json ?? {}, token), key = (w) => createHash('sha256').update(w).digest('base64url');
/** From the button to the page Google sends people back to. */
async function choose(subject, email, token) {
  const { body: flow, status } = await post('/v1/google/start', token ? { link: true } : {}, token);
  assert.equal(status, 200, JSON.stringify(flow));
  next = { sub: subject, email, nonce: new URL(flow.url).searchParams.get('nonce') };
  const back = await call('GET', `/v1/google/callback?state=${flow.state}&code=c`);
  return { back, finish: (more) => post('/v1/google/finish', { state: flow.state, poll: flow.poll, ...more }) , flow };
}
try {
  for (let i = 0; ; i++) { try { if ((await fetch(`${AT}/v1/health`)).ok) break; } catch { /* not yet */ } if (i > 100) throw new Error(log.join('')); await new Promise((r) => setTimeout(r, 300)); }
  const owner = await post('/v1/signup', { handle: 'owner', inviteCode: 'open-sesame-owner', key: key('o'), dateOfBirth: '1990-01-01' });
  assert.equal(owner.status, 201);
  // By invitation: open sign-up also wants an owner with two-step sign-in, which is not what this is about.
  const code = async () => (await post('/v1/invites', {}, owner.body.token)).body.code;
  assert.equal((await call('GET', '/v1/google')).body.enabled, true);

  const one = await choose('sub_one', 'one@gmail.com');
  assert.equal(one.back.status, 200, one.back.body);
  assert.equal((await one.finish()).body.signupRequired, true);
  const joined = await one.finish({ signup: { handle: 'singer', inviteCode: await code(), key: key('s'), dateOfBirth: '1990-01-01' } });
  assert.equal(joined.status, 201, JSON.stringify(joined.body)); console.log('joined with Google');

  const again = await (await choose('sub_one', 'one@gmail.com')).finish();
  assert.equal(again.body.user?.handle, 'singer', JSON.stringify(again.body)); console.log('signed in with Google');

  const old = await post('/v1/signup', { handle: 'drummer', inviteCode: await code(), key: key('d'), dateOfBirth: '1990-01-01' });
  assert.equal(old.status, 201);
  const link = await choose('sub_two', 'two@gmail.com', old.body.token);
  assert.equal((await post('/v1/google/finish', { state: link.flow.state, poll: link.flow.poll }, old.body.token)).body.linked, true);
  assert.equal((await (await choose('sub_two', 'two@gmail.com')).finish()).body.user?.handle, 'drummer'); console.log('linked to an account from before, and signed in');

  const { body: left } = await post('/v1/google/start');
  assert.equal((await call('GET', `/v1/google/callback?state=${left.state}&error=access_denied`)).status, 400);
  assert.equal((await post('/v1/google/finish', { state: left.state, poll: left.poll })).body.error, 'google_cancelled'); console.log('backed out at Google');

  detour = true;
  const lost = await choose('sub_one', 'one@gmail.com');
  assert.equal(lost.back.status, 400); assert.equal(elsewhere, 0, 'the secret follows nobody elsewhere');
  assert.equal((await lost.finish()).body.error, 'google_cancelled'); console.log('sent elsewhere: not followed');
} finally {
  google.close(); const over = new Promise((r) => run.on('exit', r));
  try { process.kill(-run.pid, 'SIGTERM'); } catch { /* gone already */ }
  await over; rmSync(dir, { recursive: true, force: true });
}
