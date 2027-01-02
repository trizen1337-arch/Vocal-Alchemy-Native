// Local synthetic accounts only; no live service or migration.
// BROWSER_AT=/usr/bin/chromium node web/test/young-browser.js
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { keyOf } from '../../social/worker/test/harness.js';
import { readFileSync, readdirSync } from 'node:fs';
import { start } from './serve.js';

const lessonsAt = new URL('../../app/src/main/assets/lessons/', import.meta.url), lessonFiles = readdirSync(lessonsAt, { recursive: true }).filter((f) => f.includes('.'));

const { chromium } = createRequire(import.meta.url)('playwright');
const town = await start();
let browser;
try {
  browser = await chromium.launch({ executablePath: process.env.BROWSER_AT, args: ['--no-sandbox'] });
  const base = 'http://127.0.0.1:' + town.town;
  async function api(method, path, token, body) {
    const r = await fetch(base + path, { method, headers: { ...(token ? { authorization: 'Bearer ' + token } : {}), ...(body ? { 'content-type': 'application/json' } : {}) }, ...(body ? { body: JSON.stringify(body) } : {}) });
    const data = await r.json();
    assert.ok(r.ok, method + ' ' + path + ': ' + r.status + ' ' + JSON.stringify(data));
    return data;
  }
  async function page(token, width = 390) {
    const c = await browser.newContext({ viewport: { width, height: 844 } });
    await c.addInitScript(() => { localStorage.setItem('dvx.flag.install', 'true'); localStorage.setItem('dvx.grown', 'true'); });
    if (token) await c.addCookies([{ name: 'deivox', value: token, url: town.url, httpOnly: true }]);
    // The studio isn't built here: the lessons come from the app's own folder.
    await c.route('**/studio/assets.json', (r) => r.fulfill({ json: lessonFiles.map((f) => [`lessons/${f}`, 1, 0, 'x']) }));
    await c.route('**/studio/a/x/lessons/**', (r) => { const f = new URL(r.request().url()).pathname.split('/lessons/')[1]; return r.fulfill({ body: readFileSync(new URL(f, lessonsAt)), contentType: f.endsWith('json') ? 'application/json' : 'image/webp' }); });
    const p = await c.newPage();
    p.setDefaultTimeout(12000);
    return p;
  }
  const shot = async (p, name) => { if (process.env.SHOTS) { await p.waitForTimeout(500); await p.screenshot({ path: `${process.env.SHOTS}/web-${name}.png` }); } };
  const boss = town.tokens.sots;
  assert.equal((await api('GET', '/v1/shelf')).on, false);
  await api('POST', '/demo/ages', boss, { plain: true });
  await api('POST', '/demo/shop', boss, { site: town.url }); // Lock the demo owner.
  const guest = await page(null);
  await guest.goto(town.url + '/shelf');
  await guest.getByText('No songs here yet', { exact: true }).waitFor();
  const born = new Date(); born.setUTCFullYear(born.getUTCFullYear() - 16); born.setUTCDate(1);
  const { code } = await api('POST', '/v1/invites', boss, { uses: 1 });
  const member = await api('POST', '/v1/signup', null, { handle: 'synthetic_youth', key: keyOf('test-pass-123'), inviteCode: code, dateOfBirth: born.toISOString().slice(0, 10) });
  assert.equal(member.user.young.state, 'parent');
  const kid = await page(member.token);
  await kid.goto(town.url + '/');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  assert.equal(await kid.locator('nav.bottombar button.baritem').count(), 3);
  for (const name of ['Studio', 'Feed', 'Me']) await kid.locator('nav.bottombar').getByRole('button', { name, exact: true }).waitFor();
  await shot(kid, 'ask');
  // A direct URL must not make an adult screen appear.
  await kid.goto(town.url + '/chats');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  await kid.goto(town.url + '/collab/new');
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  await api('POST', '/demo/ages', boss, { plain: true });
  // The young one gives an address. What would have gone there holds the link.
  await kid.reload();
  await kid.getByLabel('Their email address').fill('mum@home.test');
  await kid.getByRole('button', { name: 'Send it', exact: true }).click();
  await kid.getByText('We wrote to your parent or guardian', { exact: true }).waitFor();
  const mail = await api('GET', '/demo/mail');
  assert.equal(mail.to, 'mum@home.test');
  const link = new URL(/https?:\S+/.exec(mail.text)[0]);
  // The parent has no account, and opens it on a phone of their own.
  const parent = await page(null);
  await parent.goto(town.url + link.pathname + link.hash);
  await parent.getByText('@synthetic_youth wants to join Deivox', { exact: true }).waitFor();
  assert.ok(!parent.url().includes('k='), 'the key left the address bar');
  // A phone loads the tab again when somebody comes back to it.
  await parent.reload();
  await parent.getByText('@synthetic_youth wants to join Deivox', { exact: true }).waitFor();
  const late = await page(null);
  await late.goto(town.url + '/parent#k=' + 'x'.repeat(43));
  await late.getByText("This link doesn't work any more", { exact: true }).waitFor();
  // No connection is no reason to call a link dead.
  await late.route('**/v1/parent/look', (x) => x.abort());
  await late.reload();
  await late.getByText("Didn't load", { exact: true }).waitFor();
  const yes = parent.getByRole('button', { name: 'Say yes', exact: true });
  assert.equal(await yes.isDisabled(), true);
  await parent.getByRole('switch', { name: 'All of this is right, and I say yes' }).click();
  await yes.click();
  await parent.getByText(/^You said yes on/).waitFor();
  await kid.getByRole('button', { name: 'Look again', exact: true }).click();
  await kid.getByRole('tab', { name: 'Picked', exact: true }).waitFor();
  const bar = kid.locator('nav.bottombar');
  await bar.getByRole('button', { name: 'Feed', exact: true }).click();
  await kid.getByRole('tab', { name: 'New', exact: true }).click();
  // A song looks as it does for grown-ups, and what plays is under the page.
  const card = kid.locator('article.card.song').first();
  await card.waitFor();
  await shot(kid, 'feed');
  await card.getByRole('button', { name: /^Keep / }).click();
  await card.getByRole('button', { name: /^Don't keep / }).waitFor();
  await kid.getByRole('button', { name: 'Make something', exact: true }).click();
  await kid.getByText('A new song in the studio', { exact: true }).waitFor();
  assert.equal(await kid.getByText('Find a beat', { exact: true }).count(), 0);
  assert.equal(await kid.getByText('Ask Barvis', { exact: true }).count(), 0);
  await shot(kid, 'plus');
  await kid.keyboard.press('Escape');
  // Their own lessons, from the top of the feed: staying safe and reporting come first, and joining or judging isn't there.
  await kid.getByRole('button', { name: 'How it works', exact: true }).click();
  await kid.locator('.lessonrow').first().waitFor();
  assert.deepEqual((await kid.locator('.lessonrow .title').allInnerTexts()).slice(0, 3), ['Stay safe on Deivox', 'Report a message, hide somebody', 'Report a song']);
  assert.equal(await kid.getByText('Judge songs, get judged', { exact: true }).count(), 0);
  await shot(kid, 'lessons');
  await kid.locator('.lessonrow').first().click();
  await kid.getByRole('heading', { name: 'Never say who you are or where you live.' }).waitFor();
  await shot(kid, 'lesson-safe');
  for (let n = 2; n <= 4; n++) { await kid.getByRole('button', { name: 'Next', exact: true }).click(); await kid.getByText(`Step ${n} of 4`, { exact: true }).waitFor(); }
  await kid.getByText(/call or text 988/).waitFor();
  await kid.getByRole('button', { name: 'Next lesson', exact: true }).click();
  await kid.getByRole('heading', { name: 'Tap the message.' }).waitFor();
  await kid.waitForTimeout(600); await shot(kid, 'lesson-report');
  await kid.goto(town.url + '/');
  const adult = await page(boss);
  await adult.goto(town.url + '/');
  await adult.locator('article.card.song').first().waitFor();
  await shot(adult, 'grown');
  assert.equal(await bar.getByRole('button', { name: 'Chat', exact: true }).count(), 0);
  await bar.getByRole('button', { name: 'Me', exact: true }).click();
  assert.equal(await kid.getByRole('button', { name: 'Post a song', exact: true }).count(), 0);
  // Both switched on by the parent.
  await parent.getByRole('switch', { name: /May post songs/ }).click();
  await parent.getByRole('switch', { name: /May post songs/, checked: true }).waitFor();
  await parent.getByRole('switch', { name: /May use the chat/ }).click();
  await parent.getByRole('switch', { name: /May use the chat/, checked: true }).waitFor();
  await kid.reload();
  await bar.getByRole('button', { name: 'Me', exact: true }).click();
  await kid.getByRole('button', { name: 'Post a song', exact: true }).waitFor();
  await shot(kid, 'me');
  const { version } = await api('GET', '/v1/community-rules');
  await api('POST', '/v1/me/rules', member.token, { version, accepted: true });
  await api('POST', '/demo/room', null, {});
  await bar.getByRole('button', { name: 'Chat', exact: true }).click();
  // What keeps them safe comes before the first look at the chat, and not again.
  await kid.getByText('Before you chat', { exact: true }).waitFor();
  assert.equal(await kid.getByLabel('Message', { exact: true }).count(), 0);
  await shot(kid, 'before');
  await kid.getByRole('button', { name: 'Got it, open the chat', exact: true }).click();
  await kid.getByLabel('Message', { exact: true }).fill('add me on snap');
  await kid.getByRole('button', { name: 'Send', exact: true }).click();
  await kid.getByText(/Leave out links, phone numbers/).waitFor();
  await kid.getByLabel('Message', { exact: true }).fill('Anyone need a hook?');
  await kid.getByRole('button', { name: 'Send', exact: true }).click();
  await kid.getByText('Anyone need a hook?', { exact: true }).first().waitFor();
  await kid.waitForTimeout(3500); await shot(kid, 'chat'); await shot(parent, 'parent');
  // A grown-up says something odd: two taps report it, and a third makes them go away.
  const { rooms } = await api('GET', '/v1/young/rooms', member.token), [, adultToken] = Object.entries(town.tokens).find(([h]) => h !== 'sots');
  await api('POST', `/v1/rooms/${rooms[0].id}/join`, adultToken, {});
  await api('POST', `/v1/rooms/${rooms[0].id}/messages`, adultToken, { body: 'You sound really young, are you?' });
  await kid.reload(); await bar.getByRole('button', { name: 'Chat', exact: true }).click();
  await kid.locator('.bub', { hasText: 'You sound really young, are you?' }).click();
  await shot(kid, 'message');
  await kid.getByRole('button', { name: 'Report it', exact: true }).click();
  await kid.getByRole('button', { name: 'It asks who I am or where I live', exact: true }).click();
  await kid.getByText('Thank you. We got it', { exact: true }).waitFor();
  await kid.getByText(/tell your parent or another grown-up you trust.*Call 911/).waitFor();
  await shot(kid, 'reported');
  await kid.getByRole('button', { name: /^Hide everything from / }).click();
  await kid.locator('.bub', { hasText: 'You sound really young, are you?' }).waitFor({ state: 'detached' });
  // And taken back.
  await parent.getByRole('button', { name: 'Take back my yes', exact: true }).click();
  await parent.getByRole('button', { name: 'Take it back', exact: true }).click();
  await parent.getByText('Taken back', { exact: true }).first().waitFor();
  await kid.reload();
  await bar.getByRole('button', { name: 'Feed', exact: true }).click();
  await kid.getByText('Ask a parent or guardian', { exact: true }).waitFor();
  // Joining by email, now that the demo town sends some. Under 18 goes on with a username, before any mail.
  const lastMail = (await api('GET', '/demo/mail')).to;
  const fresh = await page(null);
  await fresh.goto(town.url + '/account');
  await fresh.getByRole('button', { name: 'Continue with email', exact: true }).click();
  await fresh.getByLabel('Email', { exact: true }).fill('new@home.test');
  await fresh.getByLabel('Date of birth').fill(born.toISOString().slice(0, 10));
  await fresh.getByRole('button', { name: 'Send me a code', exact: true }).click();
  await fresh.getByText(/Under 18, join with a username/).waitFor();
  assert.equal((await api('GET', '/demo/mail')).to, lastMail);
  await fresh.locator('.accountform').getByText('Back', { exact: true }).click();
  await fresh.getByRole('button', { name: 'Continue with email', exact: true }).click();
  await fresh.getByLabel('Email', { exact: true }).fill('new@home.test');
  await fresh.getByLabel('Date of birth').fill('1990-01-01');
  await fresh.getByRole('button', { name: 'Send me a code', exact: true }).click();
  await fresh.getByText('Look in your mail', { exact: true }).waitFor();
  await fresh.getByLabel('Six digits from the mail').fill(/^\d{6}/.exec((await api('GET', '/demo/mail')).text)[0]);
  await fresh.getByRole('button', { name: 'Next', exact: true }).click();
  await fresh.getByText(/new@home.test is yours/).waitFor();
  await fresh.getByLabel('Handle', { exact: true }).fill('by_mail');
  for (const k of ['Password', 'Confirm password']) await fresh.getByLabel(k, { exact: true }).fill('a long password here');
  await fresh.getByLabel('Invite code', { exact: true }).fill((await api('POST', '/v1/invites', boss, { uses: 1 })).code);
  await fresh.getByRole('button', { name: 'Join', exact: true }).click();
  await fresh.getByRole('heading', { name: 'Write this down' }).waitFor();
  console.log('Youth browser: shelf, restricted routes, the link in the mail, both switches, the filtered chat, revocation and joining by email passed.');
} finally {
  await browser?.close();
  town.stop();
}
