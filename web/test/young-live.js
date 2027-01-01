// The whole way of somebody of 14 on the test website, as on an Android phone: every box tapped and typed in, the
// parent's page, the chat filter, and the account deleted at the end. Only ever the test server.
//   node web/test/young-live.js
// The one who runs it puts an invitation and the parent's link into the test database: both come from the commit, so that
// nothing that opens a door stands here. A real mail goes to Deivox's own contact address.
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { mkdir } from 'node:fs/promises';
import { chromium, devices } from 'playwright';

const SITE = 'https://deivox-staging.risingsunresell.workers.dev', sha = process.env.GITHUB_SHA, out = '/tmp/look';
const invite = `T${sha.slice(0, 7)}`.toUpperCase(), key = `teen-${sha}`, handle = `tt_${sha.slice(0, 7)}`, password = randomBytes(9).toString('hex');
await mkdir(out, { recursive: true });
const browser = await chromium.launch();
const phone = async () => { const c = await browser.newContext({ ...devices['Pixel 7'], locale: 'en-US', timezoneId: 'America/Detroit' }); const p = await c.newPage(); p.setDefaultTimeout(30_000); p.on('pageerror', (e) => console.log('PAGE ERROR', e.message)); return p; };
const say = (...x) => console.log('YOUNG', ...x), shot = (p, n) => p.screenshot({ path: `${out}/web-${n}.png` });
const kid = await phone();
try {
  await kid.goto(`${SITE}/account?invite=${invite}`);
  say('place', await kid.evaluate(async () => JSON.stringify((await (await fetch('/v1/features')).json()).ages ?? null)));
  const join = kid.getByRole('button', { name: 'Join', exact: true }), still = async () => (await kid.locator('#still-missing').count()) ? kid.locator('#still-missing').innerText() : '-';
  const type = async (label, text) => { const box = kid.getByLabel(label, { exact: true }); await box.tap(); await box.pressSequentially(text, { delay: 30 }); say(`after ${label}: Join ${await join.isDisabled() ? 'grey' : 'ready'}; ${await still()}`); };
  await type('Handle', handle); await type('Artist name', 'Test Teen'); await type('Password', password); await type('Confirm password', password);
  const born = kid.getByLabel('Date of birth'), typed = (await born.getAttribute('type')) !== 'date', year = new Date().getUTCFullYear();
  const birthday = async (age) => { if (typed) { await born.fill(''); await born.tap(); await born.pressSequentially(`0101${year - age}`, { delay: 30 }); } else await born.fill(`${year - age}-01-01`); };
  await birthday(14);
  say(`birthday ${typed ? 'typed' : 'from the calendar'}: Join ${await join.isDisabled() ? 'grey' : 'ready'}; ${await still()}`);
  await join.scrollIntoViewIfNeeded(); await shot(kid, 'form');
  assert.equal(await join.isDisabled(), false, 'a filled form can be sent');
  const wrote = kid.getByRole('heading', { name: 'Write this down' }), refused = kid.locator('.wrong').first();
  await join.tap(); await wrote.or(refused).first().waitFor();
  // Some states are closed to 13 to 15, and the machine this runs on may stand in one.
  if (!await wrote.count()) { say('at 14:', await refused.innerText()); await birthday(16); await join.tap(); await wrote.or(refused).first().waitFor(); if (!await wrote.count()) throw new Error(`at 16: ${await refused.innerText()}`); }
  say('joined; the Android beta is offered:', await kid.getByRole('button', { name: 'Optional Android beta' }).count());
  await kid.getByRole('button', { name: 'I have it somewhere safe', exact: true }).tap();
  await shot(kid, 'ask'); await kid.getByLabel('Their email address').tap(); await kid.getByLabel('Their email address').fill('deivox.mod@gmail.com');
  await kid.getByRole('button', { name: 'Send it', exact: true }).tap();
  await kid.getByText('We wrote to your parent or guardian', { exact: true }).waitFor();
  say('the mail went out'); await shot(kid, 'waiting');
  const parent = await phone(), wants = parent.getByText(`@${handle} wants to join Deivox`, { exact: true });
  for (let i = 0; i < 40 && !await wants.count(); i++) { await parent.goto('about:blank'); await parent.goto(`${SITE}/parent#k=${key}`); await parent.waitForTimeout(6000); }
  await wants.waitFor(); say('the parent\'s page is open');
  for (const s of [/May post songs/, /May use the chat/, 'All of this is right, and I say yes']) await parent.getByRole('switch', { name: s }).tap();
  await shot(parent, 'parent');
  await parent.getByRole('button', { name: 'Say yes', exact: true }).tap(); await parent.getByText(/^You said yes on/).waitFor(); say('the parent said yes');
  await kid.getByRole('button', { name: 'Look again', exact: true }).tap();
  await kid.getByRole('tab', { name: 'Picked', exact: true }).waitFor(); await kid.waitForTimeout(1500);
  say('tabs:', (await kid.locator('nav.bottombar button').allInnerTexts()).join(', ')); await shot(kid, 'songs');
  await kid.getByRole('button', { name: 'How it works', exact: true }).tap(); await kid.locator('.lessonrow').first().waitFor(); say('lessons:', await kid.locator('.lessonrow').count()); await shot(kid, 'lessons'); await kid.locator('.lessonrow').nth(1).tap(); await kid.getByRole('heading', { name: 'Tap the message.' }).waitFor(); await kid.waitForTimeout(1500); await shot(kid, 'lesson'); await kid.goto(`${SITE}/`); await kid.getByRole('tab', { name: 'Picked', exact: true }).waitFor();
  const bar = kid.locator('nav.bottombar'), write = async (t) => { await kid.getByLabel('Message', { exact: true }).tap(); await kid.getByLabel('Message', { exact: true }).fill(t); await kid.getByRole('button', { name: 'Send', exact: true }).tap(); };
  await bar.getByRole('button', { name: 'Chat', exact: true }).tap();
  await kid.getByRole('button', { name: 'Got it, open the chat', exact: true }).tap();
  await write('add me on snap'); await kid.waitForTimeout(2500); await shot(kid, 'rules');
  const rules = kid.getByRole('button', { name: 'Accept house rules', exact: true });
  if (await rules.count()) { say('house rules asked first'); await rules.tap(); await rules.waitFor({ state: 'detached' }); await write('add me on snap'); await kid.waitForTimeout(2500); await shot(kid, 'refused'); }
  say('after "add me on snap":', JSON.stringify((await kid.locator('body').innerText()).match(/Leave out links[^\n]*/)?.[0] ?? 'nothing said'));
  await write('anyone need a hook?'); await kid.waitForTimeout(3000);
  const room = await kid.locator('main').innerText(); await shot(kid, 'chat');
  say('in the chat: snap', /add me on snap/.test(room), 'hook', /anyone need a hook\?/.test(room));
  assert.ok(/anyone need a hook\?/.test(room) && !/^add me on snap$/m.test(room));
  await parent.reload(); await parent.goto('about:blank'); await parent.goto(`${SITE}/parent#k=${key}`);
  await parent.getByRole('button', { name: 'Delete the account', exact: true }).tap(); await parent.getByRole('button', { name: 'Delete it all', exact: true }).tap();
  await parent.getByText('Deleted', { exact: true }).first().waitFor(); say('deleted. All of it works');
} catch (e) { await shot(kid, 'failed'); say('FAILED', e.message.split('\n').slice(0, 3).join(' | ')); process.exitCode = 1; } finally { await browser.close(); }
