// Only a check-in for a specific week permits pairing. Ordinary battles never
// write league_matches and cannot earn league points.
import { body, now, newId, DAY, dayOf, fail, json } from './util.js';
import { requireUser, requireTeam } from './auth.js';
import { blockedEither, hiddenIds } from './graph.js';
import { settleBattles } from './battles.js';
import { beatOfDay } from './beats.js';
import { isIndependent, requireIndependent } from './editorialConflicts.js';
import { logged } from './team.js';

const WEEK = 7 * DAY;
export const monday = t => Math.floor((t - 4 * DAY) / WEEK) * WEEK + 4 * DAY;
const modes = ['acapella','beat'];
const roundId = (m,n) => m.id + '_' + n;
const deadline = (m,n) => m.week + Math.floor(5 * DAY * n / m.rounds);

export async function signup(request,env,mode) {
  const user = await requireUser(request,env);
  const b = await body(request);
  const week = monday(now(env))+WEEK;
  if (!modes.includes(mode) || ![0,1,2,3].includes(b.rounds)) fail(400,'bad_format');
  if (b.week!==week) fail(409,'week_changed','The draw closed. Refresh to see the next date.');
  if (!b.rounds) {
    await env.DB.prepare('DELETE FROM league_entries WHERE week=? AND mode=? AND artist=?').bind(week,mode,user.id).run();
  } else {
    await env.DB.prepare(`INSERT INTO league_entries VALUES (?,?,?,?,?)
      ON CONFLICT(week,mode,artist) DO UPDATE SET rounds=excluded.rounds`)
      .bind(week,mode,user.id,b.rounds,newId()).run();
  }
  return json({ok:true});
}

// Freeze the draw in a single batch. Racing workers cannot create two draws.
export async function draw(env) {
  const week = monday(now(env));
  if (await env.DB.prepare('SELECT 1 FROM league_draws WHERE week=?').bind(week).first()) return;
  const entries = (await env.DB.prepare(`SELECT e.* FROM league_entries e JOIN users u ON u.id=e.artist
    WHERE week=? AND u.banned=0 ORDER BY seed`).bind(week).all()).results;
  if (!entries.length) return;
  const blocks = (await env.DB.prepare(`SELECT blocker_id a, blocked_id b FROM blocks WHERE blocker_id IN
    (SELECT artist FROM league_entries WHERE week=?)`).bind(week).all()).results;
  const beat = entries.some(e=>e.mode==='beat') ? (await beatOfDay(env))?.beatId : null;
  const token = newId();
  const jobs = [env.DB.prepare('INSERT OR IGNORE INTO league_draws VALUES (?,?)').bind(week,token)];
  while (entries.length) {
    const a = entries.shift();
    if (a.mode==='beat' && !beat) continue;
    const i = entries.findIndex(b=>a.mode===b.mode && a.rounds===b.rounds &&
      !blocks.some(x=>(x.a===a.artist && x.b===b.artist)||(x.b===a.artist && x.a===b.artist)));
    if (i<0) continue;
    const b = entries.splice(i,1)[0];
    jobs.push(env.DB.prepare(`INSERT INTO league_matches SELECT ?,?,?,?,?,?,? WHERE EXISTS
      (SELECT 1 FROM league_draws WHERE week=? AND token=?)`).bind(newId('w_'),week,a.mode,a.rounds,
        a.artist,b.artist,a.mode==='beat'?beat:null,week,token));
  }
  await env.DB.batch(jobs);
}

export async function submit(request,env,id) {
  const user = await requireUser(request,env);
  const {trackId,round} = await body(request);
  const m = await env.DB.prepare('SELECT * FROM league_matches WHERE id=? AND ? IN (a,b)').bind(id,user.id).first();
  if (!m || await blockedEither(env,m.a,m.b)) fail(404,'no_match');
  if (!Number.isInteger(round) || round<1 || round>m.rounds) fail(400,'bad_round');
  const t = now(env), battle = roundId(m,round);
  const previous = await env.DB.prepare('SELECT track FROM league_verses WHERE matchup=? AND round=? AND artist=?').bind(id,round,user.id).first();
  if (previous?.track===trackId) return json({ok:true});
  if (previous || t>=deadline(m,round)) fail(409,'round_closed','This round has closed.');
  const prior = round>1 && await env.DB.prepare("SELECT answered_at FROM battles WHERE id=? AND status!='removed'").bind(roundId(m,round-1)).first();
  if (round>1 && !prior) fail(409,'wait_for_both','Both verses must be in before rebuttals.');
  const track = await env.DB.prepare(`SELECT * FROM tracks WHERE id=? AND user_id=? AND status='live' AND battle_only=1 AND kind='song'`)
    .bind(trackId,user.id).first();
  if (!track || track.created_at<(prior?.answered_at??m.week) || track.duration_ms>90000 || track.beat_id!==m.beat)
    fail(400,'wrong_verse','Use a fresh battle verse up to 90 seconds with the assigned format.');
  const [made] = await env.DB.batch([
    env.DB.prepare(`INSERT OR IGNORE INTO league_verses SELECT ?1,?2,?3,?4 WHERE NOT EXISTS
      (SELECT 1 FROM battles WHERE by_track=?4 OR to_track=?4)`).bind(id,round,user.id,trackId),
    env.DB.prepare(`INSERT OR IGNORE INTO battles(id,title,beat_id,by_id,by_track,to_id,to_track,direct,status,created_at,answer_by,answered_at,voting_ends)
      SELECT ?,?,?,x.artist,x.track,y.artist,y.track,1,'voting',?,?,?,? FROM league_verses x JOIN league_verses y
      ON x.matchup=y.matchup AND x.round=y.round JOIN tracks tx ON tx.id=x.track JOIN tracks ty ON ty.id=y.track
      WHERE x.matchup=? AND x.round=? AND x.artist=? AND y.artist=? AND tx.status='live' AND ty.status='live'`)
      .bind(battle,(m.beat?'On Beat':'Acapella')+' · Round '+round+' of '+m.rounds,m.beat,t,t,t,m.week+WEEK,id,round,
        round%2?m.a:m.b,round%2?m.b:m.a),
  ]);
  if (!made.meta.changes) fail(409,'already_entered');
  return json({ok:true},201);
}

