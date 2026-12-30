// Editing an existing picture and a banner, and placing a new one, in a real
// browser over the demo town. No live server or account is touched.
//   node web/test/picture-editor.js [webkit|chromium]
import assert from 'node:assert/strict';
import * as playwright from 'playwright';
import { start } from './serve.js';

const [kind = 'webkit'] = process.argv.slice(2);
const browser = await playwright[kind].launch(kind === 'chromium' ? { executablePath: process.env.BROWSER_AT } : {});
const town = await start();
const errors = [];
const wait = (ms) => new Promise((ok) => setTimeout(ok, ms));

function guard(page) {
  page.on('pageerror', (e) => errors.push(`${page.url()}: ${e.message}`));
  page.setDefaultTimeout(12_000);
}

async function canvasUrl(dialog) {
  return dialog.locator('canvas').evaluate((c) => c.toDataURL());
}

async function canvasChangedFrom(dialog, before) {
  await dialog.locator('canvas').evaluate((c, old) => new Promise((ok, no) => {
    const began = performance.now();
    const check = () => {
      if (c.toDataURL() !== old) return ok();
      if (performance.now() - began > 5_000) return no(new Error('the preview did not change'));
      setTimeout(check, 20);
    };
    check();
  }), before);
}

async function canvasChanges(dialog, action) {
  const before = await canvasUrl(dialog);
  await action();
  await canvasChangedFrom(dialog, before);
  return canvasUrl(dialog);
}

async function openEditor(page, which) {
  await page.locator(`.editpics .pick.${which}`).click();
  const dialog = page.getByRole('dialog');
  const title = which === 'face' ? 'Edit picture' : 'Edit banner';
  await dialog.getByRole('heading', { name: title }).waitFor();
  await dialog.evaluate(async (el) => {
    let last = null;
    for (let i = 0; i < 40; i++) {
      await new Promise((ok) => requestAnimationFrame(() => requestAnimationFrame(ok)));
      const r = el.getBoundingClientRect(), now = `${r.x},${r.y},${r.width},${r.height}`;
      if (now === last) return;
      last = now;
    }
  });
  return dialog;
}

async function pictureSrc(page, which) {
  const img = page.locator(`.editpics .pick.${which} img`);
  return img.evaluate(async (i) => {
    await i.decode();
    return { src: i.getAttribute('src'), width: i.naturalWidth, height: i.naturalHeight };
  });
}

async function closeDialog(dialog) {
  await dialog.getByRole('button', { name: 'Cancel', exact: true }).click();
  await dialog.waitFor({ state: 'hidden' });
}

async function pointerGesture(dialog, type, points) {
  await dialog.locator('.cutter').evaluate((el, { type, points }) => {
    const r = el.getBoundingClientRect();
    const at = (x, y) => ({ clientX: r.left + x * r.width, clientY: r.top + y * r.height });
    const fire = (name, p, id) => el.dispatchEvent(new PointerEvent(name, {
      bubbles: true, cancelable: true, pointerId: id, pointerType: type, isPrimary: id === 1, button: 0, buttons: 1, ...at(p.x, p.y),
    }));
    for (const step of points) step.forEach((p, i) => fire(p.name, p, i + 1));
  }, { type, points });
}

async function newPicture(page) {
  const data = await page.evaluate(() => {
    const c = document.createElement('canvas');
    c.width = 300;
    c.height = 150;
    const g = c.getContext('2d');
    g.fillStyle = '#e04a3a';
    g.fillRect(0, 0, 150, 150);
    g.fillStyle = '#3a6ee0';
    g.fillRect(150, 0, 150, 150);
    return c.toDataURL('image/png').split(',')[1];
  });
  return { name: 'wide.png', mimeType: 'image/png', buffer: Buffer.from(data, 'base64') };
}

