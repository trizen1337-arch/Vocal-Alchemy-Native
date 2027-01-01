const validId = id => typeof id === 'string' && /^[A-Za-z0-9_-]+$/.test(id);
const defaultOrigin = 'https://deivox.risingsunresell.workers.dev';

// The Worker supplies an HTTPS publicShareUrl and, for older clients, /s/:id.
export function songLink(track, origin) {
  if (!validId(track?.id)) return null;
  const path = '/s/' + track.id;
  const canonical = track.publicShareUrl;
  if (typeof canonical === 'string') {
    const authority = /^https:\/\/[^/?#\\\s@]+/.exec(canonical);
    if (authority && canonical.slice(authority[0].length) === path) {
      try { return new URL(canonical).href; } catch { /* Try the legacy link. */ }
    }
  }
  return track.link === path ? (origin?.startsWith('https://') ? origin : defaultOrigin) + path : null;
}

export const hasSongLink = track => Boolean(track.link || track.publicShareUrl);
export const canShareSongLink = (track, mine) => validId(track.id) && track.kind !== 'photo' && (mine || hasSongLink(track));

export async function resolveSongLink(track, mine, origin, publish) {
  if (!canShareSongLink(track, mine)) return null;
  if (hasSongLink(track)) return songLink(track, origin);
  const published = await publish();
  return published?.id === track.id && published.kind !== 'photo' ? songLink(published, origin) : null;
}
