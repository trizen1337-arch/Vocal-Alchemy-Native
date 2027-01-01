// Takes the pictures of the lessons for under 18 (app/src/main/assets/lessons/young) over the invented demo
// town, with the place to tap in each. docs/lessons.md says how they become the lessons' pictures.
//   node web/test/young-tour.js /tmp/pictures
import path from 'node:path';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { oggOpus } from '../../social/worker/test/fakes.js';
import { start } from './serve.js';

const { chromium } = createRequire(import.meta.url)('playwright'), [out] = process.argv.slice(2);
await mkdir(out, { recursive: true });
const town = await start(), browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--no-sandbox'] });
const call = async (method, p, token, body) => { const r = await fetch(`http://127.0.0.1:${town.town}${p}`, { method, headers: { ...(token && { authorization: `Bearer ${token}` }), 'content-type': 'application/json' }, body: body && JSON.stringify(body) }), d = await r.json(); if (!r.ok) throw new Error(`${method} ${p} ${r.status} ${JSON.stringify(d)}`); return d; };
const boss = town.tokens.sots, steps = [];
await call('POST', '/demo/ages', boss, {}); await call('POST', '/demo/shop', boss, { site: town.url }); await call('POST', '/demo/room', null, {});
const born = new Date(); born.setUTCFullYear(born.getUTCFullYear() - 14); born.setUTCDate(1);
const { code } = await call('POST', '/v1/invites', boss, { uses: 3 });
const join = async (handle, displayName, mail) => {
  const { token } = await call('POST', '/v1/signup', null, { handle, displayName, key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: born.toISOString().slice(0, 10) });
  await call('POST', '/v1/me/young/parent', token, { email: mail });
  const key = /#k=([\w-]+)/.exec((await call('GET', '/demo/mail')).text)[1];
  await call('POST', '/v1/parent/say', null, { key, agreed: true, words: '2', mayPost: true, mayChat: true });
  const { version } = await call('GET', '/v1/community-rules'); await call('POST', '/v1/me/rules', token, { version, accepted: true });
  return token;
};
const kid = await join('kidcomet', 'Kid Comet', 'mum@home.test');
// Somebody else their age has songs out.
const friend = await join('junebug', 'June Bug', 'dad@home.test');
for (const title of ['Cloud Nine Bounce', 'Paper Planes at Noon']) {
  const { audioUpload } = await call('POST', '/v1/young/songs', friend, { title, durationMs: 154_000, agreed: true });
  const r = await fetch(`http://127.0.0.1:${town.town}${audioUpload}`, { method: 'PUT', headers: { authorization: `Bearer ${friend}`, 'content-type': 'audio/ogg' }, body: oggOpus(2500) }); if (!r.ok) throw new Error(`upload ${r.status}`);
}
const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, deviceScaleFactor: 2, hasTouch: true });
await ctx.addInitScript(() => { localStorage.setItem('dvx.flag.install', 'true'); localStorage.setItem('dvx.chatSafe', 'true'); });
await ctx.addCookies([{ name: 'deivox', value: kid, url: town.url, httpOnly: true }]);
// The lessons are there, as they are with the studio built.
const lessons = new URL('../../app/src/main/assets/lessons/', import.meta.url);
await ctx.route('**/studio/assets.json', (r) => r.fulfill({ json: ['lessons.json', 'young.json'].map((f) => [`lessons/${f}`, 1, 0, 'x']) }));
await ctx.route('**/studio/a/x/lessons/*', async (r) => r.fulfill({ body: await readFile(new URL(path.basename(new URL(r.request().url()).pathname), lessons)), contentType: 'application/json' }));
const page = await ctx.newPage(); page.setDefaultTimeout(15_000);
const btn = (name, exact = true) => page.getByRole('button', { name, exact }).locator('visible=true').first(), bar = (name) => page.locator('nav.bottombar').getByRole('button', { name, exact: true });
/** One picture, and where its circles go. [by] makes a circle that much wider than what is tapped. */
const shot = async (id, at, by = 0) => {
  await page.evaluate(() => document.fonts.ready); await page.waitForTimeout(700);
  const boxes = []; for (const l of [at].flat()) { const b = await l.boundingBox(); boxes.push([b.x - by, b.y - by, b.width + 2 * by, b.height + 2 * by].map(Math.round)); }
  await page.screenshot({ path: path.join(out, `${id}.png`) }); steps.push({ id, boxes }); console.log('SHOT', id, JSON.stringify(boxes));
};
try {
  await page.goto(`${town.url}/`); await page.locator('article.card.song').first().waitFor();
  const card = page.locator('article.card.song').first();
  await shot('find-1', card.locator('.disc'), 6);
  await shot('find-2', card.locator('.like')); await card.locator('.like').click();
  await shot('find-3', page.getByRole('tab', { name: 'Kept', exact: true }), -2);
  await shot('flag-1', card.getByRole('button', { name: /^Report / })); await card.getByRole('button', { name: /^Report / }).click();
  await shot('flag-2', btn('It scares me, or bullies somebody')); await btn('It scares me, or bullies somebody').click(); await page.getByText('Thank you. We got it').waitFor(); await btn('Done').click();
  await page.waitForTimeout(600); await shot('flag-3', btn('Stay safe'));
  await shot('first-1', bar('Make something').or(btn('Make something')).first()); await btn('Make something').click();
  await shot('first-2', page.getByRole('button', { name: /^Make a beat/ })); await page.keyboard.press('Escape'); await page.waitForTimeout(500);
  await shot('you-1', bar('Me'), -2); await bar('Me').click(); await page.locator('.tile').first().waitFor();
  await shot('you-2', [page.locator('.tile').nth(2), page.locator('.tile').nth(3)]);
  await shot('you-3', page.getByRole('tab', { name: 'Account', exact: true }), -2);
  // A song made here: a tone of two seconds under a name.
  await page.goto(`${town.url}/young-post`);
  const wav = Buffer.alloc(44 + 88200 * 2); wav.write('RIFF', 0); wav.writeUInt32LE(36 + 176400, 4); wav.write('WAVEfmt ', 8); wav.writeUInt32LE(16, 16); wav.writeUInt16LE(1, 20); wav.writeUInt16LE(1, 22); wav.writeUInt32LE(44100, 24); wav.writeUInt32LE(88200, 28); wav.writeUInt16LE(2, 32); wav.writeUInt16LE(16, 34); wav.write('data', 36); wav.writeUInt32LE(176400, 40);
  for (let i = 0; i < 88200; i++) wav.writeInt16LE(Math.round(8000 * Math.sin(i / 20)), 44 + i * 2);
  const [pick] = await Promise.all([page.waitForEvent('filechooser'), page.getByRole('button', { name: /file/i }).first().click()]); await pick.setFiles({ name: 'First Light.wav', mimeType: 'audio/wav', buffer: wav });
  const title = page.getByLabel('Title', { exact: true }); await title.fill('First Light'); await page.evaluate(() => document.activeElement.blur());
  { const t = await title.boundingBox(); await shot('post-1', { boundingBox: async () => ({ x: t.x - 10, y: t.y - 34, width: t.width + 20, height: t.height + 42 }) }); }
  const three = page.getByRole('switch'); for (let i = 0; i < 3; i++) await three.nth(i).click();
  { const a = await three.nth(0).boundingBox(), z = await three.nth(2).boundingBox(); await shot('post-2', [{ boundingBox: async () => ({ x: a.x, y: a.y, width: a.width, height: z.y + z.height - a.y }) }, btn('Post it')]); }
  // The chat, with a grown-up in it.
  const { rooms } = await call('GET', '/v1/young/rooms', kid), room = rooms[0].id;
  const other = Object.entries(town.tokens).find(([h]) => h !== 'sots');
  await call('POST', `/v1/rooms/${room}/join`, other[1], {}).catch(() => {});
  for (const body of ['New beat is up if anybody wants to write to it', 'Who made the hook on that last one?', 'You sound really young, are you?']) await call('POST', `/v1/rooms/${room}/messages`, other[1], { body }).catch((e) => console.log('SAID', e.message));
  await page.goto(`${town.url}/`); await shot('chat-1', bar('Chat'), -2); await bar('Chat').click(); await page.locator('.bubble').first().waitFor();
  const words = page.getByLabel('Message', { exact: true }); await words.fill('Anyone need a hook?'); await shot('chat-2', [page.locator('.inputbar label'), btn('Send')]); await btn('Send').click(); await page.getByText('Anyone need a hook?', { exact: true }).waitFor();
  await words.fill('Add me on snap'); await btn('Send').click(); await page.getByText(/^Leave out links/).waitFor(); await shot('chat-3', page.locator('.toast'), 4);
  await words.fill(''); await page.locator('.toast').click();
  const odd = page.locator('.bub', { hasText: 'You sound really young, are you?' }); await shot('report-1', odd, 4); await odd.click();
  await shot('report-2', btn('Report it')); await btn('Report it').click();
  await shot('report-3', btn('It asks who I am or where I live')); await btn('It asks who I am or where I live').click();
  await shot('report-4', btn(/^Hide everything from /));
  console.log('DID all');
} catch (e) { console.log('FAIL', String(e.stack).slice(0, 900)); await page.screenshot({ path: path.join(out, 'failed.png') }); process.exitCode = 1; } finally {
  await writeFile(path.join(out, 'marks.json'), JSON.stringify({ size: [412, 868], lessons: [{ id: 'young', title: '', steps }] })); await browser.close(); town.stop();
}
