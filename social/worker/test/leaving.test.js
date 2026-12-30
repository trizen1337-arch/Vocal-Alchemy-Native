import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { scheduled } from '../src/index.js';

// The privacy page says that what someone wrote is gone for good when they
// delete it, or their account. So: someone writes "zzmark" everywhere there is
// a box to write in, and afterwards the whole database is searched for it.

/** Every column in which the word still stands. */
function search(w) {
  const db = w.env.DB.db;
  const found = [];
  for (const { name } of db.prepare(`SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'`).all()) {
    for (const row of db.prepare(`SELECT * FROM "${name}"`).all()) for (const [k, v] of Object.entries(row)) if (typeof v === 'string' && /zzmark/i.test(v)) found.push(`${name}.${k}`);
  }
  return [...new Set(found)].sort();
}

/** Stands in for Barvis's model: whatever he keeps has their words in it. */
const AI = { run: async (m, o) => {
  if (/clef/.test(m)) return { answers: {} };
  if (/whisper/.test(m)) return { segments: [{ start: 0, end: 3, text: 'zzmark was sung here by somebody and then again tonight' }], transcription_info: { language: 'en' } };
  const say = (x) => ({ choices: [{ message: { content: JSON.stringify(x) } }] });
  if (o.messages[1].content.includes('look at again')) return say({ lines: [{ line: 1, holds: 'weak', why: 'zzmark is looked at again here' }] });
  return /^(Style|Kind of writing): "/.test(o.messages[1].content) ? say({ known: 'yes', cares: [], takes: {} }) : say({ about: 'zzmark lyrics', strong: [], weak: [{ line: 1, quote: 'zzmark lyrics are here', what: 'loose_end', why: 'It is brought up here and never comes back later on.', try: 'Let it come back near the end.' }] });
} };
const LYRICS = 'zzmark lyrics are here for all of you tonight and tomorrow\nand one more line of them to make it long enough for him';

const ok = async (r) => {
  const x = await r;
  assert.ok(x.status < 300, `${x.status} ${JSON.stringify(x.body)}`);
  return x.body;
};

