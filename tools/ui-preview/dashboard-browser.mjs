// Browser e2e for CI: actual demo app framed in the mobile dashboard.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import {startDashboard} from './dashboard.mjs';
const require=createRequire(fileURLToPath(new URL('../../web/package.json',import.meta.url)));
const {chromium}=require('playwright');
let town,browser;
try{
  town=await startDashboard({port:0});
  browser=await chromium.launch({executablePath:process.env.BROWSER_AT,args:['--no-proxy-server','--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost, EXCLUDE 127.0.0.1']});
  const context=await browser.newContext({viewport:{width:390,height:844},hasTouch:true,serviceWorkers:'block'});
  const external=[];
  await context.route('**/*',r=>{
    if(new URL(r.request().url()).origin!==town.url){external.push(r.request().url());return r.abort();}
    return r.continue();
  });
  const page=await context.newPage();page.setDefaultTimeout(30000);
  await page.goto(town.url+'/__preview/');
  await page.getByRole('button',{name:'Open web preview'}).click();
  await page.locator('#status[data-state=ready]').waitFor();
  await page.frameLocator('iframe').locator('.feed .song .art').first().waitFor();
  const frame=page.frames().find(f=>f!==page.mainFrame());
  assert.equal(await frame.evaluate(()=>innerWidth),412);
  await page.locator('#screen').selectOption('radio');
  await page.locator('#size').selectOption('tablet');
  await page.getByRole('button',{name:'Open web preview'}).click();
  await page.frameLocator('iframe').getByText('Coming up').first().waitFor();
  assert.equal(await page.frames().find(f=>f!==page.mainFrame()).evaluate(()=>innerWidth),800);
  await page.locator('#screen').selectOption('cropper');
  await page.locator('#size').selectOption('phone');
  await page.getByRole('button',{name:'Open web preview'}).click();
  await page.frameLocator('iframe').getByRole('dialog').locator('canvas').waitFor();
  assert.deepEqual(external,[]);
  console.log('Dashboard mobile browser: real Pulse, Radio, cropper and two viewports passed');
}finally{await browser?.close();town?.stop();}
