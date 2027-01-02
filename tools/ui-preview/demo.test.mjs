import {test} from 'node:test';
import assert from 'node:assert/strict';
import {start} from '../../web/test/serve.js';

test('real demo town: website route, fixture sign-in, feed, Radio and membership', {timeout:90000}, async () => {
  const town=await start();
  try {
    assert.equal(new URL(town.url).hostname,'localhost');
    const auth=await fetch(town.url+'/dev/as/sots',{redirect:'manual'});
    assert.equal(auth.status,302);
    const cookie=auth.headers.get('set-cookie').split(';')[0];
    const get=async p=>{
      const r=await fetch(town.url+p,{headers:{cookie}});
      assert.ok(r.ok,p+' '+r.status);
      return r.json();
    };
    const html=await fetch(town.url+'/studio');
    assert.equal(html.status,200);
    assert.match(await html.text(),/Deivox/i);
    const feed=await get('/v1/feed/hot?photos=1&battles=1');
    assert.ok(JSON.stringify(feed).includes('South Wicked') || JSON.stringify(feed).includes('Porch Light') || JSON.stringify(feed).includes('Kay Lo'),'demo feed has fixture data');
    const radio=await get('/v1/radio');
    assert.ok(radio.line.length>0);
    const free=await get('/v1/membership');
    assert.ok(!free.membership.until);
    const member=await fetch('http://127.0.0.1:'+town.town+'/demo/member',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({handle:'sots',days:14})});
    assert.ok(member.ok);
    assert.ok((await get('/v1/membership')).membership.until);
  } finally {town.stop();}
});
