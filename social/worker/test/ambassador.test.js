import test from 'node:test';
import assert from 'node:assert/strict';
import { world, keyOf } from './harness.js';
import { FakeD1 } from "./fakes.js";
import { deliver } from '../src/ambassador.js';

const flags = { BARVIS_AMBASSADOR:'1', BARVIS_WELCOME:'1', BARVIS_FIRST_COMMENT:'1', BARVIS_POSTS:'1' };
const thread = '/v1/messages/BARVIS', profile = '/v1/users/BARVIS';
const signup = handle => ({ handle, key:keyOf('test-pass-123'), dateOfBirth:'1990-01-01' });
const count = w => w.sql('SELECT count(*) n FROM ambassador_events').n;

test('reserved before first owner, dormant by default, no account credentials', async () => {
  const w = world();
  assert.equal((await w.call('POST','/v1/signup',{json:signup('bArVis')})).status,400);
  const owner = await w.user('owner');
  assert.equal(w.sql('SELECT owner FROM users').owner,1);
  assert.equal((await w.get(profile,owner)).status,404);
  assert.equal(count(w),0);
  assert.throws(() => w.env.DB.db.exec("UPDATE users SET handle='barvis'"),/reserved/);
});

test('welcome is personalized, read only, once and respects current permissions', async () => {
  const w = world(flags), u = await w.user('artist');
  w.env.DB.far = true;
  await Promise.all(Array.from({length:6},()=>deliver(w.env,u.id)));
  assert.equal(count(w),1);
  assert.equal((await w.get(profile,u)).body.user.verified,true);
  assert.equal((await w.get('/artist/BARVIS')).status,200);
  const dm = (await w.get(thread,u)).body;
  assert.equal(dm.canSend,false);
  assert.match(dm.messages[0].body,/@artist.*Studio/);
  assert.equal((await w.get(thread+'?since='+dm.cursor,u)).body.messages.length,0);
  assert.equal((await w.get('/v1/messages',u)).body.conversations[0].unread,0);
  assert.ok((await w.post(thread,u,{body:'hello'})).status>=400);
  assert.equal((await w.put(thread+'/mute',u,{})).status,200);
  assert.equal((await w.get(thread,u)).body.muted,true);
  assert.equal((await w.del(thread+'/mute',u)).status,200);
  assert.equal((await w.put(profile+'/block',u,{})).status,200);
  assert.equal((await w.get(thread,u)).status,404);
  assert.equal((await w.del(profile+'/block',u)).status,200);
  for (const change of ["dm_from='friends'","dm_from='requests',barvis_off=1","barvis_off=0,age_band='16_17'"]) {
    w.env.DB.db.exec('UPDATE users SET '+change);
    assert.equal((await w.get(thread,u)).status,404);
  }
});

test('listener copy and founder-only posts with independent kill switch', async () => {
  const w = world(flags), owner = await w.user('owner');
  const inv = await w.post('/v1/invites',owner,{uses:1});
  const {body:r} = await w.call('POST','/v1/signup',{json:{...signup('listener'),hereFor:'listen',inviteCode:inv.body.code}});
  const u = {id:r.user.id,token:r.token};
  await w.post('/v1/me/rules',u,{accepted:true,version:(await w.get('/v1/community-rules')).body.version});
  assert.match((await w.get(thread,u)).body.messages[0].body,/@listener.*Discover/);
  const data = {title:'Tutorial',body:'Open Studio',asBarvis:true};
  assert.equal((await w.post('/v1/admin/news',u,data)).status,403);
  assert.equal((await w.post('/v1/admin/news',owner,data)).status,201);
  const news = async () => (await w.get('/v1/news',u)).body.news;
  assert.equal((await news())[0].author.id,'system_barvis');
  w.env.BARVIS_POSTS='0';
  assert.deepEqual(await news(),[]);
});

test('first public song only, no engagement, persistent withdrawal and deletion', async () => {
  const w = world(flags), u = await w.user('artist'), id = await w.track(u);
  const path = '/v1/tracks/'+id;
  const comments = async () => (await w.get(path+'/comments',u)).body.comments;
  await deliver(w.env,u.id,id);
  assert.deepEqual(await comments(),[]);
  assert.equal((await w.put(path+'/share',u,{})).status,200);
  await Promise.all([deliver(w.env,u.id,id),deliver(w.env,u.id,id)]);
  assert.deepEqual((await comments()).map(c=>c.id),['welcome_'+id]);
  assert.equal(w.sql('SELECT count(*) n FROM comments').n,0);
  assert.equal((await w.del('/v1/comments/welcome_'+id,u)).status,200);
  await deliver(w.env,u.id,id);
  assert.deepEqual(await comments(),[]);
  await w.del(path,u);
  const second = '/v1/tracks/'+await w.track(u);
  await w.put(second+'/share',u,{});
  assert.deepEqual((await w.get(second+'/comments',u)).body.comments,[]);
});

