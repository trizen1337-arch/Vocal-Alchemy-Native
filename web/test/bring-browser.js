// xvfb-run -a node test/bring-browser.js firefox chromium webkit
import assert from 'node:assert/strict';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { song, takes, seed } from './demosong.js';
import { openFirst, line, FIRST, MINE } from './songs.js';

const [old, fresh] = await Promise.all([start({ port: 18781 }), start({ port: 18782 })]);
try {
  for (const kind of process.argv.length > 2 ? process.argv.slice(2) : ['chromium']) {
    try { await run(kind); }
    catch (e) { console.error(kind, e); process.exitCode = 1; }
  }
} finally { old.stop(); fresh.stop(); }

async function run(kind) {
  const browser = await playwright[kind].launch(kind === 'chromium' ? { args: ['--enable-unsafe-swiftshader', '--use-angle=swiftshader'] } : kind === 'firefox' ? { headless: !process.env.DISPLAY, firefoxUserPrefs: { 'media.cubeb.backend': 'dummy' } } : {});
  try {
    const ctx = await browser.newContext({ viewport: { width: 412, height: 868 }, hasTouch: true });
    ctx.on('page', p => p.on('pageerror', e => console.error(e.message)));
    const page = await ctx.newPage();
    page.setDefaultTimeout(30000);
    const bridge = '/v1/bring';
    await page.goto(old.url + '/app.css');
    await page.evaluate(seed, { song: { ...song, lyrics: 'Here we are' }, takes });
    await page.evaluate(async () => {
      localStorage.setItem('dvx.recovery', 'secret');
      localStorage.setItem('dvx.shuffle', 'true');
      const open = name => new Promise(resolve => {
        const r = indexedDB.open(name, 1);
        r.onupgradeneeded = () => ['files', 'notes', 'mixes', 'outbox'].forEach(s => r.result.createObjectStore(s));
        r.onsuccess = () => resolve(r.result);
      });
      const db = await open('deivox');
      for (const s of db.objectStoreNames) db.transaction(s, 'readwrite').objectStore(s).put(s, 'id');
      db.close();
      const d = await open('deivox-studio');
      const tx = d.transaction(['names', 'bytes'], 'readwrite');
      const path = '/Documents/VocalAlchemyAlpha/Demo Song/mixdowns';
      tx.objectStore('names').add({ id: 501, dir: true, path, size: 0, time: 1 });
      tx.objectStore('names').add({ id: 502, dir: false, path: path + '/mix.wav', size: 262144, time: 1 });
      const b = tx.objectStore('bytes');
      const r = b.get([106, 0]);
      r.onsuccess = () => b.add(r.result, [502, 0]);
      await new Promise(resolve => { tx.oncomplete = resolve; });
      d.close();
      // release/beta7 and the base commit ship identical sw.js.
      await navigator.serviceWorker.register('/sw.js');
      await navigator.serviceWorker.ready;
    });
    await page.goto(fresh.url + '/app.css');
    await page.evaluate(async () => {
      await navigator.serviceWorker.register('/sw.js');
      await navigator.serviceWorker.ready;
    });
    const url = fresh.url + bridge;
    const res = await page.goto(url);
    assert.equal(res.headers()['cross-origin-opener-policy'], 'unsafe-none');
    assert.equal(res.headers()['cross-origin-embedder-policy'], undefined);
    assert.equal(res.headers()['cache-control'], 'no-store');
    await page.evaluate(() => { window.open = () => null; });
    await page.locator('button').click();
    await page.getByText(/Allow popups/).waitFor();
    async function begin() {
      await page.goto(url);
      await page.evaluate(() => {
        const original = window.open;
        window.open = (...args) => (window.popup = original(...args));
      });
      const popup = page.waitForEvent('popup');
      await page.locator('button').click();
      const p = await popup;
      await p.getByText(/Waiting posts/).waitFor();
      assert.ok(await p.evaluate(() => !!navigator.serviceWorker.controller));
      await page.evaluate(run => {
        const event = new MessageEvent('message', { origin: 'https://wrong.example',
          data: { type: 'plan', run, seq: 0, value: [] } });
        Object.defineProperty(event, 'source', { value: window.popup });
        dispatchEvent(event);
      }, new URL(p.url()).hash.slice(1));
      return p;
    }
    const projects = () => page.evaluate(async () => {
      const d = await new Promise(resolve => { const r = indexedDB.open('deivox-studio'); r.onsuccess = () => resolve(r.result); });
      const rows = await new Promise(resolve => { const r = d.transaction('names').objectStore('names').getAll(); r.onsuccess = () => resolve(r.result); });
      d.close();
      return rows.filter(f => f.path.endsWith('/project.json')).map(f => f.path);
    });
    for (const mode of ['full', 'interrupt', 'first', 'repeat']) {
      const p = await begin();
      if (mode === 'full') await page.evaluate(() => { Object.defineProperty(navigator, 'storage', { value: { estimate: async () => ({ quota: 1, usage: 0 }) } }); });
      if (mode === 'interrupt') await p.evaluate(() => {
        addEventListener('message', e => { if (e.data.seq === 4) window.close(); });
      });
      await p.locator('button').click();
      await page.getByText(mode === 'full' ? /not enough space/ : mode === 'interrupt' ? /window closed/ : /1 song copied/).waitFor();
      await p.close();
      assert.equal((await projects()).length, mode === 'repeat' ? 2 : mode === 'first' ? 1 : 0);
      console.log(kind, mode);
    }
    assert.ok((await projects())[1].includes('Demo Song (2)'));
    assert.deepEqual(await page.evaluate(async () => {
      const d = await new Promise(resolve => { const r = indexedDB.open('deivox'); r.onsuccess = () => resolve(r.result); });
      const values = await Promise.all(['notes','files','mixes','outbox'].map(s => new Promise(resolve => {
        const r = d.transaction(s).objectStore(s).count(); r.onsuccess = () => resolve(r.result);
      })));
      d.close();
      return [...values, localStorage.getItem('dvx.recovery'), localStorage.getItem('dvx.shuffle'), (await (await caches.match('/')).text()).includes('Bring my songs')];
    }), [1, 1, 1, 0, null, 'true', false]);
    await page.evaluate(() => { localStorage.setItem('dvx.grown', 'true'); localStorage.setItem('deivox.studio.paw.quietReminder', 'false'); });
    await page.goto(fresh.url + '/dev/as/sots?to=/studio');
    await page.getByText('Bring my songs from the old address').waitFor();
    await page.waitForFunction(async () => {
      const { room } = await import('/js/studio/room.js');
      if (room.failed) throw Error(room.failed);
      return room.ready;
    }, null, { timeout: 60000 });
    assert.deepEqual(await page.evaluate(async () => (await (await import('/js/studio/shelf.js')).mixes()).map(m => m.lyrics)), ['Here we are', 'Here we are']);
    await page.waitForTimeout(2000);
    if (kind === 'firefox') {
      await line(page, false); await page.waitForTimeout(300);
      await page.mouse.click(...MINE);
      await page.waitForTimeout(900);
      await page.mouse.click(...FIRST);
      await page.waitForFunction(async () => (await import('/js/studio/room.js')).room.controls.state() === 'song');
      await line(page, true); await page.waitForTimeout(2500);
      await page.mouse.click(261, 805);
      await page.waitForTimeout(500);
    } else {
      await openFirst(page);
      await page.touchscreen.tap(261, 805);
    }
    await page.waitForFunction(async () => {
      const { host } = (await import('/js/studio/room.js')).room;
      if (!host.node || host.ctx.state !== 'running') return false;
      if (!window.meter) { window.meter = host.ctx.createAnalyser(); host.node.connect(window.meter); }
      const buffer = new Float32Array(window.meter.fftSize);
      window.meter.getFloatTimeDomainData(buffer);
      return buffer.some(x => Math.abs(x) > 0.001);
    });
    console.log(kind, 'opened and played');
  } finally {
    await browser.close();
  }
}