async function phoneAvatar() {
  const ctx = await browser.newContext({
    viewport: { width: 412, height: 924 }, deviceScaleFactor: 2, hasTouch: true,
    isMobile: kind === 'chromium' || undefined,
    userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Mobile/15E148 Safari/604.1',
  });
  await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch { /* not a page */ } });
  const page = await ctx.newPage();
  guard(page);
  await page.goto(`${town.url}/dev/as/kaylo?to=/edit-page`);
  await page.getByText('Artist name').waitFor();
  await page.locator('.editpics .pick.face img').waitFor();
  const old = await pictureSrc(page, 'face');

  const puts = [];
  let hold = null;
  await page.route('**/v1/me/avatar', async (route) => {
    const req = route.request();
    if (req.method() !== 'PUT') return route.continue();
    puts.push(req.postDataBuffer());
    if (hold) {
      const h = hold;
      hold = null;
      h.started();
      if (h.gate) await h.gate;
      return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ error: 'server_down', message: 'Could not keep that picture' }) });
    }
    return route.continue();
  });

  let dialog = await openEditor(page, 'face');
  assert.equal(await dialog.getByText("This is the saved picture. Parts trimmed before can't be brought back.").count(), 1);
  assert.deepEqual(await dialog.locator('canvas').evaluate((c) => [c.width, c.height]), [256, 256]);
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), true);
  assert.equal(await dialog.getByRole('slider', { name: 'Zoom' }).getAttribute('aria-valuetext'), '100%');

  await canvasChanges(dialog, () => dialog.getByRole('button', { name: 'Rotate right', exact: true }).tap());
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), false);
  await canvasChanges(dialog, () => dialog.getByRole('button', { name: 'Rotate left', exact: true }).tap());
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), true);

  const initial = await canvasUrl(dialog);
  await pointGesturePhase(dialog, 'touch', 'pinch');
  await canvasChangedFrom(dialog, initial);
  assert.ok(Number(await dialog.getByRole('slider', { name: 'Zoom' }).inputValue()) > 1.5, 'a two-finger pinch zooms in');
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), false);

  const pinched = await canvasUrl(dialog);
  await pointGesturePhase(dialog, 'touch', 'drag');
  await canvasChangedFrom(dialog, pinched);

  await dialog.getByRole('button', { name: 'Reset', exact: true }).tap();
  await page.waitForFunction(() => document.querySelector('.sheet input[type=range]')?.value === '1');
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), true);

  await closeDialog(dialog);
  assert.equal(puts.length, 0, 'cancel uploads nothing');
  assert.equal((await pictureSrc(page, 'face')).src, old.src);
  assert.equal(await page.evaluate(async (u) => (await fetch(u)).status, old.src), 200);

  dialog = await openEditor(page, 'face');
  await canvasChanges(dialog, () => dialog.getByRole('button', { name: 'Rotate right', exact: true }).tap());
  let started;
  const began = new Promise((ok) => { started = ok; });
  let release;
  hold = { started, gate: new Promise((ok) => { release = ok; }) };
  await dialog.getByRole('button', { name: 'Save', exact: true }).tap();
  await began;
  assert.equal(await dialog.getByRole('button', { name: 'Saving', exact: true }).isDisabled(), true);
  await page.keyboard.press('Escape');
  await page.locator('.veil').dispatchEvent('click');
  await wait(80);
  assert.equal(await dialog.isVisible(), true, 'a sheet stays open while saving');
  release();
  await page.getByRole('status').filter({ hasText: 'Could not keep that picture' }).waitFor();
  assert.equal(await dialog.getByRole('button', { name: 'Save', exact: true }).isDisabled(), false);
  assert.equal(await dialog.isVisible(), true);
  await closeDialog(dialog);
  assert.equal(puts.length, 1);
  assert.equal((await pictureSrc(page, 'face')).src, old.src);
  assert.equal(await page.evaluate(async (u) => (await fetch(u)).status, old.src), 200);

  dialog = await openEditor(page, 'face');
  await canvasChanges(dialog, () => dialog.getByRole('button', { name: 'Rotate right', exact: true }).tap());
  await dialog.getByRole('button', { name: 'Save', exact: true }).tap();
  await dialog.waitFor({ state: 'hidden' });
  await page.getByRole('status').filter({ hasText: 'Changed' }).waitFor();
  assert.equal(puts.length, 2);
  const sent = puts.at(-1);
  if (sent) {
    assert.ok(sent.length > 2 && sent[0] === 0xff && sent[1] === 0xd8, 'a JPEG goes up');
    assert.ok(sent.length <= 700 * 1024, 'the JPEG fits the server limit');
  }
  await page.waitForFunction((before) => document.querySelector('.editpics .pick.face img')?.getAttribute('src') !== before, old.src);
  const saved = await pictureSrc(page, 'face');
  assert.deepEqual([saved.width, saved.height], [512, 512]);

  dialog = await openEditor(page, 'face');
  await dialog.getByRole('button', { name: 'Save', exact: true }).tap();
  await dialog.waitFor({ state: 'hidden' });
  assert.equal(puts.length, 2, 'saving an unchanged existing picture uploads nothing');

  await ctx.close();
  console.log(`Picture editor phone path passed in ${kind}.`);
}

