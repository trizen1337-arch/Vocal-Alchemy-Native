// System principal projected through existing read APIs. No session, balance or social graph of its own.
import { now, fail, privateJson } from './util.js';
import { publicSong } from './publicLinks.js';

export const bot = { id: 'system_barvis', handle: 'BARVIS', displayName: 'BARVIS', verified: true, system: true, avatar: null, online: false };
export const named = h => /^@?barvis$/i.test(h);
export const enabled = (env, key) => env.BARVIS_AMBASSADOR === '1' && (!key || env['BARVIS_' + key] === '1');
const templates = {
  make: ['Start with a beat or a recording. Open Studio when you’re ready.', 'Bring a track into Studio or try the recording tutorial.'],
  listen: ['Explore Discover for new music and save a song you like.', 'Find your next artist in Discover. Open the tutorial for a tour of recording.'],
  first: ['Welcome to Deivox! Thanks for sharing your first public song.', 'Your first public track is here. Welcome to the community!'],
};

// Both delivery and reads use current server state, including contradictory store signals.
const eligible = `u.age_band='adult' AND u.age_hold=0 AND u.deleted=0 AND u.banned=0
  AND u.muted_until<=?2 AND u.play_reviewer=0 AND u.barvis_off=0
  AND NOT EXISTS(SELECT 1 FROM account_age_signals WHERE user_id=u.id AND band!='adult')
  AND NOT EXISTS(SELECT 1 FROM blocks WHERE (blocker_id=u.id AND blocked_id='system_barvis')
    OR (blocked_id=u.id AND blocker_id='system_barvis'))
  AND NOT EXISTS(SELECT 1 FROM users WHERE handle='BARVIS')
  AND EXISTS(SELECT 1 FROM ambassador_identity WHERE id='system_barvis')`;
const unmuted = "NOT EXISTS(SELECT 1 FROM ambassador_events WHERE member=u.id AND kind='welcome' AND muted=1)";
export async function allowed(env, user, key, mutedOK = false) {
  if (!enabled(env, key) || !user) return false;
  return !!await env.DB.prepare(`SELECT 1 FROM users u WHERE u.id=?1 AND ${eligible} AND ${mutedOK ? '1' : unmuted}`)
    .bind(user.id, now(env)).first();
}

// When sharing, claim the first song in publication order. D1 rolls back the
// entire batch on error. Always allow the original share alone as a fallback.
export async function deliver(env, id, track = null, share = null) {
  if (!enabled(env, track ? 'FIRST_COMMENT' : 'WELCOME')) return share?.run();
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const statement = track
        ? env.DB.prepare(`INSERT OR IGNORE INTO ambassador_events(member,kind,track,variant,at,withdrawn)
            SELECT u.id,'first',t.id,abs(random()%2),?2,CASE WHEN t.barvis_off=0 AND ${eligible} AND ${unmuted} THEN 0 ELSE 1 END
            FROM users u JOIN tracks t ON t.user_id=u.id WHERE u.id=?1 AND t.id=?3 AND ${publicSong}`).bind(id, now(env), track)
        : env.DB.prepare(`INSERT OR IGNORE INTO ambassador_events(member,kind,variant,at)
            SELECT u.id,'welcome',abs(random()%2)+CASE WHEN here_for='listen' THEN 2 ELSE 0 END,?2
            FROM users u WHERE u.id=?1 AND ${eligible} AND u.dm_from='requests'`).bind(id, now(env));
      if (share) return (await env.DB.batch([share, statement]))[0];
      await statement.run();
      return;
    } catch { if (attempt) console.warn('BARVIS delivery unavailable'); }
  }
  return share?.run();
}

export async function profile(env, user) {
  if (!await allowed(env, user, null, true)) fail(404, 'no_user');
  return privateJson({ user: { ...bot, bio: 'Official Deivox studio assistant. Read-only tips, tutorials and announcements in News.',
    followers: 0, following: 0, tracks: 0, plays: 0, likes: 0, links: [], battles: { n: 0, wins: 0, losses: 0 } } });
}

export async function welcome(env, user) {
  if (!enabled(env,'WELCOME')) return null;
  const row = await env.DB.prepare(`SELECT a.*,u.handle FROM ambassador_events a JOIN users u ON a.member=u.id
    WHERE u.id=?1 AND a.kind='welcome' AND u.dm_from='requests' AND ${eligible}`).bind(user.id,now(env)).first();
  if (!row) return null;
  const body = `Welcome to Deivox, @${row.handle}! ${templates[row.variant >= 2 ? 'listen' : 'make'][row.variant % 2]}`;
  return { ...bot, muted: !!row.muted, unread: row.seen ? 0 : 1, last: { mine: false, body }, at: row.at };
}

export async function thread(env,user,url) {
  const dm = await welcome(env,user);
  if (!dm) fail(404,'no_user');
  if (dm.unread) await env.DB.prepare("UPDATE ambassador_events SET seen=1 WHERE member=? AND kind='welcome'").bind(user.id).run();
  const fresh = !url.searchParams.has('before') && Number(url.searchParams.get('since') || 0) < dm.at;
  return privateJson({ with: bot, how: 'ambassador', canSend: false, muted: dm.muted, more: false, request: false,
    cursor: dm.at, messages: fresh ? [{ id: 'dm_barvis', mine: false, at: dm.at, body: dm.last.body, reactions: [] }] : [] });
}

export async function greeting(env,viewer,id) {
  if (!await allowed(env,viewer,'FIRST_COMMENT')) return [];
  const r = await env.DB.prepare(`SELECT a.variant,a.at FROM ambassador_events a JOIN tracks t ON t.id=a.track
    JOIN users u ON u.id=a.member AND t.user_id=u.id WHERE a.track=?1 AND a.withdrawn=0 AND t.barvis_off=0 AND ${publicSong}
    AND ${eligible} AND ${unmuted}`).bind(id,now(env)).first();
  return r ? [{ id: 'welcome_' + id, author: bot, body: templates.first[r.variant], at: r.at,
    judge: false, likes: 0, youLiked: false, artistLiked: false, mark: 0, parentId: null, system: true }] : [];
}
