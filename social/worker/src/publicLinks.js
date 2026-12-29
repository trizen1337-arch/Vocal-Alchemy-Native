export function publicOrigin(env) {
  const fallback = 'https://deivox.risingsunresell.workers.dev';
  try {
    const url = new URL(env.PUBLIC_SITE_ORIGIN || fallback);
    return url.protocol === 'https:' ? url.origin : fallback;
  } catch {
    return fallback;
  }
}

export const artistPath = handle => '/artist/' + encodeURIComponent(handle);
export const songPath = id => '/s/' + encodeURIComponent(id);

// Used only where the SQL uses u for users and t for tracks.
export const publicArtist = `u.banned = 0 AND u.deleted = 0 AND u.age_hold = 0 AND u.muted_until <= ?
  AND u.age_band IN ('adult', 'unknown')
  AND NOT EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = u.id AND band != 'adult')`;
export const publicSong = `t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0 AND t.is_calibration = 0
  AND t.shared = 1 AND t.audio_key IS NOT NULL`;