async function pointGesturePhase(dialog, type, phase) {
  if (phase === 'pinch') {
    await pointerGesture(dialog, type, [
      [{ name: 'pointerdown', x: 0.35, y: 0.5 }, { name: 'pointerdown', x: 0.65, y: 0.5 }],
      [{ name: 'pointermove', x: 0.25, y: 0.5 }, { name: 'pointermove', x: 0.75, y: 0.5 }],
      [{ name: 'pointerup', x: 0.25, y: 0.5 }, { name: 'pointerup', x: 0.75, y: 0.5 }],
    ]);
  } else {
    await pointerGesture(dialog, type, [
      [{ name: 'pointerdown', x: 0.5, y: 0.5 }],
      [{ name: 'pointermove', x: 0.65, y: 0.58 }],
      [{ name: 'pointerup', x: 0.65, y: 0.58 }],
    ]);
  }
}

async function desktopBanner() {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 1 });
  await ctx.addInitScript(() => { try { localStorage.setItem('dvx.grown', 'true'); } catch { /* not a page */ } });
  const page = await ctx.newPage();
  guard(page);
  await page.goto(`${town.url}/dev/as/sots?to=/edit-page`);
  await page.getByText('Artist name').waitFor();
  await page.locator('.editpics .pick.banner img').waitFor();
  const old = await pictureSrc(page, 'banner');
  const file = await newPicture(page);

  const puts = [];
  await page.route('**/v1/me/banner', async (route) => {
    if (route.request().method() === 'PUT') puts.push(route.request().postDataBuffer());
    return route.continue();
  });

  let dialog = await openEditor(page, 'banner');
  assert.deepEqual(await dialog.locator('canvas').evaluate((c) => [c.width, c.height]), [750, 280]);
  const cutter = dialog.locator('.cutter');
  const zoom = dialog.getByRole('slider', { name: 'Zoom' });
  await cutter.focus();
  await canvasChanges(dialog, () => page.keyboard.press(']'));
  await canvasChanges(dialog, () => page.keyboard.press('['));
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), true);
  await canvasChanges(dialog, () => page.keyboard.press('+'));
  assert.ok(Number(await zoom.inputValue()) > 1.09);
  await canvasChanges(dialog, () => page.keyboard.press('ArrowRight'));

  const box = await cutter.boundingBox();
  const cx = box.x + box.width / 2, cy = box.y + box.height / 2;
  await canvasChanges(dialog, async () => {
    await page.mouse.move(cx, cy);
    await page.mouse.down();
    await page.mouse.move(cx + 70, cy + 20, { steps: 4 });
    await page.mouse.up();
  });
  const beforeWheel = Number(await zoom.inputValue());
  await canvasChanges(dialog, async () => {
    await page.mouse.move(cx, cy);
    await page.mouse.wheel(0, -300);
  });
  assert.ok(Number(await zoom.inputValue()) > beforeWheel + 0.1, 'a wheel zooms');

  await dialog.getByRole('button', { name: 'Reset', exact: true }).click();
  await page.waitForFunction(() => document.querySelector('.sheet input[type=range]')?.value === '1');
  assert.equal(await dialog.getByRole('button', { name: 'Reset', exact: true }).isDisabled(), true);
  await closeDialog(dialog);
  assert.equal(puts.length, 0);
  assert.equal((await pictureSrc(page, 'banner')).src, old.src);

  dialog = await openEditor(page, 'banner');
  const [chooser] = await Promise.all([
    page.waitForEvent('filechooser'),
    dialog.getByText('Choose another', { exact: true }).click(),
  ]);
  await chooser.setFiles(file);
  await dialog.getByRole('heading', { name: 'Place it' }).waitFor();
  assert.equal(await dialog.getByText("This is the saved picture. Parts trimmed before can't be brought back.").count(), 0);
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await dialog.waitFor({ state: 'hidden' });
  await page.getByRole('status').filter({ hasText: 'Changed' }).waitFor();
  assert.equal(puts.length, 1);
  const sent = puts[0];
  if (sent) {
    assert.ok(sent.length > 2 && sent[0] === 0xff && sent[1] === 0xd8, 'a JPEG goes up');
    assert.ok(sent.length <= 700 * 1024, 'the JPEG fits the server limit');
  }
  await page.waitForFunction((before) => document.querySelector('.editpics .pick.banner img')?.getAttribute('src') !== before, old.src);
  const saved = await pictureSrc(page, 'banner');
  assert.deepEqual([saved.width, saved.height], [1500, 560]);

  dialog = await openEditor(page, 'banner');
  await dialog.getByRole('button', { name: 'Save', exact: true }).click();
  await dialog.waitFor({ state: 'hidden' });
  assert.equal(puts.length, 1, 'saving an unchanged existing banner uploads nothing');

  await ctx.close();
  console.log(`Picture editor desktop path passed in ${kind}.`);
}

try {
  await phoneAvatar();
  await desktopBanner();
  assert.deepEqual(errors, []);
} finally {
  await browser.close();
  town.stop();
}
