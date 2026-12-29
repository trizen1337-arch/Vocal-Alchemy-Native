import { groups } from './emoji.js';
import { fail, json, now } from './util.js';

const allowed = new Set(Object.values(groups).flatMap(s => s.split(' ')));
// Hearts always use /like. Never count a second representation.
allowed.delete('❤️');

export async function react(env, scope, id, user, emoji, on) {
  if (!allowed.has(emoji)) fail(400, 'invalid_emoji');
  const table = scope === 'room' ? 'room_messages' : 'messages';
  await env.DB.batch([
    env.DB.prepare(on
      ? 'INSERT OR IGNORE INTO chat_reactions(scope,message_id,user_id,emoji) VALUES(?,?,?,?)'
      : 'DELETE FROM chat_reactions WHERE scope=? AND message_id=? AND user_id=? AND emoji=?'
    ).bind(scope, id, user, emoji),
    env.DB.prepare(`UPDATE ${table} SET touched_at=? WHERE id=? AND changes()>0`).bind(now(env), id),
  ]);
  return json({ ok: true });
}

export async function grouped(env, scope, rows, user) {
  const byId = new Map();
  if (!rows.length) return byId;
  const { results } = await env.DB.prepare(`
    SELECT message_id, emoji, COUNT(*) AS n, MAX(user_id=?) AS mine
    FROM chat_reactions WHERE scope=? AND message_id IN (SELECT value FROM json_each(?))
    GROUP BY message_id, emoji`).bind(user, scope, JSON.stringify(rows.map(m => m.id))).all();
  for (const r of results) {
    if (!byId.has(r.message_id)) byId.set(r.message_id, []);
    byId.get(r.message_id).push({ emoji: r.emoji, count: r.n, mine: !!r.mine });
  }
  return byId;
}
