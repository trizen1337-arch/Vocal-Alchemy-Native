// Songs, beats, battles and playlists sent into a chat, written "track:t_1".

import { fail, marks } from './util.js';
import { imagePath, personCols, person } from './views.js';
import { hiddenFromSql } from './graph.js';

const KINDS = {
  track: { table: 'tracks', title: 't.title', cover: 't.cover', live: `t.status = 'live' AND t.battle_only = 0 AND t.is_calibration = 0`, by: 't.user_id', ms: 't.duration_ms' },
  beat: { table: 'beats', title: 't.title', cover: 't.cover', live: `t.status = 'live'`, by: 't.user_id', ms: 't.duration_ms' },
  playlist: { table: 'playlists', title: 't.title', cover: 't.cover', live: `t.status = 'live' AND t.open = 1`, by: 't.user_id', ms: '0' },
  cypher: { table: 'cyphers', title: 't.title', cover: 'NULL', live: `t.status IN ('open', 'posted') AND t.anyone = 1`, by: 't.host_id', ms: '0' },
  shared: { table: 'shared_songs', title: 't.title', cover: 'NULL', live: `t.status = 'open' AND t.anyone = 1`, by: 't.host_id', ms: 't.ms' },
  battle: { table: 'battles', title: 't.title', cover: 'NULL', live: `t.status IN ('open', 'voting', 'done')`, by: 't.by_id', ms: '0' },
};

const split = (text) => { const at = text.indexOf(':'); return [text.slice(0, at), text.slice(at + 1)]; };

/** Checks something can be sent, and returns how it is written down. */
export async function attachment(env, value, viewerId) {
  if (!value) return null;
  const [kind, id] = split(String(value));
  const k = KINDS[kind] || fail(400, 'bad_attachment');
  const available = await env.DB.prepare(`SELECT 1 FROM ${k.table} t
    JOIN users u ON u.id = ${k.by} AND u.banned = 0 AND u.deleted = 0
    WHERE t.id = ? AND ${k.live} ${hiddenFromSql(k.by)}`).bind(id, viewerId, viewerId).first();
  if (!available) fail(404, 'no_attachment', 'That is gone');
  return `${kind}:${id}`;
}

/** What a chat line shows for each of [list], by how it is written; what has been taken down is left out. */
export async function attachViews(env, list, viewerId) {
  const out = new Map();
  const wanted = [...new Set(list.filter(Boolean))];
  const jobs = Object.entries(KINDS)
    .map(([kind, k]) => [kind, k, wanted.filter((w) => w.startsWith(`${kind}:`)).map((w) => split(w)[1]).slice(0, 90)])
    .filter(([, , ids]) => ids.length);
  if (!jobs.length) return out;
  const rows = await env.DB.batch(jobs.map(([, k, ids]) => env.DB.prepare(
    `SELECT t.id, ${k.title} title, ${k.cover} cover, ${k.ms} ms, ${personCols('u', 'u')} FROM ${k.table} t JOIN users u ON u.id = ${k.by} AND u.banned = 0 AND u.deleted = 0
      WHERE t.id IN (${marks(ids)}) AND ${k.live} ${hiddenFromSql(k.by)}`,
  ).bind(...ids, viewerId, viewerId)));
  jobs.forEach(([kind], i) => rows[i].results.forEach((r) => out.set(`${kind}:${r.id}`, {
    kind, id: r.id, title: r.title, cover: imagePath(r.cover), by: person(r, 'u'), durationMs: r.ms,
    audio: kind === 'track' ? `/v1/media/${r.id}/audio` : kind === 'beat' ? `/v1/beats/${r.id}/audio` : null,
  })));
  return out;
}

/** What the list of conversations says about a message that is only something sent along. */
export const lineFor = (text, attach) => text || (attach ? `Sent a ${split(attach)[0] === 'track' ? 'song' : split(attach)[0]}` : '');
