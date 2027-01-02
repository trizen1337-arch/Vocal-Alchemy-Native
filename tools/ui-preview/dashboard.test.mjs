import {test} from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,mkdir,writeFile,readFile,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import http from 'node:http';
import {startDashboard} from './dashboard.mjs';
import {captureOptions,captureDir,manifest,readCapture,importCapture} from './captures.mjs';

test('phone dashboard serves guarded actual demo and fixture selection', {timeout:90000}, async()=>{
  const s=await startDashboard({port:0});
  try{
    const local=s.url, get=p=>fetch(local+p,{redirect:'manual'});
    const dash=await get('/__preview/');
    assert.equal(dash.status,200);assert.match(await dash.text(),/Developer preview/);
    assert.match(dash.headers.get('content-security-policy'),/frame-src 'self'/);
    const js=await get('/__preview/dashboard.js');assert.equal(js.status,200);
    assert.match(await js.text(),/gh workflow run dx-ui-preview.yml/);
    const badHost=await new Promise((ok,no)=>http.get(local+'/__preview/',{headers:{host:'example.invalid'}},r=>{r.resume();ok(r.statusCode)}).on('error',no));
    assert.equal(badHost,403);
    const foreign=await fetch(local+'/__preview/launch?screen=pulse',{method:'POST',headers:{origin:'https://deivox.win'}});
    assert.equal(foreign.status,403);
    const launch=async (screen,member=0)=>fetch(local+'/__preview/launch?'+new URLSearchParams({screen,member}),{method:'POST',headers:{origin:local}});
    assert.equal((await launch('bogus')).status,400);
    const auth=await launch('pulse',1);assert.equal(auth.status,200);
    assert.deepEqual(await auth.json(),{route:'/?dxpreview=pulse'});
    const cookie=auth.headers.get('set-cookie').split(';')[0];
    const page=await get('/?dxpreview=pulse');
    assert.match(await page.text(),/\/__preview\/bootstrap.mjs/);
    assert.match(page.headers.get('content-security-policy'),/frame-ancestors 'self'/);
    assert.match(page.headers.get('permissions-policy'),/microphone=\(\)/);
    const membership=async()=> (await (await fetch(local+'/v1/membership',{headers:{cookie}})).json()).membership;
    assert.ok((await membership()).until);
    await launch('pulse');assert.ok(!(await membership()).until);
    assert.equal((await get('/sw.js')).status,403);
    assert.equal((await get('/dev/as/sots?to=https://deivox.win')).status,404);
    assert.equal((await get('/v1/google/start')).status,403);
    const meta=await (await get('/__preview/status')).json();assert.equal(typeof meta.studio,'boolean');assert.match(meta.version,/^[a-f0-9]{64}$/);
    const q='/__preview/captures?mode=android&screen=../bad&size=phone';assert.equal((await get(q)).status,400);
    assert.equal((await get('/__preview/image?name=..%2Fsecret.png&phase=before')).status,400);
    const crop=await launch('cropper');assert.equal(crop.status,200);assert.deepEqual(await crop.json(),{route:'/edit-page?dxpreview=cropper'});
  }finally{s.stop();}
});
test('capture import preserves phase, commit and validates PNG/manifests',async()=>{
  const root=await mkdtemp(path.join(tmpdir(),'dx-preview-test-'));
  try{
    const source=path.join(root,'artifact');await mkdir(source);
    // 1x1 real PNG; no UI screenshot is represented by this fixture.
    const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aZ1sAAAAASUVORK5CYII=','base64');
    await writeFile(path.join(source,'pulse.png'),png);
    const opt=captureOptions('android','pulse','phone','after'),sha='a'.repeat(40);
    await manifest(source,opt,sha);
    const out=await importCapture(root,source);assert.equal(out,captureDir(root,opt));
    assert.deepEqual(await readFile(path.join(out,'pulse.png')),png);
    assert.equal((await readCapture(out,opt)).m.commit,sha);
    await assert.rejects(readCapture(out,{...opt,phase:'before'}));
    const m=JSON.parse(await readFile(path.join(source,'capture.json'),'utf8'));m.files=['../secret.png'];
    await writeFile(path.join(source,'capture.json'),JSON.stringify(m));
    await assert.rejects(importCapture(root,source),/Invalid capture manifest/);
  }finally{await rm(root,{recursive:true,force:true});}
});
