import { monday } from './leagues.js';
import { requireUser, requireTeam, rank } from './auth.js';
import { body, now, newId, dayOf, fail, json, HOUR } from './util.js';
import { battleViews } from './battles.js';
import { hiddenFromSql } from './graph.js';
import { trackViews } from './views.js';
import { logged } from './team.js';

const LIVE = `FROM battles b JOIN tracks x ON x.id=b.by_track JOIN tracks y ON y.id=b.to_track
  JOIN users a ON a.id=b.by_id JOIN users z ON z.id=b.to_id
  WHERE b.status='voting' AND x.status='live' AND y.status='live' AND a.banned=0 AND z.banned=0`;
const COST = 10; // pilot credits per push, no cash price
const pool = (env,t) => env.DB.prepare(`SELECT b.id,SUM(p.pushes) weight FROM battle_promos p
  JOIN battles b ON b.id=p.battle_id JOIN tracks x ON x.id=b.by_track JOIN tracks y ON y.id=b.to_track
  JOIN users a ON a.id=b.by_id JOIN users z ON z.id=b.to_id
  WHERE b.status='voting' AND b.voting_ends>? AND x.status='live' AND y.status='live'
  AND a.banned=0 AND z.banned=0 GROUP BY b.id ORDER BY b.id`).bind(t);

// One draw per station interval. A fresh request in the same interval cannot reroll.
export function pickWeighted(entries, fraction) {
  let ticket = fraction * entries.reduce((sum,e) => sum + e.weight,0);
  for (const entry of entries) {
    ticket -= entry.weight;
    if (ticket < 0) return entry.id;
  }
  return null;
}

export async function quote(request,env,id) {
  const user = await requireUser(request,env);
  const t = now(env);
  if (!await env.DB.prepare(`SELECT 1 ${LIVE} AND b.id=?1 AND ?2 IN (b.by_id,b.to_id) AND b.voting_ends>=?3`)
    .bind(id,user.id,t+HOUR).first()) fail(409,'not_eligible','Only participants can promote a live battle with at least one hour left.');
  const rows = (await pool(env,t).all()).results;
  return json({cost:COST, credits:user.credits, pushes:rows.find(r=>r.id===id)?.weight || 0,
    total:rows.reduce((n,r)=>n+r.weight,0), request:newId('ad_')});
}

export async function promote(request,env,id) {
  const user = await requireUser(request,env);
  const order = await body(request);
  const n = order.pushes, cost = n * COST;
  if (!Number.isInteger(n) || n<1 || n>100 || order.with !== 'credits' || order.cost !== cost ||
      typeof order.request !== 'string' || !/^ad_[a-zA-Z0-9_-]{6,60}$/.test(order.request)) fail(400,'confirm_cost');
  const t = now(env), receipt = newId('pr_');
  const [made] = await env.DB.batch([
    env.DB.prepare(`INSERT OR IGNORE INTO battle_promos(battle_id,receipt,paid_by,request,pushes,credits,created_at)
      SELECT b.id, ?1, ?2, ?7, ?8, ?3, ?4 ${LIVE} AND b.id=?5 AND b.voting_ends>=?6
      AND ?2 IN (b.by_id,b.to_id) AND (SELECT credits FROM users WHERE id=?2)>=?3`)
      .bind(receipt,user.id,cost,t,id,t+HOUR,order.request,n),
    env.DB.prepare('UPDATE users SET credits=credits-? WHERE id=? AND EXISTS(SELECT 1 FROM battle_promos WHERE receipt=?)')
      .bind(cost,user.id,receipt),
    env.DB.prepare(`INSERT INTO credit_ledger(id,user_id,delta,reason,day,created_at)
      SELECT receipt,paid_by,-credits,'spent_battle_radio',?,created_at FROM battle_promos WHERE receipt=?`)
      .bind(dayOf(t),receipt),
  ]);
  if (!made.meta.changes) {
    const prior = await env.DB.prepare('SELECT * FROM battle_promos WHERE paid_by=? AND request=?').bind(user.id,order.request).first();
    if (prior?.battle_id===id && prior.pushes===n) return json({ok:true});
    if (user.credits < cost) fail(402,'not_enough_credits','Not enough credits.');
    fail(409,'not_eligible','Placement unavailable. Check the voting deadline.');
  }
  return json({ok:true},201);
}

