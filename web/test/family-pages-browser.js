// The quiet pages and the safety desk in a real browser, over the demo town with both switched on.
//   node web/test/family-pages-browser.js [folder for pictures] [webkit|chromium]
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { start } from './serve.js';

const out = process.argv[2], kind = process.argv[3] || 'chromium';
const engine = createRequire(import.meta.url)('playwright')[kind];
const browser = await engine.launch({ executablePath: process.env.BROWSER_AT }), town = await start();
const SONG = fileURLToPath(new URL('../../social/worker/test/listener/songs/short.opus', import.meta.url));
try {
  const social = `http://127.0.0.1:${town.town}`;
  const page = async (who, width = 390) => {
    const c = await browser.newContext({ viewport: { width, height: 800 } });
    await c.addInitScript(() => { localStorage.setItem('dvx.flag.install', 'true'); localStorage.setItem('dvx.grown', 'true'); });
    if (who) await c.addCookies([{ name: 'deivox', value: town.tokens[who], url: town.url, httpOnly: true }]);
    const p = await c.newPage(); p.setDefaultTimeout(15_000); p.wrong = []; p.on('pageerror', (e) => p.wrong.push(e.message));
    return p;
  };
  const shot = (p, name) => out && p.screenshot({ path: `${out}/family-${name}-${kind}.png`, fullPage: true });
  const button = (p, name) => p.getByRole('button', { name, exact: true });
  const password = async (p) => { const box = p.locator('.sheet input[type=password]'); await box.waitFor(); await box.fill('test-pass-123'); await box.press('Enter'); await box.waitFor({ state: 'detached' }); };

  // Off: the owner sees that it is, and nobody else sees anything.
  const boss = await page('sots');
  await boss.goto(`${town.url}/safety`);
  await boss.getByRole('heading', { name: 'The safety desk is off' }).waitFor();
  const saved = boss.waitForEvent('download');
  await button(boss, 'Make my keys').click();
  assert.equal((await saved).suggestedFilename(), 'deivox-safety-key.pem');
  await button(boss, "Copy the server's half").waitFor();
  await shot(boss, 'desk-off');
  await boss.goto(`${town.url}/settings`);
  await boss.getByText('Blocked people').waitFor();
  assert.equal(await boss.getByText('Quiet pages').count(), 0);

  // On, and the owner lets themselves in.
  const { opens } = await (await fetch(`${social}/demo/quiet`, { method: 'POST', body: JSON.stringify({ handle: 'sots' }) })).json();
  await boss.goto(`${town.url}/settings`);
  await boss.getByText('Quiet pages').click();
  await button(boss, 'Make one').click();
  await boss.getByRole('textbox', { name: 'Stage name' }).fill('Little Comet');
  await boss.getByRole('radio', { name: 'Cover 3' }).click();
  await shot(boss, 'new-page');
  await button(boss, 'Save').click();
  await password(boss).catch(() => {}); // only where it wasn't typed in the last minutes
  await button(boss, 'Copy it').waitFor();

  // A song off this device.
  await button(boss, 'Add a song').first().click();
  const picked = boss.waitForEvent('filechooser');
  await boss.getByText('A file on this phone').click();
  await (await picked).setFiles(SONG);
  await boss.getByRole('textbox', { name: 'Title' }).fill('Moon Boots');
  const put = button(boss, 'Put it on the page');
  assert.equal(await put.isDisabled(), true);
  for (const s of ['I may share this song', 'No explicit words', 'Nothing says who or where']) await boss.getByRole('switch', { name: s }).click();
  await shot(boss, 'new-song');
  await put.click();
  await boss.getByText('Moon Boots', { exact: true }).waitFor();
  assert.equal(await boss.evaluate(() => history.state?.n), 3); // the settings, the list, the page, and the page not twice
  await shot(boss, 'page');
  assert.deepEqual(boss.wrong, []);

  // The family, without an account.
  const mine = await (await boss.request.get(`${town.url}/v1/quiet`)).json(), path = new URL(mine.pages[0].link).pathname;
  const aunt = await page(null);
  await aunt.goto(town.url + path);
  await aunt.getByRole('heading', { name: 'Little Comet' }).waitFor();
  await shot(aunt, 'link');
  await aunt.getByRole('link', { name: /Moon Boots/ }).click();
  await button(aunt, 'Play').click();
  await aunt.waitForFunction(() => document.querySelector('audio').currentTime > 0.3);
  await shot(aunt, 'link-song');
  await aunt.getByRole('link', { name: 'Something’s wrong with this' }).click();
  await shot(aunt, 'link-report');
  await button(aunt, 'It’s sexual, and about someone under 18').click();
  await aunt.getByRole('heading', { name: 'Thank you' }).waitFor();
  await aunt.goto(town.url + path);
  await aunt.getByRole('heading', { name: 'This page is closed' }).waitFor();
  assert.deepEqual(aunt.wrong, []);

  // The owner looks, with the key, and puts it back.
  await boss.goto(`${town.url}/safety`);
  await boss.getByText('A song on a quiet page').click();
  await boss.getByText('Look once, then decide').waitFor({ timeout: 5000 }).catch(() => password(boss));
  const key = boss.waitForEvent('filechooser');
  await boss.getByText('Choose your key file').click();
  await (await key).setFiles({ name: 'key.pem', mimeType: 'text/plain', buffer: Buffer.from(opens) });
  await boss.getByRole('button', { name: /The words/ }).click();
  await boss.getByText(/"title": "Moon Boots"/).waitFor();
  await boss.getByRole('button', { name: /The sound/ }).click();
  await boss.locator('.panel audio').waitFor();
  assert.equal(await boss.locator('.panel audio').evaluate((a) => a.paused), true);
  await shot(boss, 'desk-case');
  await button(boss, "It isn't that").click();
  await button(boss, 'Put it back').click();
  await boss.waitForFunction(() => !document.body.textContent.includes('Look once, then decide'));
  await aunt.goto(town.url + path);
  await aunt.getByRole('heading', { name: 'Little Comet' }).waitFor();

  // The reason stands first where people report.
  const kay = await page('kaylo');
  await kay.goto(`${town.url}/u/sots`);
  await button(kay, 'More').first().click();
  await kay.getByText('Report', { exact: true }).click();
  await kay.getByText("What's wrong with it?").waitFor();
  assert.match(await kay.locator('.sheetlist').last().innerText(), /^\s*Sexual, and about someone under 18/);
  await shot(kay, 'reason');
  assert.deepEqual(boss.wrong, []);
  console.log(`family pages and the safety desk: fine in ${kind}`);
} finally { await browser.close(); town.stop(); }
