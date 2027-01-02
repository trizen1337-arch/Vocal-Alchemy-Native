// Real Preact/Compose-web application, real demo Worker, disposable browser context.
// No production credentials, routes or external requests are needed.
import { createRequire } from 'node:module';
import { readFile, readdir, stat } from 'node:fs/promises';
import path from 'node:path';
import { start } from '../../web/test/serve.js';
import { seed, song, takes } from '../../web/test/demosong.js';
import { allowedRequest } from './config.mjs';

const untilStudio = p => p.waitForFunction(() => import('/js/studio/room.js')
  .then(({room}) => room.ready && !!room.controls).catch(() => false), null, {timeout: 90000});
const routes = { pulse:'/', radio:'/radio', profile:'/u/kaylo', cropper:'/edit-page',
  lessons:'/lessons', library:'/studio', studio:'/studio', barvis:'/', membership:'/membership' };
const built = new Set(['library','studio','barvis']);

async function lessonRoutes(context, root, origin) {
  const dir = path.join(root,'app/src/main/assets/lessons');
  const files = await readdir(dir);
  await context.route(u => u.origin === origin && u.pathname === '/studio/assets.json',
    r => r.fulfill({json: files.map(f => ['lessons/'+f,1,0,'preview'])}));
  await context.route(u => u.origin === origin && u.pathname.startsWith('/studio/a/preview/lessons/'), async r => {
    const name = path.basename(new URL(r.request().url()).pathname);
    if (!files.includes(name)) return r.abort();
    await r.fulfill({body:await readFile(path.join(dir,name)),
      contentType:name.endsWith('.json')?'application/json':'image/webp'});
  });
}
async function enter(p, town, opt) {
  await p.goto(town.url + routes[opt.screen]);
  switch(opt.screen) {
    case 'pulse': await p.locator('.feed .song:has(.art)').first().waitFor(); break;
    case 'radio': await p.getByText('Coming up').first().waitFor(); break;
    case 'profile': await p.getByText('Gold Teeth').first().waitFor(); break;
    case 'cropper':
      await p.locator('.editpics .pick.face img').waitFor();
      await p.locator('.editpics .pick.face').click();
      await p.getByRole('dialog').getByRole('heading',{name:'Edit picture'}).waitFor();
      await p.getByRole('dialog').locator('canvas').waitFor();
      break;
    case 'lessons': await p.getByText('Each one is a few taps').waitFor(); break;
    case 'membership': await p.getByText(opt.member ? "You're a member" : 'What members get').first().waitFor(); break;
    case 'library': await untilStudio(p); await p.locator('#studio.on canvas').first().waitFor(); break;
    case 'studio':
      await untilStudio(p);
      await p.waitForFunction(() => import('/js/studio/room.js').then(({room}) => room.controls.openSong('Demo Song')));
      await p.waitForFunction(() => import('/js/studio/room.js').then(({room}) => room.controls.state() === 'song'));
      await p.locator('#studio.on canvas').first().waitFor();
      break;
    case 'barvis':
      await p.getByLabel('Make something').click();
      await p.getByText('Ask Barvis').click();
      await p.getByText("Let's go record").waitFor();
      break;
  }
}
async function signature(dir) {
  const entries = await readdir(dir,{withFileTypes:true});
  return (await Promise.all(entries.map(async e => {
    const f=path.join(dir,e.name);
    if (e.isDirectory()) return e.name === 'a' ? '' : signature(f); // generated immutable audio/art, not source
    if (!/\.(js|css|html|json|wasm)$/.test(e.name)) return '';
    return f + ':' + (await stat(f)).mtimeMs;
  }))).sort().join('|');
}
export async function preview(opt, out, root) {
  if (built.has(opt.screen)) {
    try { await stat(path.join(root,'web/public/studio/build.json')); }
    catch { throw Error('Studio bundle missing. Build once with web/studio/build.sh or use the matching local CI studio artifact.'); }
  }
  const require = createRequire(path.join(root,'web/package.json'));
  const {chromium} = require('playwright');
  let town, browser;
  const stop = () => { void browser?.close(); };
  process.once('SIGINT',stop);
  try {
    town = await start();
    const origin = new URL(town.url).origin;
    const handle = opt.screen==='cropper' ? 'kaylo' : 'sots';
    if (opt.member) {
      const res = await fetch('http://127.0.0.1:'+town.town+'/demo/member', {
        method:'POST', headers:{'content-type':'application/json'}, body:JSON.stringify({handle,days:14})
      });
      if (!res.ok) throw Error('Could not set demo membership');
    }
    browser = await chromium.launch({headless:!opt.live, executablePath:process.env.BROWSER_AT,
      args:['--no-proxy-server','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost, EXCLUDE 127.0.0.1','--enable-unsafe-swiftshader','--use-angle=swiftshader','--use-fake-ui-for-media-stream','--use-fake-device-for-media-stream']});
    const context = await browser.newContext({viewport:{width:opt.width,height:opt.height},
      deviceScaleFactor:1,hasTouch:opt.width<1000,serviceWorkers:'block'});
    await context.route('**/*', r => allowedRequest(r.request().url(),origin) ? r.continue() : r.abort());
    if (context.routeWebSocket) await context.routeWebSocket('**/*', ws => ws.close());
    await context.addInitScript(({lessons}) => {
      localStorage.setItem('dvx.grown','true');
      localStorage.setItem('deivox.studio.paw.quietReminder','false');
      if (lessons) localStorage.setItem('dvx.lessons','true');
    },{lessons:opt.screen==='lessons'});
    if (opt.screen==='lessons') await lessonRoutes(context,root,origin);
    await context.addCookies([{name:'deivox',value:town.tokens[handle],url:town.url,httpOnly:true}]);
    const p = await context.newPage();
    const errors=[];
    p.on('pageerror',e=>errors.push(e.message));
    p.setDefaultTimeout(30000);
    if (['library','studio'].includes(opt.screen)) {
      await p.goto(town.url+'/credits');
      await p.getByText('Built on PAW').waitFor();
      await p.evaluate(seed,{song,takes});
    }
    async function render() {
      errors.length=0;
      await enter(p,town,opt);
      await p.evaluate(() => document.fonts.ready);
      await p.waitForTimeout(500);
      const shot = async name => {
        if (errors.length) throw Error(errors.join('\n'));
        await p.screenshot({path:path.join(out,name+'.png'),animations:'disabled'});
      };
      await shot(opt.screen);
      if (opt.screen==='lessons') {
        await p.locator('.lessonrow').first().click();
        await p.locator('.lessonsteps img').first().waitFor();
        await p.locator('.lessonsteps img').first().evaluate(i=>i.decode());
        await shot('lessons-step');
      }
      if (opt.screen==='barvis') {
        const box=p.getByRole('dialog').getByRole('textbox');
        await box.fill('how do i earn credits');
        await box.press('Enter');
        await p.getByText("That's not what I meant").waitFor();
        await shot('barvis-answer');
      }
      console.log('Rendered', opt.screen, opt.width+'x'+opt.height);
    }
    await render();
    if (opt.live) {
      console.log('Local preview:',town.url,'— save public CSS/JS to reload; close the browser or Ctrl+C to stop.');
      let previous=await signature(path.join(root,'web/public'));
      while (!p.isClosed() && browser.isConnected()) {
        await new Promise(ok=>setTimeout(ok,750));
        try {
          const next=await signature(path.join(root,'web/public'));
          if(next!==previous){previous=next; await render();}
        } catch(e){console.error('Reload failed:',e.message);}
      }
    }
  } finally { process.removeListener('SIGINT',stop); await browser?.close(); town?.stop(); }
}
