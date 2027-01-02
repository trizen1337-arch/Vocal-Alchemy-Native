import {test} from 'node:test';
import assert from 'node:assert/strict';
import { dimensions, options, allowedRequest, screens, androidTests } from './config.mjs';
test('phone, tablet, desktop and custom viewport',()=>{
  assert.deepEqual(dimensions('phone'),[412,868]);
  assert.deepEqual(dimensions('tablet'),[800,1100]);
  assert.deepEqual(dimensions('desktop'),[1280,800]);
  assert.deepEqual(dimensions('360x640'),[360,640]);
  for(const bad of ['1x1','2401x800','../foo','constructor','1280X800']) assert.throws(()=>dimensions(bad));
});
test('validates selection and isolates phase and membership',()=>{
  assert.equal(options(['web','pulse','phone','after','--live','--member']).member,true);
  assert.equal(options(['android','studio']).phase,'before');
  for(const a of [['release','studio'],['web','../','phone'],['web','studio','phone','../'],['android','studio','phone','before','--live']]) assert.throws(()=>options(a));
  assert.deepEqual(Object.keys(androidTests).sort(),[...screens].sort());
});
test('network routing only permits the isolated origin and non-network local schemes',()=>{
  const here='http://localhost:9876';
  for(const u of [here+'/v1/me',here+'/studio/build.json','data:image/png;base64,eA==','blob:'+here+'/test','about:blank']) assert.equal(allowedRequest(u,here),true);
  for(const u of ['https://deivox.win/v1/me','https://api.openai.com','http://localhost:8788/v1/me','http://127.0.0.1:9876','wss://deivox.win','file:///tmp/secrets']) assert.equal(allowedRequest(u,here),false);
});
