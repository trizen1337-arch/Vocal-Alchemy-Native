import { fail } from './util.js';

// Account-linked contributors are ineligible to make an independent editorial decision.
export const independentWork = (t, actor) => `${t}.user_id != ${actor}
  AND NOT EXISTS (SELECT 1 FROM track_feats f WHERE f.track_id = ${t}.id AND f.user_id = ${actor})
  AND NOT EXISTS (SELECT 1 FROM editorial_collaborators f WHERE f.track_id = ${t}.id AND f.user_id = ${actor})
  AND NOT EXISTS (SELECT 1 FROM feat_asks f WHERE f.track_id = ${t}.id AND f.user_id = ${actor} AND f.status = 'asked')
  AND NOT EXISTS (SELECT 1 FROM beats b WHERE b.id = ${t}.beat_id AND b.user_id = ${actor})
  AND NOT EXISTS (SELECT 1 FROM collabs c WHERE c.id = ${t}.collab_id AND ${actor} IN (c.owner_id, c.partner_id))
  AND NOT EXISTS (SELECT 1 FROM shared_songs s WHERE s.id IN (${t}.shared_id, ${t}.collab_id) AND s.host_id = ${actor})
  AND NOT EXISTS (SELECT 1 FROM shared_people p WHERE p.song_id IN (${t}.shared_id, ${t}.collab_id) AND p.user_id = ${actor} AND p.did = 1)
  AND NOT EXISTS (SELECT 1 FROM cyphers c WHERE c.id = ${t}.cypher_id AND (c.host_id = ${actor}
    OR EXISTS (SELECT 1 FROM beats b WHERE b.id = c.beat_id AND b.user_id = ${actor})))
  AND NOT EXISTS (SELECT 1 FROM cypher_spots s WHERE s.cypher_id = ${t}.cypher_id AND s.user_id = ${actor} AND s.sent_at IS NOT NULL)`;

/** Whether [user] has no part in this song. */
export const isIndependent = async (env, user, trackId) => !!(await env.DB.prepare(
  `SELECT 1 FROM tracks t WHERE t.id = ?1 AND ${independentWork('t', '?2')}`).bind(trackId, user.id).first());

/** What Deivox plays or shows to everyone is picked by someone who has no part in it. That goes for the owner too, as with Featured. */
export function requireIndependent(yes) {
  if (!yes) fail(403, 'own_work', 'You have a part in this one, so someone else on the team has to pick it');
}