test('nothing someone wrote is left in the database when they delete their account', async () => {
  const w = world({ AUTH_PEPPER: 'p'.repeat(64), AI });
  const boss = await w.user('boss');
  const u = await w.user('leaver');
  const mate = await w.user('mate');
  await w.mutual(u, mate);
  await ok(w.patch('/v1/me', u, { displayName: 'zzmark name', bio: 'zzmark bio', city: 'zzmark city', links: [{ kind: 'site', url: 'zzmark.example.com' }] }));
  const mates = await w.track(mate, 'Mine');
  await ok(w.post('/v1/admin/roles', boss, { handle: u.handle, role: 'mod' }));
  await ok(w.put('/v1/admin/editorial/' + u.handle, boss, { kind: 'permission', key: 'curator', enabled: true }));
  await ok(w.post('/v1/admin/spotlight', u, { trackId: mates, note: 'zzmark pick' }));
  await ok(w.post('/v1/admin/roles', boss, { handle: u.handle, role: 'user' }));
  const song = await w.track(u, 'zzmark song', 180_000, { description: 'zzmark #zzmarktag @mate', lyrics: LYRICS, beatCredit: 'zzmark credit', feats: ['mate'], sound: ['zzmark drill'], writing: ['zzmark raps'], goingFor: 'zzmark meant it' });
  await scheduled({}, w.env);
  assert.ok(search(w).includes('barvis_notes.result'), 'Barvis has said something about it');
  await ok(w.put(`/v1/tracks/${song}/barvis`, u, { point: 'f0' }));
  await ok(w.post(`/v1/tracks/${mates}/comments`, u, { body: 'zzmark comment @mate' }));
  await ok(w.put(`/v1/tracks/${mates}/like`, u));

  // A review they paid for, and one they wrote for the team, which stays with the artist who paid for it.
  w.env.DB.db.exec(`UPDATE users SET credits = 5000 WHERE handle IN ('leaver', 'mate')`);
  await ok(w.post(`/v1/tracks/${song}/review`, u));
  w.env.DB.db.exec(`UPDATE team_reviews SET status = 'done', by_id = '${boss.id}', kind = 'rap', said = '{"best":"zzmark line"}' WHERE user_id = '${u.id}'`);

  const beat = (await ok(w.post('/v1/beats', u, { title: 'zzmark beat', about: 'zzmark about', durationMs: 60_000, rightsOk: true }))).id;
  await ok(w.call('PUT', `/v1/beats/${beat}/audio`, { token: u.token, bytes: oggOpus(3000), headers: { 'content-type': 'audio/ogg' } }));
  await ok(w.post(`/v1/beats/${beat}/publish`, u));
  await ok(w.put(`/v1/beats/${beat}/save`, mate));

  const battle = (await ok(w.post('/v1/battles', u, { trackId: song, to: 'mate', title: 'zzmark battle' }))).battle.id;
  await ok(w.post(`/v1/battles/${battle}/answer`, mate, { trackId: mates }));
  await ok(w.post(`/v1/battles/${battle}/comments`, u, { body: 'zzmark on the battle' }));
  await ok(w.post('/v1/playlists', u, { title: 'zzmark list', about: 'zzmark about' }));
  await ok(w.post('/v1/messages/mate', u, { body: 'zzmark message' }));
  await ok(w.post('/v1/messages/leaver', mate, { body: 'an answer' }));
  await ok(w.post('/v1/messages/mate', u, { body: 'zzmark again', attach: `track:${song}` }));
  await ok(w.post('/v1/crews', u, { name: 'zzmark crew', slug: 'zzmarkcrew', about: 'zzmark about' }));
  await ok(w.post('/v1/rooms', u, { kind: 'public', name: 'zzmark room', topic: 'zzmark topic' }));
  await ok(w.post('/v1/crews', mate, { name: 'Others', slug: 'others', joining: 'ask' }));
  await ok(w.post('/v1/crews/others/request', u, { note: 'zzmark let me in' }));
  await ok(w.post('/v1/rooms/m_public/join', u));
  await ok(w.post('/v1/rooms/m_public/messages', u, { body: 'zzmark in the room' }));
  await ok(w.post('/v1/collabs', u, { partner: 'mate', title: 'zzmark together' }));
  await ok(w.post('/v1/problems', u, { id: 'p_aaaaaaaaaaaaaa', kind: 'told', what: 'zzmark problem', details: 'zzmark details', phone: 'zzmark phone' }));

  assert.ok(search(w).length > 20, `only found in ${search(w)}`);
  // A song of their own made together, and a place on somebody else's.
  const own = (await ok(w.post('/v1/shared', u, { title: 'zzmark together', needs: ['zzmark hook'] }))).song.id;
  await ok(w.post(`/v1/shared/${own}/studio`, u, { token: 'device-one' }));
  await ok(w.post(`/v1/shared/${own}/versions`, u, { token: 'device-one', base: 0, project: JSON.stringify({ tracks: [{ uid: 'x', name: 'zzmark verse', clips: [{ start: 0, length: 9, take: '' }] }], lyrics: 'zzmark in the studio' }) }));
  await ok(w.put(`/v1/shared/${own}/words`, u, { heading: 'zzmark', body: 'zzmark waits' }));
  const theirs = (await ok(w.post('/v1/shared', mate, { title: 'Ours', invite: ['leaver'] }))).song.id;
  await ok(w.post(`/v1/shared/${theirs}/join`, u, { what: 'zzmark part' })); await ok(w.put(`/v1/shared/${theirs}/words`, u, { heading: 'Verse', body: 'zzmark waits here too' }));
  // A league, a pitch, a place on Battle Radio, and a pick for the team.
  const week = (await ok(w.get('/v1/leagues', u))).next;
  for (const x of [u, mate]) await ok(w.post('/v1/leagues/acapella', x, { week, rounds: 1 }));
  await ok(w.post(`/v1/pitches/${song}`, u));
  const ad = await ok(w.get(`/v1/battles/${battle}/promote`, u));
  await ok(w.post(`/v1/battles/${battle}/promote`, u, { request: ad.request, pushes: 1, cost: ad.cost, with: 'credits' }));
  w.env.DB.db.exec(`INSERT INTO battle_spotlights VALUES (1, '${battle}', '${u.id}'); INSERT INTO league_verses VALUES ('w_x', 1, '${u.id}', '${song}')`);
  await ok(w.del('/v1/me', u));
  assert.deepEqual(search(w), []);
  for (const [table, col, left] of [['league_entries', 'artist', 0], ['league_verses', 'artist', 0], ['playlist_pitches', 'artist', 0], ['battle_spotlights', 'editor', 0], ['battle_promos', 'paid_by', 1]])
    assert.equal(w.sql(`SELECT COUNT(*) n FROM ${table} WHERE ${col} = ?`, u.id).n, left, table);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM users WHERE handle = 'leaver'`).n, 0);
  // Everyone else goes on.
  for (const path of ['/v1/activity', '/v1/pulse?detail=1', '/v1/chats', '/v1/feed/new?battles=1', '/v1/battles', '/v1/beats', '/v1/collabs', '/v1/discover', '/v1/users/mate/battles', '/v1/users/mate', '/v1/leagues', '/v1/battle-radio']) {
    for (const x of [mate, boss]) assert.equal((await w.get(path, x)).status, 200, path);
  }
});

test('what is deleted one by one is gone too', async () => {
  const w = world({ AUTH_PEPPER: 'p'.repeat(64), AI });
  await w.user('boss');
  const u = await w.user('poster');
  const mate = await w.user('mate');
  await w.mutual(u, mate);
  const mates = await w.track(mate, 'Mine');
  const song = await w.track(u, 'zzmark song', 180_000, { description: 'zzmark #zzmarktag', lyrics: LYRICS, beatCredit: 'zzmark credit', sound: ['zzmark drill'], goingFor: 'zzmark meant it' });
  await scheduled({}, w.env);
  await ok(w.put(`/v1/tracks/${song}/barvis`, u, { point: 'f0' }));
  const comment = (await ok(w.post(`/v1/tracks/${mates}/comments`, u, { body: 'zzmark comment' }))).id;
  const list = (await ok(w.post('/v1/playlists', u, { title: 'zzmark list', about: 'zzmark about' }))).playlist.id;
  await ok(w.post('/v1/messages/mate', u, { body: 'zzmark message' }));
  const said = w.sql(`SELECT id FROM messages WHERE body = 'zzmark message'`).id;
  assert.ok(search(w).length >= 8, `only found in ${search(w)}`);
  await ok(w.del(`/v1/tracks/${song}`, u));
  await ok(w.del(`/v1/comments/${comment}`, u));
  await ok(w.del(`/v1/playlists/${list}`, u));
  await ok(w.del(`/v1/dm/${said}`, u));
  assert.deepEqual(search(w), []);
});
