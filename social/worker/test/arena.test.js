import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './harness.js';
import { oggOpus } from './fakes.js';
import { DAY } from '../src/util.js';
import { pickWeighted } from '../src/battleRadio.js';
import { scores } from '../src/leagues.js';

async function setup() {
  const w=world(), a=await w.user('alpha'), b=await w.user('bravo'), c=await w.user('charlie');
  const board=async (u=a)=>(await w.get('/v1/leagues',u)).body;
  const week=(await board()).next;
  const join=(u,rounds,mode='acapella')=>w.post('/v1/leagues/'+mode,u,{week,rounds});
  const verse=(u,beatId)=>w.track(u,'Verse',60000,{battle:true,beatId});
  return {w,a,b,c,board,week,join,verse};
}

test('only weekly opt-ins match, withdrawal, stale screens, no forced re-entry or penalty',async()=>{
  const {w,a,b,c,board,week,join}=await setup();
  assert.equal((await join(a,4)).status,400);
  for (const u of [a,b,c]) assert.equal((await join(u,2)).status,200);
  await join(b,0);
  await join(c,3);
  w.set(week);
  assert.equal((await join(b,1)).status,409);
  const l=(await board()).leagues[0];
  assert.equal(l.checked,0);
  assert.equal(l.match,undefined);
  assert.equal((await board(b)).leagues[0].entered,false);
  w.advance(7*DAY);
  assert.equal((await board()).leagues[0].entered,false);
  assert.deepEqual((await board()).leagues[0].standings,[]);
});

test('three paired rounds, replay safe submissions and alternating openers',async()=>{
  const {w,a,b,c,board,week,join,verse}=await setup();
  await join(a,3); await join(b,3);
  w.set(week);
  const m=(await board()).leagues[0].match;
  assert.equal(m.against,b.handle);
  const send=(u,round,trackId)=>w.post('/v1/matches/'+m.id+'/verse',u,{round,trackId});
  assert.equal((await send(c,1,await verse(c))).status,404);
  const first=await verse(a);
  assert.equal((await send(a,2,first)).status,409);
  assert.equal((await send(a,1,first)).status,201);
  assert.equal((await send(a,1,first)).status,200);
  assert.equal((await w.post('/v1/battles',a,{trackId:first})).status,409);
  assert.equal((await board(b)).leagues[0].match.links.length,0);
  assert.equal((await send(b,1,await verse(b))).status,201);
  for (const n of [2,3]) {
    w.advance(1000);
    for (const u of [b,a]) assert.equal((await send(u,n,await verse(u))).status,201);
  }
  const links=(await board()).leagues[0].match.links;
  assert.equal(links.length,3);
  const artist=id=>w.sql('SELECT by_id FROM battles WHERE id=?',id).by_id;
  assert.notEqual(artist(links[0].id),artist(links[1].id));
  for (const link of links) w.sql("UPDATE battles SET status='done',votes_n=3,winner_id=? WHERE id=?",link.round===1?b.id:a.id,link.id);
  const standings=(await board()).leagues[0].standings;
  assert.deepEqual(standings.map(r=>[r.handle,r.points]),[['alpha',3],['bravo',0]]);
  assert.deepEqual((await board()).leagues[1].standings,[]);
  w.advance(7*DAY);
  assert.equal((await board()).leagues[0].last[0].points,3);
  assert.deepEqual((await board()).leagues[0].standings,[]);
});

test('On Beat requires the assigned live instrumental and a supported duration',async()=>{
  const {w,a,b,c,board,week,join,verse}=await setup();
  const id=(await w.post('/v1/beats',c,{title:'Hot',durationMs:90000,rightsOk:true})).body.id;
  await w.call('PUT','/v1/beats/'+id+'/audio',{token:c.token,bytes:oggOpus(4000),headers:{'content-type':'audio/ogg'}});
  await w.post('/v1/beats/'+id+'/publish',c);
  for (const u of [a,b]) await join(u,1,'beat');
  w.set(week);
  const m=(await board()).leagues[1].match;
  assert.equal(m.beat,id);
  const send=trackId=>w.post('/v1/matches/'+m.id+'/verse',a,{round:1,trackId});
  assert.equal((await send(await verse(a))).status,400);
  assert.equal((await send(await w.track(a,'Long',91000,{battle:true,beatId:id}))).status,400);
  assert.equal((await send(await verse(a,id))).status,201);
});