export async function radio(request,env) {
  const viewer = await requireUser(request,env), t = now(env);
  const interval = Math.floor(t/300000);
  const [weights,free] = (await env.DB.batch([
    pool(env,t),
    env.DB.prepare(`SELECT b.* ${LIVE} AND b.voting_ends>?
      ${hiddenFromSql('b.by_id')} ${hiddenFromSql('b.to_id')}
      ORDER BY (b.votes_n<3) DESC, ((b.rowid * 7919 + ?) % 65537), b.id LIMIT 4`)
      .bind(t,viewer.id,viewer.id,viewer.id,viewer.id,interval*13007),
  ])).map(r=>r.results);
  // Golden-ratio spacing spreads consecutive picks across the pool.
  const featured = pickWeighted(weights,(interval*0.6180339887498949)%1);
  const pick = featured && await env.DB.prepare(`SELECT b.* ${LIVE} AND b.id=? AND b.voting_ends>?
    ${hiddenFromSql('b.by_id')} ${hiddenFromSql('b.to_id')}`)
    .bind(featured,t,viewer.id,viewer.id,viewer.id,viewer.id).first();
  const rows = [...(pick ? [pick] : []),...free.filter(b=>b.id!==pick?.id).slice(0,3)];
  const spot = await env.DB.prepare(`SELECT b.* FROM battle_spotlights s JOIN battles b ON s.battle=b.id
    JOIN users a ON a.id=b.by_id JOIN users z ON z.id=b.to_id
    JOIN tracks x ON x.id=b.by_track JOIN tracks y ON y.id=b.to_track
    WHERE week=? AND b.status IN ('voting','done') AND a.banned=0 AND z.banned=0
    AND x.status='live' AND y.status='live' ${hiddenFromSql('b.by_id')} ${hiddenFromSql('b.to_id')}`)
    .bind(monday(t),viewer.id,viewer.id,viewer.id,viewer.id).first();
  if (spot && !rows.some(b=>b.id===spot.id)) rows.push(spot);
  const battles = await battleViews(env,rows,viewer);
  return json({battles,spotlight:spot?.id??null,sponsored:pick?.id ?? null,team:rank(viewer)>0});
}

// One replaceable submission per artist. Team members use the existing
// official playlist editor to add a pick. Submitting never buys a place.
export async function pitch(request,env,id) {
  const user = await requireUser(request,env);
  const result = await env.DB.prepare(`INSERT INTO playlist_pitches
    SELECT user_id,id,? FROM tracks WHERE id=? AND user_id=? AND status='live' AND kind='song' AND battle_only=0
    ON CONFLICT(artist) DO UPDATE SET track_id=excluded.track_id`).bind(now(env),id,user.id).run();
  if (!result.meta.changes) fail(404,'no_track');
  return json({ok:true});
}

export async function inbox(request,env,id) {
  const user = await requireUser(request,env);
  requireTeam(user);
  if (id) {
    await env.DB.batch([
      env.DB.prepare('DELETE FROM playlist_pitches WHERE track_id=?').bind(id),
      logged(env,user,'unpitch','track',id,{onlyChanged:true}),
    ]);
    return json({ok:true});
  }
  const rows = (await env.DB.prepare(`SELECT t.id FROM playlist_pitches p JOIN tracks t ON p.track_id=t.id
    JOIN users u ON u.id=t.user_id WHERE t.status='live' AND u.banned=0 ${hiddenFromSql('t.user_id')}
    ORDER BY p.sent_at LIMIT 30`).bind(user.id,user.id).all()).results;
  return json({tracks:await trackViews(env,rows.map(r=>r.id),user.id)});
}