test('delivery failure cannot abort signup or sharing', async () => {
  const w = world(flags);
  w.env.DB.db.exec("CREATE TRIGGER outage BEFORE INSERT ON ambassador_events BEGIN SELECT RAISE(ABORT,'offline'); END");
  const u = await w.user('artist'), id = await w.track(u);
  assert.equal((await w.put('/v1/tracks/'+id+'/share',u,{})).status,200);
  assert.equal(count(w),0);
});


test('populated migration keeps owner, credits and historical publication tombstone', () => {
  const {db} = new FakeD1((file,sql) => {
    if (file.startsWith('0050')) sql.exec(`
      INSERT INTO users(id,handle,recovery_hash,owner,credits,created_at) VALUES ('a','old','hash',1,123,1);
      INSERT INTO tracks(id,user_id,title,duration_ms,created_at,status,live_at) VALUES ('t','a','gone',12000,1,'removed',2);`);
  });
  assert.equal(db.prepare('SELECT credits FROM users WHERE owner=1').get().credits,123);
  assert.equal(db.prepare("SELECT withdrawn FROM ambassador_events WHERE member='a'").get().withdrawn,1);
});

test('two public shares race, one marker and matching greeting', async () => {
  const w = world(flags), u = await w.user('artist'), ids = [await w.track(u),await w.track(u)];
  w.env.DB.far=true;
  const results = await Promise.all(ids.map(id=>w.put('/v1/tracks/'+id+'/share',u,{})));
  assert.deepEqual(results.map(r=>r.status),[200,200]);
  const first = w.sql("SELECT track FROM ambassador_events WHERE kind='first'").track;
  assert.ok(ids.includes(first));
  const lists = await Promise.all(ids.map(id=>w.get('/v1/tracks/'+id+'/comments',u)));
  assert.deepEqual(lists.flatMap(r=>r.body.comments.map(c=>c.id)),['welcome_'+first]);
  assert.equal(count(w),2);
});

test('non-public or excluded material never produces a comment', async () => {
  const w = world(flags), u = await w.user('artist'), id = await w.track(u);
  for (const change of ["kind='photo'","kind='song',battle_only=1","battle_only=0,is_calibration=1","is_calibration=0,shared=0"]) {
    w.env.DB.db.exec("UPDATE tracks SET shared=1,"+change);
    await deliver(w.env,u.id,id);
    assert.equal(count(w),1);
  }
});

test('missing optional tables cannot break owner bootstrap or publication', async () => {
  const w = world(flags);
  w.env.DB.db.exec('DROP TABLE ambassador_events');
  const owner = await w.user('owner'), id = await w.track(owner);
  assert.equal(w.sql('SELECT owner FROM users').owner,1);
  assert.equal((await w.put('/v1/tracks/'+id+'/share',owner,{})).status,200);
});

test('blocked, muted, unknown and opted-out viewers cannot read first comments', async () => {
  const w = world(flags), u = await w.user('artist'), v = await w.user('viewer');
  const path = '/v1/tracks/'+await w.track(u);
  await w.put(path+'/share',u,{});
  const comments = async () => (await w.get(path+'/comments',v)).body.comments;
  assert.equal((await comments()).length,1);
  await w.put(thread+'/mute',v,{});
  assert.deepEqual(await comments(),[]);
  await w.del(thread+'/mute',v);
  await w.put(profile+'/block',v,{});
  assert.equal((await w.get(profile,v)).status,404);
  await w.del(profile+'/block',v);
  for (const update of ["age_band='unknown'","age_band='adult',barvis_off=1"]) {
    w.env.DB.db.prepare('UPDATE users SET '+update+' WHERE id=?').run(v.id);
    assert.deepEqual(await comments(),[]);
  }
  w.env.DB.db.exec('UPDATE users SET barvis_off=0; UPDATE tracks SET barvis_off=1');
  assert.deepEqual(await comments(),[]);
});