test('20 pushes to 2 divide sponsored draws 10 to 1, thin votes cannot decide standings',()=>{
  const entries=[{id:'a',weight:20},{id:'b',weight:2}];
  assert.equal(Array.from({length:2200},(_,i)=>pickWeighted(entries,(i+.5)/2200)).filter(x=>x==='a').length,2000);
  assert.deepEqual(scores([{id:'a',rounds:1}],new Map([['a_1',{status:'done',winner_id:'a',votes_n:2}]])),[]);
});

test('both participants can boost an active casual matchup, no duplicate debits or ranking points',async()=>{
  const {w,a,b,c,board,verse}=await setup();
  const id=(await w.post('/v1/battles',a,{trackId:await verse(a)})).body.battle.id;
  const path='/v1/battles/'+id+'/promote';
  assert.equal((await w.get(path,a)).status,409);
  await w.post('/v1/battles/'+id+'/answer',b,{trackId:await verse(b)});
  assert.equal((await w.get(path,c)).status,409);
  const quote=async u=>(await w.get(path,u)).body;
  const pay=async (u,n,q)=>w.post(path,u,{with:'credits',pushes:n,cost:n*q.cost,request:q.request});
  for (const u of [a,b]) w.sql('UPDATE users SET credits=220 WHERE id=?',u.id);
  const q=await quote(a);
  const results=await Promise.all([pay(a,20,q),pay(a,20,q)]);
  assert.deepEqual(results.map(x=>x.status).sort(),[200,201]);
  assert.equal((await pay(a,2,await quote(a))).status,201);
  assert.equal((await pay(a,1,await quote(a))).status,402);
  assert.equal((await pay(b,2,await quote(b))).status,201);
  assert.equal((await quote(a)).pushes,24);
  assert.equal((await quote(a)).credits,0);
  assert.equal((await quote(b)).credits,200);
  assert.equal((await w.put('/v1/spotlights/'+id,b)).status,403);
  // The owner is one of the two in it, so somebody else on the team has to pick it.
  assert.equal((await w.put('/v1/spotlights/'+id,a)).body.error,'own_work');
  const mod=await w.user('picker');
  await w.post('/v1/admin/roles',a,{handle:'picker',role:'mod'});
  assert.equal((await w.put('/v1/spotlights/'+id,mod)).status,200);
  const radio=async()=>(await w.get('/v1/battle-radio',c)).body;
  const line=await radio();
  assert.equal(line.sponsored,id);
  assert.equal(line.spotlight,id);
  assert.equal(line.battles.length,1);
  assert.ok(line.battles[0].by && line.battles[0].to);
  assert.equal(line.battles[0].byShare,null);
  assert.equal((await w.post('/v1/battles/'+id+'/vote',c,{side:'by'})).status,409);
  w.advance(2*DAY);
  assert.equal((await radio()).sponsored,null);
  assert.deepEqual((await board()).leagues[0].standings,[]);
});

test('one free pitch per artist, private team inbox and no automatic playlist entry',async()=>{
  const {w,a,b,c}=await setup();
  const one=await w.track(b,'First'), two=await w.track(b,'Second');
  assert.equal((await w.post('/v1/pitches/'+one,c)).status,404);
  for (const id of [one,two]) assert.equal((await w.post('/v1/pitches/'+id,b)).status,200);
  assert.equal((await w.get('/v1/pitches',c)).status,403);
  assert.deepEqual((await w.get('/v1/pitches',a)).body.tracks.map(t=>t.id),[two]);
  assert.equal((await w.del('/v1/pitches/'+two,a)).status,200);
  assert.equal((await w.get('/v1/pitches',a)).body.tracks.length,0);
});