// Each completed matchup counts once. A thinly judged round never decides a match.
export function scores(matches,rounds) {
  const table = new Map();
  for (const m of matches) {
    const bouts = Array.from({length:m.rounds},(_,i)=>rounds.get(roundId(m,i+1)));
    if (bouts.some(b=>b?.status!=='done'||b.votes_n<3)) continue;
    const margin = bouts.reduce((s,b)=>s+(b.winner_id===m.a?1:b.winner_id===m.b?-1:0),0);
    for (const id of [m.a,m.b]) {
      const r = table.get(id) || {id,points:0,played:0};
      r.played++;
      r.points += !margin ? 1 : (margin>0)===(id===m.a) ? 3 : 0;
      table.set(id,r);
    }
  }
  return [...table.values()].sort((a,b)=>b.points-a.points);
}

export async function board(request,env) {
  const viewer = await requireUser(request,env);
  const t = now(env), week = monday(t), next = week+WEEK;
  await draw(env);
  await settleBattles(env);
  const month = Date.parse(dayOf(week).slice(0,7)+'-01T00:00:00Z');
  const previous = Date.parse(dayOf(month-DAY).slice(0,7)+"-01T00:00:00Z");
  const [entries,matches,bouts,verses] = (await env.DB.batch([
    env.DB.prepare('SELECT * FROM league_entries WHERE week IN (?,?)').bind(week,next),
    env.DB.prepare(`SELECT m.*,u.handle ah,v.handle bh,d.title beatTitle FROM league_matches m
      JOIN users u ON u.id=m.a JOIN users v ON v.id=m.b LEFT JOIN beats d ON d.id=m.beat
      WHERE m.week>=? AND u.banned=0 AND v.banned=0`).bind(previous),
    env.DB.prepare(`SELECT b.id,b.status,b.winner_id,b.votes_n FROM league_matches m JOIN battles b
      ON b.id IN (m.id||'_1',m.id||'_2',m.id||'_3') WHERE m.week>=?`).bind(previous),
    env.DB.prepare('SELECT matchup,round FROM league_verses WHERE artist=? AND matchup IN (SELECT id FROM league_matches WHERE week=?)').bind(viewer.id,week),
  ])).map(r=>r.results);
  const blocked = await hiddenIds(env,viewer.id);
  const rounds = new Map(bouts.map(b=>[b.id,b]));
  const handles = new Map(matches.flatMap(m=>[[m.a,m.ah],[m.b,m.bh]]));
  const leagues = modes.map(mode=>{
    const field = matches.filter(m=>m.mode===mode);
    const mine = field.find(m=>m.week===week && [m.a,m.b].includes(viewer.id));
    const opponent = mine && (mine.a===viewer.id?mine.b:mine.a);
    function standingsFor(matches) {
      const ranks = scores(matches,rounds);
      let rank = 0;
      return ranks.map((r,i)=>{
        if (!i || r.points!==ranks[i-1].points) rank=i+1;
        return {...r,rank,handle:handles.get(r.id)};
      }).filter(r=>!blocked.has(r.id));
    }
    const standings = standingsFor(field.filter(m=>m.week>=month));
    const last = standingsFor(field.filter(m=>m.week<month));
    const pending = entries.filter(e=>e.week===next && e.mode===mode);
    const out = {mode,standings,last,checked:pending.find(e=>e.artist===viewer.id)?.rounds||0,
      counts:[1,2,3].map(n=>pending.filter(e=>e.rounds===n).length),
      entered:entries.some(e=>e.week===week && e.mode===mode && e.artist===viewer.id)};
    if (!mine || blocked.has(opponent)) return out;
    const links = [];
    for (let n=1;n<=mine.rounds;n++) {
      const id = roundId(mine,n), b = rounds.get(id);
      if (!b || b.status==='removed') break;
      links.push({id,round:n});
    }
    const round = links.length+1;
    out.match = {id:mine.id, against:handles.get(opponent), beat:mine.beat, title:mine.beatTitle, links,
      rounds:mine.rounds,round,due:deadline(mine,round),sent:verses.some(v=>v.matchup===mine.id&&v.round===round)};
    return out;
  });
  return json({leagues,next,season:dayOf(week).slice(0,7)});
}

export async function spotlight(request,env,id) {
  const user = await requireUser(request,env);
  requireTeam(user);
  const t = now(env);
  const battle = await env.DB.prepare('SELECT by_id,to_id,by_track,to_track FROM battles WHERE id=?').bind(id).first();
  if (battle) requireIndependent(![battle.by_id,battle.to_id].includes(user.id)
    && (await Promise.all([battle.by_track,battle.to_track].filter(Boolean).map(track=>isIndependent(env,user,track)))).every(Boolean));
  const [r] = await env.DB.batch([
    env.DB.prepare(`INSERT OR REPLACE INTO battle_spotlights SELECT ?,id,? FROM battles
      WHERE id=? AND status IN ('done','voting') AND answered_at>=?`).bind(monday(t),user.id,id,t-WEEK),
    logged(env,user,'battle_week','battle',id,{onlyChanged:true}),
  ]);
  if (!r.meta.changes) fail(409,'not_recent','Pick a battle from the last seven days.');
  return json({ok:true});
}
