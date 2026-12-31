// Open a saved audio track, resize to desktop, drag without a long press,
// then inspect the persisted clip so a timeline pan cannot pass this test.
import assert from 'node:assert/strict';
import * as playwright from 'playwright';
import { start } from './serve.js';
import { openFirst } from './songs.js';
import { seed, song, takes } from './demosong.js';
const kind = process.argv[2] || 'chromium';
const browser = await playwright[kind].launch(kind === 'chromium' ? {args:['--enable-unsafe-swiftshader','--use-angle=swiftshader']} : {});
const town = await start();
const page = await browser.newPage({viewport:{width:412,height:868},hasTouch:true,deviceScaleFactor:2});
try {
  await page.addInitScript(() => {localStorage.setItem('dvx.grown','true');localStorage.setItem('deivox.studio.paw.quietReminder','false');});
  await page.goto(town.url + '/dev/as/sots?to=/credits');
  await page.getByText('Built on PAW').waitFor();
  await page.evaluate(seed,{song,takes});
  await page.goto(town.url + '/studio');
  await page.waitForSelector('#studio.on canvas',{timeout:90000});
  await page.waitForTimeout(2500);
  await openFirst(page);
  await page.setViewportSize({width:1280,height:800});
  await page.waitForTimeout(1500);
  await page.screenshot({path:'/tmp/clip-before.png'});
  // The song begins beside the track names (168 px and a small gap), so its first clip is just right of them.
  await page.mouse.move(218,128);
  await page.mouse.down();
  await page.mouse.move(368,128,{steps:8});
  await page.mouse.up();
  await page.screenshot({path:'/tmp/clip-after.png'});
  const before = song.tracks[0].clips[0];
  // Asked again and again from here: a wait in the page takes the promise of an answer for a yes.
  const moved = () => page.evaluate(async (old) => {
    const store = (await import('/js/studio/room.js')).room.host.store;
    const data = await store.bytes('/Documents/VocalAlchemyAlpha/Demo Song/project.json');
    const clip = JSON.parse(new TextDecoder().decode(data)).tracks[0].clips.find(c=>c.id === old.id);
    return clip && clip.start > old.start && clip.srcStart === old.srcStart && clip.length === old.length;
  },before);
  for (const t = Date.now(); !(await moved()); await page.waitForTimeout(300)) assert.ok(Date.now() - t < 20_000, 'the clip moved and is saved so');
  console.log('Audio clip moved and retained its source trim and length');
  assert.equal(await page.locator('#studio.on').count(),1);
} finally { await browser.close(); town.stop(); }
