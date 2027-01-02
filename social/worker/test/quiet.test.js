// Quiet pages: what they do, and above all where they never turn up.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { FakeR2, oggOpus } from './fakes.js';
import { wrongCounts } from './counts.js';
import { makeKeys } from '../../../web/public/js/hold.js';
import { sweepQuiet } from '../src/quiet.js';

const DAY = 86400_000, { locks } = await makeKeys();
const words = (r) => new TextDecoder().decode(r.body);

async function home(vars = {}) {
  const w = world({ FAMILY_PAGES: 'true', SAFETY_DESK: 'true', HOLD: new FakeR2(), HOLD_PUBLIC_KEY: locks, ...vars });
  const boss = await w.user('boss'); w.lockOwner();
  const mum = await w.user('mumofkay'), other = await w.user('other');
  w.advance(10 * DAY);
  const fresh = () => w.env.DB.db.prepare(`UPDATE sessions SET confirmed_at = ?`).run(w.now());
  fresh();
  const invite = (handle, on = true) => w.post('/v1/admin/quiet', boss, { handle, on });
  const make = async (u = mum, name = 'Little Comet') => (await w.post('/v1/quiet/pages', u, { name, look: 2 })).body.page;
  const song = async (page, title = 'Moon Boots', more = {}, u = mum) => {
    const c = await w.post(`/v1/quiet/pages/${page.id}/songs`, u, { title, durationMs: 60_000, agreed: true, ...more });
    assert.equal(c.status, 201, JSON.stringify(c.body));
    const up = await w.call('PUT', c.body.audioUpload, { token: u.token, bytes: oggOpus(2500), headers: { 'content-type': 'audio/ogg' } });
    assert.equal(up.status, 200, JSON.stringify(up.body));
    return c.body.id;
  };
  const path = (page) => new URL(page.link).pathname;
  const mine = async (u = mum) => (await w.get('/v1/quiet', u)).body;
  const report = (p, id, why) => w.call('POST', `${p}/${id}/report`, { bytes: new TextEncoder().encode(`why=${why}`), headers: { 'content-type': 'application/x-www-form-urlencoded' } });
  return { w, boss, mum, other, fresh, invite, make, song, path, mine, report };
}

test('off without its flag, and without the safety desk', async () => {
  for (const vars of [{ FAMILY_PAGES: '' }, { SAFETY_DESK: '' }, { HOLD: undefined }]) {
    const { w, mum, invite, mine } = await home(vars);
    assert.equal((await invite('mumofkay')).status, 404);
    assert.equal((await w.post('/v1/quiet/pages', mum, { name: 'x' })).status, 404);
    assert.deepEqual(await mine(), { on: false, invited: false, pages: [] });
    assert.equal((await w.get('/v1/features')).body.quiet, false);
  }
});

test('by invitation, with the password, and with their word for it', async () => {
  const { w, mum, other, fresh, invite, make } = await home();
  assert.equal((await w.post('/v1/quiet/pages', mum, { name: 'x' })).body.error, 'not_invited');
  assert.equal((await w.post('/v1/admin/quiet', other, { handle: 'mumofkay' })).status, 404);
  assert.equal((await invite('mumofkay')).body.people[0].handle, 'mumofkay');
  const page = await make();
  assert.equal((await w.post(`/v1/quiet/pages/${page.id}/songs`, mum, { title: 'x', durationMs: 5000 })).body.error, 'agree_first');
  for (const name of ['call 555 123 4567', '@kay', 'kay.com', 'https://x.y']) assert.equal((await w.post('/v1/quiet/pages', mum, { name })).body.error, 'no_contact', name);
  await invite('other');
  assert.equal((await w.post(`/v1/quiet/pages/${page.id}/songs`, other, { title: 'x', durationMs: 5000, agreed: true })).status, 404);
  w.advance(3600_000);
  assert.equal((await w.post('/v1/quiet/pages', mum, { name: 'x' })).body.error, 'confirm_first');
  assert.equal((await w.patch(`/v1/quiet/pages/${page.id}`, mum, { link: 'new' })).body.error, 'confirm_first');
  fresh();
  await make(); await make();
  assert.equal((await w.post('/v1/quiet/pages', mum, { name: 'Four' })).body.error, 'too_many');
});

