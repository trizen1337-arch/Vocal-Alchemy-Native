// A rehearsal of putting a new server live, on this machine, in Cloudflare's own runtime (workerd, D1 and R2 as
// Wrangler runs them locally). Nothing leaves the machine and no account is needed.
//
//   git worktree add --detach /tmp/live 4b7fb89          # the server that is live now
//   mkdir /tmp/wr && (cd /tmp/wr && npm init -y && npm i wrangler)
//   WRANGLER=/tmp/wr/node_modules/.bin/wrangler node tools/rehearsal/rehearse.mjs /tmp/live
//
// 1. The old server on its own database, with people, songs, pictures, chats and a battle in it.
// 2. The new migrations on that database, while the old server still answers: the minutes between the two steps.
// 3. The new server on it: everyone is still signed in, everything is still there, and Leagues and Battle Radio
//    work from signing up to the standings. A clock that can be set ahead stands in for waiting.
import { spawn, spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { mkdtempSync, readFileSync, writeFileSync, readdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';

const NEW = resolve(fileURLToPath(new URL('../..', import.meta.url))), OLD = resolve(process.argv[2] || '');
const WRANGLER = process.env.WRANGLER || 'wrangler';
const dir = mkdtempSync(join(tmpdir(), 'deivox-rehearsal-')), kept = join(dir, 'state'), PORT = 8791, AT = `http://127.0.0.1:${PORT}`;
const quietly = { ...process.env, WRANGLER_SEND_METRICS: 'false', CI: '1', NO_COLOR: '1', HTTP_PROXY: '', HTTPS_PROXY: '', http_proxy: '', https_proxy: '' };
const HOUR = 3600_000, DAY = 24 * HOUR;
let ahead = 0, running = null, step = 0;

const say = (what) => console.log(`${String(++step).padStart(2)}  ${what}`);

/** What Wrangler needs for the server in [root]: the same bindings, without the AI, which only exists at Cloudflare. */
function setup(root, name) {
  const entry = join(dir, `${name}.mjs`), at = (p) => relative(dir, join(root, 'social/worker', p));
  writeFileSync(entry, `import worker, { handle } from './${at('src/index.js')}';
const late = (env, ms) => new Proxy(env, { get: (e, k) => (k === 'clock' ? () => Date.now() + ms : e[k]) });
export default { fetch: (r, env) => handle(r, late(env, Number(r.headers.get('x-ahead') || 0))), scheduled: worker.scheduled };`);
  const config = join(dir, `${name}.json`);
  writeFileSync(config, JSON.stringify({
    name: 'deivox-rehearsal', main: entry, compatibility_date: '2026-12-01',
    vars: { OPEN_SIGNUPS: 'false', TAKEDOWN_CONTACT: 'takedown@example.com', OWNER_CODE: 'open-sesame-owner', AUTH_PEPPER: 'p'.repeat(64) },
    d1_databases: [{ binding: 'DB', database_name: 'rehearsal', database_id: 'rehearsal', migrations_dir: at('migrations') }],
    r2_buckets: [{ binding: 'MEDIA', bucket_name: 'rehearsal' }],
  }));
  return config;
}
function migrate(config) {
  const r = spawnSync(WRANGLER, ['d1', 'migrations', 'apply', 'rehearsal', '--local', '--persist-to', kept, '-c', config], { cwd: dir, env: quietly, encoding: 'utf8' });
  if (r.status) throw new Error(`migrations: ${r.stdout}\n${r.stderr}`);
}
/** Rows straight from the database, for looking at what no route shows. Only while no server runs. */
function sql(config, text) {
  const r = spawnSync(WRANGLER, ['d1', 'execute', 'rehearsal', '--local', '--json', '--persist-to', kept, '-c', config, '--command', text], { cwd: dir, env: quietly, encoding: 'utf8' });
  if (r.status) throw new Error(`${text}: ${r.stdout}\n${r.stderr}`);
  return JSON.parse(r.stdout.slice(r.stdout.indexOf('[')))[0].results;
}
async function start(config) {
  const log = [];
  running = spawn(WRANGLER, ['dev', '-c', config, '--local', '--persist-to', kept, '--port', String(PORT), '--ip', '127.0.0.1', '--inspector-port', '0', '--show-interactive-dev-session=false'], { cwd: dir, env: quietly, detached: true });
  for (const s of [running.stdout, running.stderr]) s.on('data', (d) => log.push(String(d)));
  running.log = log;
  for (let i = 0; i < 120; i++) {
    try { if ((await fetch(`${AT}/v1/health`)).ok) return; } catch { /* not yet */ }
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error(`the server didn't start: ${log.join('')}`);
}
async function stop() {
  if (!running) return;
  const p = running; running = null;
  const over = new Promise((r) => p.on('exit', r));
  try { process.kill(-p.pid, 'SIGTERM'); } catch { /* gone already */ }
  await over;
  await new Promise((r) => setTimeout(r, 500));
}

const keyOf = (word) => createHash('sha256').update(`app:${word}`).digest('base64url');
async function call(method, path, who, { json, bytes, type } = {}) {
  const headers = { 'x-ahead': String(ahead) };
  if (who) headers.authorization = `Bearer ${who.token}`;
  if (json !== undefined) headers['content-type'] = 'application/json';
  if (bytes) headers['content-type'] = type;
  const r = await fetch(AT + path, { method, headers, body: json !== undefined ? JSON.stringify(json) : bytes });
  const body = (r.headers.get('content-type') || '').includes('json') ? await r.json() : new Uint8Array(await r.arrayBuffer());
  return { status: r.status, body };
}
const ok = async (p) => { const r = await p; assert.ok(r.status < 300, `${r.status} ${JSON.stringify(r.body)}`); return r.body; };
const get = (path, who) => ok(call('GET', path, who)), post = (path, who, json = {}) => ok(call('POST', path, who, { json })), put = (path, who, o) => ok(call('PUT', path, who, o));

const sound = (n) => { const b = new Uint8Array(n).fill(7); b.set([0x4f, 0x67, 0x67, 0x53]); b.set(new TextEncoder().encode('OpusHead'), 28); return b; };
const picture = (n) => { const b = new Uint8Array(n).fill(9); b.set([0xff, 0xd8, 0xff, 0xe0]); return b; };
async function join_(handle, owner) {
  const inviteCode = owner ? (await post('/v1/invites', owner, { uses: 1 })).code : 'open-sesame-owner';
  const r = await post('/v1/signup', null, { handle, key: keyOf(handle), ageOk: true, dateOfBirth: '1990-01-01', inviteCode });
  const who = { handle, token: r.token, id: r.user.id };
  // A server that has the house rules asks for them before the first post.
  const rules = await call('GET', '/v1/community-rules');
  if (rules.status === 200) await post('/v1/me/rules', who, { version: rules.body.version, accepted: true });
  return who;
}
async function song(who, title, more = {}) {
  const { id } = await post('/v1/tracks', who, { title, durationMs: 60_000, ...more });
  await put(`/v1/tracks/${id}/audio`, who, { bytes: sound(3000), type: 'audio/ogg' });
  await post(`/v1/tracks/${id}/publish`, who);
  return id;
}
const NEWER = ['/v1/leagues', '/v1/battle-radio', '/v1/pitches'];
/** What a person had before, looked at again. */
async function everyday(p) {
  const { boss, ana, ben, t } = p;
  for (const x of [boss, ana, ben]) assert.equal((await get('/v1/me', x)).user.handle, x.handle);
  assert.equal((await get(`/v1/media/${t.ana}/audio`, ben)).length, 3000);
  assert.equal((await get(p.cover)).length, 900);
  assert.equal((await get(p.face)).length, 800);
  assert.equal((await get('/v1/messages/ana', ben)).messages.length, 1);
  assert.equal((await get(`/v1/battles/${p.battle}`, boss)).battle.status, 'voting');
  assert.ok((await get('/v1/feed/new', ben)).tracks.length >= 2);
  const station = await get('/v1/radio', ben);
  assert.ok(station.line.some((x) => x.id === t.ana), 'the song a mod picked is on Deivox Radio');
  for (const path of ['/v1/feed/hot', '/v1/discover', '/v1/charts', '/v1/activity', '/v1/pulse?detail=1', '/v1/chats', '/v1/rooms', '/v1/crew-list', '/v1/crews/heads', '/v1/playlists', '/v1/beats', '/v1/battles', '/v1/career', '/v1/membership', '/v1/judge/stats', '/v1/contests', '/v1/shared', '/v1/cyphers', '/v1/users/ana', '/v1/me/stats']) await get(path, ben);
  assert.equal((await call('POST', '/v1/login', null, { json: { handle: 'ben', key: keyOf('ben') } })).status, 200);
  assert.equal((await call('POST', '/v1/login', null, { json: { handle: 'ben', key: keyOf('not ben') } })).status, 401);
}

try {
  const old = setup(OLD, 'old'), fresh = setup(NEW, 'fresh'), names = (root) => readdirSync(join(root, 'social/worker/migrations')).filter((x) => x.endsWith('.sql')).sort();
  const before = names(OLD), after = names(NEW).filter((x) => !before.includes(x));
  migrate(old);
  say(`old database: ${before.length} migrations, up to ${before.at(-1)}`);
  await start(old);
  const boss = await join_('boss'), ana = await join_('ana', boss), ben = await join_('ben', boss), judges = [];
  for (const n of ['cleo', 'dex', 'eve']) judges.push(await join_(n, boss));
  await put('/v1/users/ben/follow', ana); await put('/v1/users/ana/follow', ben);
  const t = { ana: await song(ana, 'Porch'), ben: await song(ben, 'Rail') };
  const p = { boss, ana, ben, t };
  p.cover = (await put(`/v1/tracks/${t.ana}/cover`, ana, { bytes: picture(900), type: 'image/jpeg' })).track.cover;
  p.face = (await put('/v1/me/avatar', ben, { bytes: picture(800), type: 'image/jpeg' })).user.avatar;
  await post('/v1/messages/ben', ana, { body: 'hey' });
  await post('/v1/crews', ben, { name: 'Heads', slug: 'heads' });
  await put(`/v1/radio/${t.ana}`, boss, { json: { note: 'yes' } });
  p.battle = (await post('/v1/battles', ana, { trackId: t.ana, to: 'ben' })).battle.id;
  await post(`/v1/battles/${p.battle}/answer`, ben, { trackId: t.ben });
  await everyday(p);
  say('old server: people, songs, pictures, a chat, a crew, the radio and a battle are in, and all of it answers');
  const lacks = [];
  for (const path of NEWER) if ((await call('GET', path, ana)).status === 404) lacks.push(path);
  const hadRules = (await call('GET', '/v1/community-rules')).status === 200;
  say(`old server: ${lacks.length ? `${lacks.join(', ')} answer 404` : 'leagues, Battle Radio and pitches are there already'}`);
  await stop();

  // The wrong way round, to know what it would do. It only looks, but for one battle that can't be made.
  await start(fresh);
  const wrong = [];
  for (const [what, go] of [['Leagues', () => call('GET', '/v1/leagues', ana)], ['Battle Radio', () => call('GET', '/v1/battle-radio', ana)], ['starting a battle', () => call('POST', '/v1/battles', ben, { json: { trackId: t.ben } })], ['a cover', () => call('GET', p.cover)], ['the feed', () => call('GET', '/v1/feed/new', ana)], ['the news', () => call('GET', '/v1/news', ana)], ['signing up', () => call('POST', '/v1/signup', null, { json: { handle: 'nobody', key: keyOf('nobody'), dateOfBirth: '1990-01-01', inviteCode: 'no such code' } })], ['picks', () => call('GET', '/v1/me/editorial', ana)]]) { const r = await go(); if (r.status >= 500) wrong.push(what); }
  await stop();
  say(`new server on the old database, the wrong order: ${wrong.length ? `fails with 500: ${wrong.join(', ')}` : 'nothing fails'}`);

  migrate(fresh);
  say(`new migrations on the database that is in use: ${after.join(', ')}`);
  await start(old);
  await everyday(p);
  const during = await song(ana, 'In between');
  await put(`/v1/tracks/${during}/cover`, ana, { bytes: picture(700), type: 'image/jpeg' });
  say('old server on the new database: everything still answers, and people can post. So the database goes first');
  await stop();

  await start(fresh);
  await everyday(p);
  say('new server: everyone is still signed in, and songs, pictures, chats, crews, the radio and the battle are as they were');

  // Whoever hasn't accepted the house rules is asked before posting, and nothing else changes for them.
  if (!hadRules) {
    const asked = await call('POST', '/v1/tracks', ana, { json: { title: 'Too soon', durationMs: 60_000 } });
    assert.deepEqual([asked.status, asked.body.error], [403, 'rules_required']);
    const { version } = await get('/v1/community-rules');
    for (const x of [boss, ana, ben, ...judges]) await post('/v1/me/rules', x, { version, accepted: true });
  }
  await song(ana, 'After the rules');
  say(`new server: ${hadRules ? 'the house rules accepted before still count' : 'people who were here before are asked for the house rules once'}, and people can post`);

  // What is new and switched off stays off: no rewards, no referral codes, no open sign-up.
  await get('/v1/news', ana);
  const closed = await call('POST', '/v1/signup', null, { json: { handle: 'stranger', key: keyOf('stranger'), dateOfBirth: '1990-01-01' } });
  assert.ok(closed.status >= 400 && closed.status < 500, `a stranger without an invite: ${closed.status}`);
  const rewards = await call('GET', '/v1/admin/editorial-rewards', boss);
  if (rewards.status === 200) say(`new server: a stranger without an invite is turned away (${closed.body.error}); rewards: ${JSON.stringify(rewards.body).slice(0, 160)}`);

  // The one app of December 31: Listener Mode, the safety desk and family pages that are off, listener or artist, blind battles.
  const has = (await call('GET', '/v1/features')).body;
  if (has?.blindBattles) {
    assert.deepEqual([has.safety, has.quiet], [false, false], 'the family pages and the safety desk are off');
    for (const x of [boss, ana, ben]) assert.equal((await get('/v1/me', x)).user.hereFor, 'make', 'whoever was here before sees the app as it was');
    for (const path of ['/v1/listen', '/v1/radio/stations', '/v1/explore?facet=sound&term=trap', `/v1/tracks/${t.ana}/music`, '/v1/music/words']) assert.equal((await call('GET', path, ben)).status, 200, path);
    const quiet = await song(ana, 'Under wraps', { battle: true });
    p.blind = (await post('/v1/battles', ana, { trackId: quiet, blind: true })).battle.id; p.under = quiet;
    assert.equal((await call('GET', `/v1/media/${quiet}/audio`, ben)).body.error, 'sealed');
    const { id: beat } = await post('/v1/beats', ben, { title: 'Made here', durationMs: 60_000, rightsOk: true, bpm: 93 });
    await put(`/v1/beats/${beat}/audio`, ben, { bytes: sound(3000), type: 'audio/ogg' }); await post(`/v1/beats/${beat}/publish`, ben);
    const note = JSON.parse(readFileSync(join(NEW, 'social/worker/test/made-notes.txt'), 'utf8').split('\n').find((l) => l.includes('style=BoomBap')));
    assert.ok((await put(`/v1/beats/${beat}/music`, ben, { json: { made: note } })).music.made.recipe);
    say('new server: listening and stations answer, the family pages are off, everybody from before is an artist, a blind call is closed to others, and a made beat brings its note');

    // The way back: the server from before on the database the new one has written to.
    await stop(); await start(old); await everyday(p); await song(ben, 'After going back');
    const open = (await call('GET', `/v1/media/${quiet}/audio`, ben)).status === 200;
    say(`back to the old server: everything answers and people can post. It knows nothing of blind calls${open ? ', so their verses can be heard while it runs' : ''}`);
    await stop(); await start(fresh); await everyday(p);
    assert.equal((await call('GET', `/v1/media/${quiet}/audio`, ben)).body.error, 'sealed');
    say('and the new server again: all there, and the blind call is closed again');
  }

  // Leagues, from signing up to the standings.
  const { next } = await get('/v1/leagues', ana);
  for (const x of [ana, ben]) await post('/v1/leagues/acapella', x, { week: next, rounds: 1 });
  assert.equal((await get('/v1/leagues', ana)).leagues[0].counts[0], 2);
  ahead = next - Date.now() + HOUR;
  const board = await get('/v1/leagues', ana), match = board.leagues[0].match;
  assert.equal(match.against, 'ben');
  for (const x of [ana, ben]) await post(`/v1/matches/${match.id}/verse`, x, { round: 1, trackId: await song(x, 'Verse', { battle: true }) });
  const bout = `${match.id}_1`;
  say('new server: two people sign up for a league, are drawn against each other on Monday, and both verses are in');

  const ad = await get(`/v1/battles/${bout}/promote`, ana);
  assert.equal((await call('POST', `/v1/battles/${bout}/promote`, ana, { json: { request: ad.request, pushes: 1, cost: ad.cost, with: 'credits' } })).status, 402);
  await post('/v1/me/confirm', boss, { key: keyOf('boss') });
  await post('/v1/admin/credits', boss, { handle: 'ana', credits: 20 });
  for (let i = 0; i < 2; i++) await post(`/v1/battles/${bout}/promote`, ana, { request: ad.request, pushes: 1, cost: ad.cost, with: 'credits' });
  assert.equal((await get('/v1/me', ana)).user.credits, 20 - ad.cost, 'asked twice, paid once');
  await put(`/v1/spotlights/${bout}`, boss, { json: {} });
  const air = await get('/v1/battle-radio', judges[0]);
  assert.deepEqual([air.sponsored, air.spotlight], [bout, bout]);
  await post(`/v1/pitches/${t.ana}`, ana);
  assert.equal((await get('/v1/pitches', boss)).tracks.length, 1);
  assert.equal((await call('GET', '/v1/pitches', ana)).status, 403);
  say('new server: Battle Radio plays the round, a place is paid for once, the team picks it, and a song is pitched');

  const { battle } = await get(`/v1/battles/${bout}`, judges[0]);
  for (const j of judges) {
    for (const side of ['by', 'to']) {
      await post(`/v1/battles/${bout}/heard`, j, { side, ms: 0 });
      ahead += battle.need[side] + 5000;
      await post(`/v1/battles/${bout}/heard`, j, { side, ms: battle.need[side] });
    }
    await post(`/v1/battles/${bout}/vote`, j, { side: 'by' });
  }
  ahead += 7 * DAY;
  const over = await get('/v1/leagues', judges[0]), rows = [...over.leagues[0].standings, ...over.leagues[0].last];
  assert.deepEqual(rows.map((r) => [r.points, r.played]).sort(), [[0, 1], [3, 1]]);
  say('new server: three people vote, the week ends, and the standings say 3 points and 0');

  await post('/v1/me/confirm', ben, { key: keyOf('ben') });
  const bye = await call('DELETE', '/v1/me', ben);
  assert.equal(bye.status, 200, JSON.stringify(bye.body));
  assert.equal((await call('GET', p.face)).status, 404);
  await get('/v1/leagues', ana); await get('/v1/battle-radio', ana);
  await stop();
  const left = sql(fresh, `SELECT (SELECT COUNT(*) FROM league_entries WHERE artist = '${ben.id}') + (SELECT COUNT(*) FROM league_verses WHERE artist = '${ben.id}') + (SELECT COUNT(*) FROM playlist_pitches WHERE artist = '${ben.id}') n`)[0].n;
  assert.equal(left, 0);
  say('new server: somebody deletes the account in the middle of it, and nothing of theirs is left in the leagues');
  console.log('REHEARSAL all good');
} catch (e) {
  console.log(`REHEARSAL FAILED after step ${step}: ${e.stack || e}`);
  if (running) console.log(running.log.join('').slice(-1500));
  process.exitCode = 1;
} finally {
  await stop();
  rmSync(dir, { recursive: true, force: true });
}
