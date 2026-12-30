// Permanent recognition and temporary Discover exposure use independent records.
import { requireUser } from './auth.js';
import { selectionSql } from './editorialAccess.js';
import { hiddenFromSql } from './graph.js';
import { notice, runAll } from './notices.js';
import { logged } from './team.js';
import { body, DAY, fail, forget, newId, now, privateJson, str } from './util.js';

const target = `t.kind = 'song' AND t.is_calibration = 0 AND t.battle_only = 0`;
const visible = `t.status = 'live' AND EXISTS (SELECT 1 FROM users a WHERE a.id = t.user_id AND a.banned = 0 AND a.deleted = 0)
  ${hiddenFromSql('t.user_id').replaceAll('?', '?2')}`;
const actor = `EXISTS (SELECT 1 FROM users e WHERE e.id = ?2 AND ${selectionSql('e', '?3')})`;
const independent = `t.user_id != ?2
  AND NOT EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = t.id AND f.user_id = ?2)
  AND NOT EXISTS (SELECT 1 FROM editorial_collaborators f WHERE f.track_id = t.id AND f.user_id = ?2)
  AND NOT EXISTS (SELECT 1 FROM feat_asks f WHERE f.track_id = t.id AND f.user_id = ?2 AND f.status = 'asked')
  AND NOT EXISTS (SELECT 1 FROM beats b WHERE b.id = t.beat_id AND b.user_id = ?2)
  AND NOT EXISTS (SELECT 1 FROM collabs c WHERE c.id = t.collab_id AND ?2 IN (c.owner_id, c.partner_id))
  AND NOT EXISTS (SELECT 1 FROM shared_songs s WHERE s.id IN (t.shared_id, t.collab_id) AND s.host_id = ?2)
  AND NOT EXISTS (SELECT 1 FROM shared_people p WHERE p.song_id IN (t.shared_id, t.collab_id) AND p.user_id = ?2 AND p.did = 1)
  AND NOT EXISTS (SELECT 1 FROM cyphers c WHERE c.id = t.cypher_id AND (c.host_id = ?2
    OR EXISTS (SELECT 1 FROM beats b WHERE b.id = c.beat_id AND b.user_id = ?2)))
  AND NOT EXISTS (SELECT 1 FROM cypher_spots s WHERE s.cypher_id = t.cypher_id AND s.user_id = ?2 AND s.sent_at IS NOT NULL)`;

// An eligible owner can also explicitly revoke recognition on a nonpublic
// track. This exception is only used on revocations and shares no track data.
const revokeRecognition = `((${visible}) OR (t.featured_at IS NOT NULL
  AND EXISTS (SELECT 1 FROM users e WHERE e.id = ?2 AND e.owner = 1)))`;

export async function pickState(env, user, id, at, allowHiddenRevoke = false) {
  return env.DB.prepare(`SELECT t.user_id, t.featured_at, (${independent}) can_approve,
    s.note, s.starts_at, s.ends_at FROM tracks t
    LEFT JOIN artist_spotlights s ON s.track_id = t.id AND s.ends_at > ?3
    WHERE t.id = ?1 AND ${target} AND (${allowHiddenRevoke ? revokeRecognition : visible}) AND ${actor}`)
    .bind(id, user.id, at).first();
}

async function authorize(env, user, at) {
  const allowed = await env.DB.prepare(`SELECT 1 FROM users e WHERE e.id = ? AND ${selectionSql('e', '?')}`)
    .bind(user.id, at).first();
  if (!allowed) fail(403, 'team_only', 'Only the owner or an assigned curator can select songs');
}

export async function trackPicks(request, env, id) {
  const user = await requireUser(request, env), at = now(env);
  await authorize(env, user, at);
  const track = await pickState(env, user, id, at);
  if (!track) fail(404, 'no_track');
  return privateJson({
    canApprove: !!track.can_approve, featuredAt: track.featured_at,
    spotlight: track.ends_at ? { note: track.note, startsAt: track.starts_at, endsAt: track.ends_at } : null,
  });
}

async function select(request, env, permanent) {
  const user = await requireUser(request, env), at = now(env);
  await authorize(env, user, at);
  const b = await body(request);
  const id = String(b.trackId || '');
  if (b.on !== undefined && typeof b.on !== 'boolean') fail(400, 'bad_field', 'on must be true or false');
  const on = b.on !== false;
  const hiddenRevoke = permanent && !on;
  const track = await pickState(env, user, id, at, hiddenRevoke);
  if (!track) fail(404, 'no_track');
  if (on && !track.can_approve) fail(403, 'own_work', 'Someone independent must approve this song');
  const eligible = `${target} AND (${hiddenRevoke ? revokeRecognition : visible}) AND ${actor}
    ${on ? `AND (${independent})` : ''}`;
  const note = !permanent && on ? str(b.note, { name: 'note', min: 1, max: 140 }) : '';
  const action = permanent ? (on ? 'feature' : 'unfeature') : (on ? 'spotlight' : 'unspotlight');
  const auditId = newId('m_');
  let write;
  if (permanent) {
    write = env.DB.prepare(`UPDATE tracks AS t SET featured_at = ?4 WHERE t.id = ?1 AND ${eligible}
      AND t.featured_at ${on ? 'IS NULL' : 'IS NOT NULL'}`).bind(id, user.id, at, on ? at : null);
  } else if (on) {
    write = env.DB.prepare(`INSERT INTO artist_spotlights (artist_id, track_id, note, added_by, starts_at, ends_at)
      SELECT t.user_id, t.id, ?4, ?2, ?3, ?5 FROM tracks t WHERE t.id = ?1 AND ${eligible}
      ON CONFLICT(artist_id) DO UPDATE SET track_id = excluded.track_id, note = excluded.note,
        added_by = excluded.added_by, starts_at = excluded.starts_at, ends_at = excluded.ends_at
      WHERE artist_spotlights.track_id != excluded.track_id OR artist_spotlights.note != excluded.note
        OR artist_spotlights.ends_at <= excluded.starts_at`).bind(id, user.id, at, note, at + 7 * DAY);
  } else {
    write = env.DB.prepare(`DELETE FROM artist_spotlights WHERE track_id = ?1
      AND EXISTS (SELECT 1 FROM tracks t WHERE t.id = ?1 AND ${eligible})`).bind(id, user.id, at);
  }

  const [changed] = await runAll(env, [
    write,
    logged(env, user, action, 'track', id, { about: track.user_id, auditId, onlyChanged: true }),
    permanent && on && notice(env, { to: track.user_id, key: `featured:${id}`, kind: 'featured', track: id,
      only: { sql: 'SELECT 1 FROM mod_actions WHERE id = ?', args: [auditId] } }),
    permanent && forget(env, 'discover'),
  ]);
  if (!changed.meta.changes) {
    // No-op retries are fine. A concurrent grant/track/credit change must not be
    // reported as an approval.
    await authorize(env, user, now(env));
    const current = await pickState(env, user, id, now(env), hiddenRevoke);
    if (!current) fail(404, 'no_track');
    if (on && !current.can_approve) fail(403, 'own_work', 'Someone independent must approve this song');
    const done = permanent ? on === (current.featured_at !== null) : on ? current.note === note : !current.ends_at;
    if (!done) fail(409, 'editorial_changed', 'The selection changed. Refresh and try again');
  }
  return privateJson({ ok: true });
}

export const feature = (request, env) => select(request, env, true);
export const spotlight = (request, env) => select(request, env, false);