test('with the link it can be heard, and it says nothing about whose it is', async () => {
  const { w, mum, invite, make, song, path, mine } = await home({ PUBLIC_SITE_ORIGIN: 'https://deivox.win' });
  await invite('mumofkay');
  const beat = (await w.post('/v1/beats', mum, { title: 'Night Bus', durationMs: 60_000, rightsOk: true })).body;
  w.env.DB.db.exec(`UPDATE beats SET status = 'live'`);
  const page = await make(), id = await song(page, 'Moon <Boots>', { beatId: w.sql('SELECT id FROM beats').id });
  assert.ok(beat);
  assert.equal(page.link, 'https://deivox.win' + path(page));
  // An opaque random URL can coincidentally contain words. Force both here so the privacy check is reproducible.
  const key = 'KIDchild0123456789abcdefghijklmn';
  assert.equal(key.length, 32);
  w.env.DB.db.prepare('UPDATE quiet_pages SET key = ? WHERE id = ?').run(key, page.id);
  const p = path((await mine()).pages[0]);
  assert.equal(p, '/q/' + key);
  const list = await w.get(p), one = await w.get(`${p}/${id}`);
  assert.match(words(list), /Little Comet[\s\S]*Moon &lt;Boots&gt;/);
  assert.match(words(one), /on the beat “Night Bus”/);
  for (const r of [list, one, await w.get(`${p}/${id}/report`)]) {
    assert.equal(r.status, 200);
    assert.equal(r.headers.get('x-robots-tag'), 'noindex, nofollow');
    const html = words(r);
    // Only redact exact capability URLs in their intended attributes, never the visible text or metadata.
    // Reject all other link/form destinations and all non-cover/non-song media first.
    const hrefs = new Set([p, p + '/' + id, p + '/' + id + '/report']);
    const action = p + '/' + id + '/report', audio = p + '/' + id + '/audio';
    const withoutOpaqueUrls = html.replace(/\b(href|action|src)="([^"]*)"/g, (all, attr, url) => {
      if (attr === 'href') assert.ok(hrefs.has(url), 'unexpected quiet link: ' + url);
      else if (attr === 'action') assert.equal(url, action);
      else if (/^\/v1\/looks\/[0-7]$/.test(url)) return all;
      else assert.equal(url, audio);
      return attr + '="/q/opaque"';
    });
    assert.doesNotMatch(html, /mumofkay|og:|\/get"|\/u\/|\/artist\//i);
    assert.doesNotMatch(withoutOpaqueUrls, /mumofkay|og:|child|kid|\/get"|\/u\/|\/artist\//i);
    assert.match(html, /<title>Deivox<\/title>/); // what a chat shows of the link
  }
  assert.deepEqual((await w.get(`${p}/${id}/audio`)).body, oggOpus(2500));
  await w.post(`${p}/${id}/heard`);
  assert.equal((await mine()).pages[0].songs[0].plays, 1);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM plays`).n, 0);
  assert.match(words(await w.get('/v1/looks/3')), /^<svg/);
  assert.equal((await w.get('/v1/looks/8')).status, 404);
});

test('a new link ends the old one, and closing it or losing the invitation ends it too', async () => {
  const { w, mum, invite, make, song, path } = await home();
  await invite('mumofkay');
  const page = await make(), id = await song(page), first = path(page);
  const second = path((await w.patch(`/v1/quiet/pages/${page.id}`, mum, { link: 'new' })).body.page);
  assert.notEqual(first, second);
  for (const at of ['', `/${id}`, `/${id}/audio`]) assert.deepEqual([(await w.get(first + at)).status, (await w.get(second + at)).status], [404, 200], at);
  await invite('mumofkay', false);
  assert.equal((await w.get(second)).status, 404);
  await invite('mumofkay');
  assert.equal((await w.patch(`/v1/quiet/pages/${page.id}`, mum, { link: 'close' })).body.page.closed, true);
  assert.equal((await w.get(second)).status, 404);
  assert.equal((await w.get('/q/null')).status, 404);
});

test('it is nowhere else: no list, search, profile, chart, judge or team tool knows of it', async () => {
  const { w, boss, mum, other, invite, make, song } = await home();
  await invite('mumofkay');
  const page = await make(), id = await song(page);
  await w.mutual(mum, other);
  for (const path of ['/v1/feed/hot', '/v1/feed/new', '/v1/feed/following', '/v1/discover', '/v1/search?q=Moon', '/v1/search?q=Comet', '/v1/radio', '/v1/users/mumofkay', '/v1/users/mumofkay/tracks', '/v1/activity', `/v1/tracks/${id}`, `/v1/quiet/pages/${page.id}`, `/v1/quiet/songs/${id}/audio`]) {
    const r = await w.get(path, other), said = r.body instanceof Uint8Array ? words(r) : JSON.stringify(r.body);
    assert.doesNotMatch(said, /Moon Boots|Little Comet|OggS/, path);
  }
  assert.equal((await w.post('/v1/judge/next', other)).body.assignment ?? null, null);
  assert.equal((await w.get(`/v1/quiet/songs/${id}/audio`, boss)).status, 404); // nobody reported it
  assert.equal((await w.get(`/v1/quiet/songs/${id}/audio`, mum)).status, 200);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM tracks`).n, 0);
});

