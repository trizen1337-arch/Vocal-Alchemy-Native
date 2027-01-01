// Every way in as it is live, at phone size: open to everybody, without Google and without mail. Then with mail.
//   node test/ways-in-browser.js chromium /tmp/look
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { start } from './serve.js';

const playwright = createRequire(import.meta.url)('playwright'), [kind = 'chromium', out] = process.argv.slice(2);
const browser = await playwright[kind].launch({ executablePath: process.env.BROWSER_AT });
const town = await start();
const demo = async (path, body = {}) => (await fetch(`http://127.0.0.1:${town.town}${path}`, { method: 'POST', body: JSON.stringify(body) })).json();
const PASS = 'four words in here';
try {
  await demo('/demo/join');
  const errors = [], open = [];
  try {
  const settled = async (p) => { for (let i = 0; i < 300 && /^http.*\/studio$/.test(p.url()); i++) { if (await p.evaluate(async () => { const { room } = await import('/js/studio/room.js'); return room.ready || !!room.failed; })) return; await p.waitForTimeout(100); } };
  const phone = async () => {
    const ctx = await browser.newContext({ ...playwright.devices[kind === 'webkit' ? 'iPhone 13' : 'Pixel 7'] }), p = await ctx.newPage(); open.push(p);
    p.setDefaultTimeout(30_000); p.on('pageerror', (e) => errors.push(e.message));
    // Joining ends in the studio, which goes on loading. Leaving in the middle stops its downloads, and WebKit calls each
    // of them an error of the page. So whoever leaves waits until it is there, or has said that it can't.
    for (const way of ['goto', 'reload']) { const go = p[way].bind(p); p[way] = async (...to) => { await settled(p); return go(...to); }; }
    return Object.assign(p, {
      say: (t) => p.getByRole('heading', { name: t, exact: true }).waitFor(),
      tap: (t) => p.getByRole('button', { name: t, exact: true }).click(),
      box: (t) => p.getByLabel(t, { exact: true }),
      shot: async (n) => { if (out) { await p.evaluate(() => document.fonts.ready); await p.screenshot({ path: `${out}/web-ways-${n}-${kind}.png` }); } },
      // Asked again and again: what waitForFunction gets from an async function is a promise, and that counts as yes.
      is: async (who) => { for (let i = 0; i < 150; i++) { if (await p.me().catch(() => null) === who) return; await p.waitForTimeout(100); } assert.fail(`${await p.me()} is in, not ${who}`); },
      me: () => p.evaluate(async () => (await import('/js/core.js')).session.me?.handle),
    });
  };
  const p = await phone();

  // The first screen: two things to do, and nothing that isn't there.
  await p.goto(`${town.url}/account`); await p.say('Join Deivox');
  await p.waitForLoadState('networkidle');
  assert.equal(await p.getByText('Google').count(), 0); assert.equal(await p.getByText('Continue with email').count(), 0);
  await p.shot('1-first');

  // Joining. The button says what it waits for, until nothing is missing.
  await p.tap('Create a username-based account');
  await p.getByRole('button', { name: 'I have an invite code' }).waitFor();
  assert.equal(await p.box('Invite code').count(), 0, 'nothing to fill in that nobody needs');
  const still = p.locator('#still-missing'), join = p.getByRole('button', { name: 'Join', exact: true });
  assert.equal(await still.innerText(), 'Still missing: a handle, a password, your whole date of birth.');
  await p.shot('2-form'); await still.scrollIntoViewIfNeeded(); await p.shot('3-form-end');
  // A stage name isn't a handle yet: it says why, and offers the nearest one.
  await p.box('Handle').fill('Walk-In The Artist'); await p.locator('#signup-handle-error').getByText('No spaces or dashes').waitFor(); await p.shot('3b-stage-name');
  await p.tap('Use walk_in_the_artist'); assert.equal(await p.box('Handle').inputValue(), 'walk_in_the_artist'); assert.equal(await p.locator('#signup-handle-error').count(), 0);
  await p.box('Handle').fill('walk_in'); await p.box('Password').fill(PASS); await p.box('Confirm password').fill(PASS);
  await p.box('Date of birth').pressSequentially('0101');
  assert.equal(await still.innerText(), 'Still missing: your whole date of birth.'); assert.ok(await join.isDisabled());
  await p.box('Date of birth').pressSequentially('1990');
  assert.equal(await still.count(), 0);
  // A handle somebody has: said at the box, and nothing typed is lost.
  await p.box('Handle').fill('sots'); await join.click(); await p.locator('#signup-handle-error').waitFor(); await p.shot('4-taken');
  assert.equal(await p.box('Password').inputValue(), PASS);
  await p.box('Handle').fill('Walk_In'); await join.click();
  await p.say('Write this down'); const code = await p.locator('.codebox').innerText(); await p.shot('5-code');
  await p.tap('I have it somewhere safe'); assert.equal(await p.me(), 'walk_in');
  await p.getByRole('button', { name: 'Feed', exact: true }).waitFor(); await p.shot('6-in');

  // Out, and back in. It opens on signing in.
  const out_ = async () => { await p.goto(`${town.url}/settings`); await p.tap('Sign out'); await p.getByRole('dialog').getByRole('button', { name: 'Sign out', exact: true }).click(); await p.is(undefined); };
  await out_();
  await p.goto(`${town.url}/account`); await p.say('Good to see you'); await p.shot('7-back');
  await p.box('Handle or email').fill('Walk_In'); await p.box('Password').fill('not that one'); await p.tap('Sign in');
  await p.getByText("That doesn't match an account. Check both boxes and try again").waitFor(); await p.shot('8-wrong');
  await p.box('Password').fill(PASS); await p.tap('Sign in');
  await p.is('walk_in');
  await p.reload(); await p.is('walk_in');

  // The password is lost: the code makes a new one, and the old one is gone.
  await out_();
  await p.goto(`${town.url}/account`); await p.say('Good to see you'); await p.tap('I lost my password'); await p.say('Get back in');
  await p.box('Handle').fill('walk_in'); await p.box('Code').fill('AAAA-AAAA-AAAA-AAAA'); await p.box('New password').fill('five other words in here'); await p.box('Confirm password').fill('five other words in here');
  await p.tap('Set the password and sign in'); await p.locator('#claim-code-error').waitFor(); await p.shot('9-recover');
  await p.box('Code').fill(code); await p.tap('Set the password and sign in'); await p.say('Write this down');
  assert.notEqual(await p.locator('.codebox').innerText(), code); await p.tap('I have it somewhere safe');
  await out_();
  await p.goto(`${town.url}/account`); await p.box('Handle or email').fill('walk_in'); await p.box('Password').fill(PASS); await p.tap('Sign in');
  await p.getByText("That doesn't match an account.").waitFor();
  await p.box('Password').fill('five other words in here'); await p.tap('Sign in');
  await p.is('walk_in');

  // An invitation goes straight to the form, with its code in it, and somebody too young hears it at the box.
  const invite = (await (await fetch(`http://127.0.0.1:${town.town}/v1/invites`, { method: 'POST', headers: { authorization: `Bearer ${town.tokens.sots}`, 'content-type': 'application/json' }, body: '{}' })).json()).code;
  const q = await phone();
  await q.goto(`${town.url}/account?invite=${invite}`);
  assert.equal(await q.box('Invite code').inputValue(), invite); await q.shot('a-invite');
  await q.box('Handle').fill('asked_in'); await q.box('Password').fill(PASS); await q.box('Confirm password').fill(PASS); await q.box('Date of birth').fill('2012-04-27');
  await q.tap('Join'); await q.locator('#signup-date-error').waitFor(); await q.shot('b-young');
  await q.box('Date of birth').fill('04/27/1992'); await q.tap('Join'); await q.say('Write this down'); await q.tap('I have it somewhere safe'); assert.equal(await q.me(), 'asked_in');

  // A page for people with an account, opened by a link: signing in leads to it.
  const r = await phone();
  await r.goto(`${town.url}/chats`); await r.say('Join Deivox'); await r.tap('Sign in'); await r.box('Handle or email').fill('asked_in'); await r.box('Password').fill(PASS); await r.tap('Sign in');
  await r.is('asked_in'); assert.equal(new URL(r.url()).pathname, '/chats');

  // With mail set up, and only then, there is the way by email. The account signs in with the address.
  await demo('/demo/join', { mail: true });
  const m = await phone();
  await m.goto(`${town.url}/account`); await m.tap('Continue with email'); await m.say('Join with your email');
  await m.box('Email').fill('New@One.test'); await m.box('Date of birth').pressSequentially('01011990'); await m.shot('c-mail'); await m.tap('Send me a code');
  await m.say('Look in your mail'); const six = /^\d{6}/.exec((await demo('/demo/join')).text)[0];
  await m.box('Six digits from the mail').fill(six === '000000' ? '000001' : '000000'); await m.tap('Next'); await m.getByText("That code isn't right").waitFor();
  await m.box('Six digits from the mail').fill(six); await m.tap('Next');
  await m.getByText('new@one.test is yours').or(m.getByText('New@One.test is yours')).waitFor(); await m.shot('d-mail-form');
  await m.box('Handle').fill('by_mail'); await m.box('Password').fill(PASS); await m.box('Confirm password').fill(PASS); await m.tap('Join'); await m.say('Write this down'); const kept = await m.locator('.codebox').innerText(); await m.tap('I have it somewhere safe');
  const n = await phone();
  await n.goto(`${town.url}/account`); await n.tap('Sign in'); await n.box('Handle or email').fill('new@one.test'); await n.box('Password').fill(PASS); await n.tap('Sign in');
  await n.is('by_mail');

  // Getting back in ends that, says so, and turns it on again for whoever says the address is theirs.
  const back = async (q, code, pass) => {
    await q.goto(`${town.url}/account`); await q.tap('Recover your account'); await q.say('Get back in');
    await q.box('Handle').fill('by_mail'); await q.box('Code').fill(code); await q.box('New password').fill(pass); await q.box('Confirm password').fill(pass); await q.tap('Set the password and sign in'); await q.say('Write this down');
  };
  const NEXT = 'five other words in here', o = await phone(); await back(o, kept, NEXT);
  await o.tap("I'm 18 or older"); // asked once on a phone that is new to the account, over everything
  await o.getByText('Signing in with new@one.test is off now').waitFor(); await o.shot('e-email-off');
  assert.ok(!(await o.evaluate(() => JSON.stringify(localStorage) + JSON.stringify(sessionStorage))).includes(NEXT), 'the password is never stored');
  await o.tap('Turn email sign-in back on'); await o.getByText('You can sign in with new@one.test and your new password.').waitFor(); await o.shot('f-email-on'); await o.tap('I have it somewhere safe');
  const l = await phone();
  await l.goto(`${town.url}/account`); await l.tap('Sign in'); await l.box('Handle or email').fill('new@one.test'); await l.box('Password').fill(NEXT); await l.tap('Sign in'); await l.is('by_mail');

  // The day's mail is used up: a username works, and the birthday typed stays.
  await demo('/demo/join', { mail: true, full: true });
  const u = await phone();
  await u.goto(`${town.url}/account`); await u.tap('Continue with email'); await u.box('Email').fill('late@one.test'); await u.box('Date of birth').fill('04/27/1992'); await u.tap('Send me a code');
  await u.getByText('No more codes can go out by mail today').waitFor(); await u.shot('g-mail-full'); await u.tap('Join with a username');
  assert.equal(await u.box('Date of birth').inputValue(), '04/27/1992'); assert.equal(await u.getByText('is yours. You can sign in with it').count(), 0);
  await u.box('Handle').fill('came_late'); await u.box('Password').fill(PASS); await u.box('Confirm password').fill(PASS); await u.tap('Join'); await u.say('Write this down'); await u.tap('I have it somewhere safe'); await u.is('came_late');
  assert.deepEqual(errors, []);
  console.log(`${kind}: every way in works`);
  } catch (e) { for (const [i, p] of open.entries()) if (out) await p.screenshot({ path: `${out}/web-ways-stopped-${i}-${kind}.png` }).catch(() => {}); throw e; }
} finally { await browser.close(); town.stop(); }