test('one report by the link closes the page until the team has looked', async () => {
  const { w, boss, mum, invite, make, song, path, mine, report } = await home();
  await invite('mumofkay');
  const page = await make(), p = path(page), id = await song(page); await song(page, 'Second');
  assert.match(words(await report(p, id, 'other')), /Thank you/);
  assert.equal((await w.get(p)).status, 404);
  assert.deepEqual([(await mine()).pages[0].paused, (await mine()).pages[0].link], [true, null]);
  const [q] = (await w.get('/v1/admin/reports', boss)).body.items;
  assert.deepEqual([q.targetType, q.targetId, q.preview], ['quiet_page', page.id, 'Little Comet']);
  assert.equal((await w.get(`/v1/quiet/pages/${page.id}`, boss)).body.page.songs.length, 2);
  assert.equal((await w.get(`/v1/quiet/songs/${id}/audio`, boss)).status, 200);
  assert.equal((await w.post('/v1/admin/actions', boss, { action: 'restore', targetType: 'quiet_page', targetId: page.id })).status, 200);
  assert.equal((await w.get(p)).status, 200);
  await report(p, id, 'other'); // and again, by the same link
  assert.equal((await w.get(p)).status, 404);
});

test('a safety report by the link goes to the owner alone, and the page comes back with the song', async () => {
  const { w, boss, mum, invite, make, song, path, mine, report } = await home();
  await invite('mumofkay');
  const page = await make(), p = path(page), id = await song(page); await song(page, 'Second');
  await report(p, id, 'safety');
  assert.equal((await w.get(p)).status, 404);
  for (const u of [mum, boss]) assert.equal((await w.get(`/v1/quiet/songs/${id}/audio`, u)).status, 404);
  assert.deepEqual((await mine()).pages[0].songs.map((s) => s.title), ['Second']);
  assert.equal((await w.del(`/v1/quiet/songs/${id}`, mum)).status, 404);
  const [h] = (await w.get('/v1/safety/holds', boss)).body.items;
  assert.deepEqual([h.type, h.hidden, h.copied], ['quiet', true, true]);
  await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'release' });
  assert.equal((await w.get(`${p}/${id}`)).status, 200);
  await report(p, id, 'safety');
  const [again] = (await w.get('/v1/safety/holds', boss)).body.items;
  assert.equal((await w.post(`/v1/safety/holds/${again.id}`, boss, { do: 'report', reportNo: 'CT-9' })).status, 200);
  assert.equal((await w.get(p)).status, 404);
  assert.equal(w.sql(`SELECT banned FROM users WHERE id = ?`, mum.id).banned, 1);
});

test('deleting is deleting: a song, a page, the account; and the space is given back', async () => {
  const { w, boss, mum, invite, make, song, path, report } = await home();
  await invite('mumofkay');
  const page = await make(), a = await song(page, 'A'), two = await make(mum, 'Two'), b = await song(two, 'B'), three = await make(mum, 'Three'), c = await song(three, 'C'), d = await song(three, 'D');
  assert.equal((await w.del(`/v1/quiet/songs/${a}`, mum)).status, 200);
  assert.equal((await w.del(`/v1/quiet/pages/${two.id}`, mum)).status, 200);
  assert.deepEqual(w.env.DB.db.prepare(`SELECT id FROM quiet_songs ORDER BY title`).all().map((r) => r.id), [c, d]);
  assert.equal(w.env.MEDIA.objects.size, 2);
  assert.deepEqual(wrongCounts(w.env.DB.db), []);
  // One of them is with the safety desk when the account goes.
  await report(path(three), c, 'safety');
  assert.equal((await w.del('/v1/me', mum)).status, 200);
  assert.equal(w.env.MEDIA.objects.size, 0);
  assert.deepEqual({ ...w.sql(`SELECT COUNT(*) n, MAX(title) title, (SELECT COUNT(*) FROM quiet_pages) pages, (SELECT COUNT(*) FROM quiet_people) people FROM quiet_songs`) }, { n: 1, title: '', pages: 0, people: 0 });
  assert.equal(w.env.HOLD.objects.size, 2);
  const [h] = (await w.get('/v1/safety/holds', boss)).body.items;
  assert.equal((await w.post(`/v1/safety/holds/${h.id}`, boss, { do: 'report', reportNo: 'CT-3' })).status, 200);
  assert.ok(b);
});

test('what never came through is swept, and there is a limit to a day', async () => {
  const { w, mum, invite, make, fresh } = await home();
  await invite('mumofkay');
  const page = await make(), say = () => w.post(`/v1/quiet/pages/${page.id}/songs`, mum, { title: 'x', durationMs: 5000, agreed: true });
  for (let i = 0; i < 5; i++) assert.equal((await say()).status, 201);
  assert.equal((await say()).status, 429);
  w.advance(2 * DAY); fresh();
  await sweepQuiet(w.env);
  assert.equal(w.sql(`SELECT COUNT(*) n FROM quiet_songs`).n, 0);
  assert.equal((await say()).status, 201);
});
