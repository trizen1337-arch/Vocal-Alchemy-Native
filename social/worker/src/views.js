import { publicOrigin } from './publicLinks.js';
// How people, songs, beats and battles look in an answer. Lists are made
// with one trip to the database however long they are.

import { marks, now, weekOf, DAY } from './util.js';
import { RULES } from './rules.js';
import { kindsOf } from './kinds.js';
import { looks } from './titles.js';

/** Whether titles show (TITLES in wrangler.toml). One Worker has one answer, and person() is called where no env is at hand. */
export const show = { titles: false };
/** What somebody wears, as the apps draw it; the first one goes on their picture. */
export const worn = (text) => (show.titles && text ? text.split(',').map((k) => { const [id, year] = k.split(':'); return looks(id, year ? Number(year) : null); }).filter(Boolean).map(({ what, ...t }) => t) : []);
/** Who runs Deivox and who keeps it clean. It is no achievement, and stands apart from those. */
export const staffOf = (role, owner) => (!show.titles ? null : owner || role === 'admin' ? 'admin' : role === 'mod' ? 'mod' : null);

/** The columns a person needs, under [p]_ names, from a users table called [u]. */
export const personCols = (u, p) =>
  `${u}.id ${p}_id, ${u}.handle ${p}_handle, ${u}.display_name ${p}_name, ${u}.avatar ${p}_avatar, ${u}.verified ${p}_verified, ${u}.created_at ${p}_joined, ${u}.premium_until ${p}_member, ${u}.worn ${p}_worn, ${u}.role ${p}_role, ${u}.owner ${p}_owner`;

export const imagePath = (id) => (id ? `/i/${id}` : null);
export const privateImagePath = (id) => (id ? `/v1/pictures/${id}` : null);

/** A person from a row read with [personCols]. */
export function person(r, p, t = 0) {
  if (!r || !r[`${p}_handle`]) return null;
  const [title] = worn(r[`${p}_worn`]), staff = staffOf(r[`${p}_role`], r[`${p}_owner`]);
  return {
    id: r[`${p}_id`],
    handle: r[`${p}_handle`],
    displayName: r[`${p}_name`],
    avatar: imagePath(r[`${p}_avatar`]),
    verified: !!r[`${p}_verified`],
    rookie: t > 0 && t - r[`${p}_joined`] < RULES.rookieDays * DAY,
    member: (r[`${p}_member`] ?? 0) > (t || Date.now()),
    ...(title && { title }),
    ...(staff && { staff }),
  };
}

/**
 * Whether [t] is the verse of a blind call that nobody has answered: then only whoever sent it hears it. One that ran out,
 * was turned down or taken back stays closed. In another battle that is on or can be heard, it is open.
 */
export const sealedSql = (t) => `(${t}.battle_only = 1 AND EXISTS (SELECT 1 FROM battles w WHERE w.by_track = ${t}.id AND w.blind = 1 AND w.status NOT IN ('voting', 'done'))
  AND NOT EXISTS (SELECT 1 FROM battles w WHERE w.by_track = ${t}.id AND (w.status IN ('voting', 'done') OR (w.status = 'open' AND w.blind = 0)))
  AND NOT EXISTS (SELECT 1 FROM battles w WHERE w.to_track = ${t}.id AND w.status IN ('voting', 'done')))`;
const TRACK_COLS = `t.id, t.kind, t.user_id, t.title, t.description, t.duration_ms, t.status, t.audio_key, t.preview_key, t.live_at, t.created_at,
  t.judged_count, t.feedback_n, t.bonus_listens, t.contest_id, t.cover, t.genre, t.explicit, t.peaks, t.beat_id, t.beat_credit, t.battle_only, t.is_calibration,
  t.featured_at, t.shared, t.likes_n, t.comments_n, t.plays_n, t.reacts, t.rate_sw, t.rate_w, t.guests, t.sound_tags, t.writing_tags, t.going_for, t.barvis_off, ${sealedSql('t')} sealed`;

const TRACK_FROM = `FROM tracks t JOIN users u ON u.id = t.user_id
  LEFT JOIN beats b ON b.id = t.beat_id AND b.status = 'live' LEFT JOIN users bu ON bu.id = b.user_id`;

const counts = (text) => Object.fromEntries(Object.entries(JSON.parse(text)).filter(([, n]) => n > 0));

function trackJson(r, viewerId, t, { slot, liked, reacted, feats, rank, lyrics, asks }) {
  const out = {
    id: r.id,
    kind: r.kind, // song | photo
    title: r.title,
    description: r.description,
    durationMs: r.duration_ms,
    canFinish: r.kind === 'song',
    artist: person(r, 'u', t),
    feats,
    guests: r.guests ? JSON.parse(r.guests) : [], // names of people who aren't here
    status: r.status,
    liveAt: r.live_at,
    likes: r.likes_n,
    comments: r.comments_n,
    plays: r.plays_n,
    cover: r.status === 'uploading' ? privateImagePath(r.cover) : imagePath(r.cover),
    genre: r.genre,
    ...kindsOf(r), // sound: [], writing: []
    explicit: !!r.explicit,
    peaks: r.peaks,
    beat: r.beat_title ? { id: r.beat_id, title: r.beat_title, by: person(r, 'bu', t) } : null,
    beatCredit: r.beat_credit,
    battleOnly: !!r.battle_only,
    featured: !!r.featured_at,
    audio: r.audio_key ? `/v1/media/${r.id}/audio` : null,
    preview: r.preview_key ? `/v1/media/${r.id}/preview` : null,
    contestId: r.contest_id,
    youLiked: liked,
    reactions: counts(r.reacts),
    yourReactions: reacted,
    rank, // in this week's chart, if it is there
  };
  if (r.sealed && viewerId !== r.user_id) {
    Object.assign(out, { sealed: true, audio: null, preview: null, peaks: '', description: '' });
    lyrics = lyrics === undefined ? undefined : '';
  }
  if (slot) {
    out.slot = slot; // organic | push | crew | boost
    out.boosted = slot === 'boost'; // always labeled, never hidden
  }
  if (lyrics !== undefined) out.lyrics = lyrics;
  // Who was asked to be on it: for the one whose song it is, and whoever is asked.
  if (asks && lyrics !== undefined && viewerId === r.user_id) out.asked = asks.map((a) => person(a, 'u', t));
  if (asks?.some((a) => a.user_id === viewerId)) out.asksYou = true;
  // This opens the lobby only. Audio and project downloads require membership.
  if (viewerId && r.kind === 'song' && r.status === 'live' && !r.battle_only && !r.is_calibration) {
    const host = viewerId === r.user_id;
    if (host) out.canLinkProject = true;
    if (r.project && (host || (r.project_version > 0 && (['in', 'asked'].includes(r.project_state) ||
      (r.project_public && r.project_state !== 'out'))))) out.collabId = r.project;
  }
  if (r.shared) out.link = `/s/${r.id}`;
  if (viewerId === r.user_id) {
    if (lyrics !== undefined) { out.goingFor = r.going_for; out.barvisOff = !!r.barvis_off; }
    // The artist sees how judging went; never who judged.
    out.judged = {
      count: r.judged_count, feedbackOnly: r.feedback_n,
      rating: r.rate_w > 0 ? Math.round((r.rate_sw / r.rate_w) * 10) / 10 : null,
      guaranteed: RULES.guaranteedListens,
      bonusLeft: r.bonus_listens,
    };
  }
  return out;
}

/**
 * The songs with these [ids], in that order, as [viewerId] sees them. [slots]
 * says why each is in the Hot feed. Songs that are gone are left out.
 */
export async function trackViews(env, ids, viewerId, { slots = {}, lyrics = false } = {}) {
  const out = [];
  const t = now(env);
  for (let i = 0; i < ids.length; i += 90) {
    const some = ids.slice(i, i + 90);
    const m = marks(some);
    const [rows, liked, reacted, chart, feats, asks] = await env.DB.batch([
      env.DB.prepare(
        `SELECT ${TRACK_COLS}${lyrics ? ', t.lyrics' : ''}, b.title beat_title, ${personCols('u', 'u')}, ${personCols('bu', 'bu')},
          c.id project, c.version project_version, c.anyone project_public, p.state project_state
          ${TRACK_FROM}
          LEFT JOIN shared_songs c ON c.id = t.collab_id AND c.host_id = t.user_id AND c.status = 'open'
            AND NOT EXISTS (SELECT 1 FROM blocks WHERE (blocker_id = ?1 AND blocked_id = c.host_id) OR (blocker_id = c.host_id AND blocked_id = ?1))
          LEFT JOIN shared_people p ON p.song_id = c.id AND p.user_id = ?1
          WHERE t.id IN (${m})`,
      ).bind(viewerId || '', ...some),
      env.DB.prepare(`SELECT track_id FROM likes WHERE user_id = ? AND track_id IN (${m})`).bind(viewerId || '', ...some),
      env.DB.prepare(`SELECT track_id, kind FROM reactions WHERE user_id = ? AND track_id IN (${m})`).bind(viewerId || '', ...some),
      env.DB.prepare(`SELECT value FROM cache WHERE key = ?`).bind(`top:songs:${weekOf(t)}`),
      env.DB.prepare(
        `SELECT f.track_id, ${personCols('u', 'u')} FROM track_feats f JOIN users u ON u.id = f.user_id AND u.banned = 0 WHERE f.track_id IN (${m}) ORDER BY f.created_at, f.rowid`,
      ).bind(...some),
      // Whether the viewer is asked onto it, everywhere; who else is, only for the artist on the song's own page.
      ...(viewerId ? [env.DB.prepare(
        `SELECT a.track_id, a.user_id, ${personCols('u', 'u')} FROM feat_asks a JOIN users u ON u.id = a.user_id AND u.banned = 0
          WHERE a.track_id IN (${m}) AND a.status = 'asked' AND ${lyrics ? '? IN (a.user_id, a.by_id)' : 'a.user_id = ?'} ORDER BY a.created_at`,
      ).bind(...some, viewerId)] : []),
    ]);
    const byId = new Map(rows.results.map((r) => [r.id, r]));
    const likes = new Set(liked.results.map((r) => r.track_id));
    const places = new Map(chart.results.length ? JSON.parse(chart.results[0].value).map((e, n) => [e.id, n + 1]) : []);
    for (const id of some) {
      const r = byId.get(id);
      if (!r) continue;
      const view = trackJson(r, viewerId, t, {
        slot: slots[id],
        liked: likes.has(id),
        reacted: reacted.results.filter((x) => x.track_id === id).map((x) => x.kind),
        rank: places.get(id) ?? null,
        feats: feats.results.filter((f) => f.track_id === id).map((f) => person(f, 'u', t)),
        lyrics: lyrics ? r.lyrics : undefined,
        asks: asks?.results.filter((a) => a.track_id === id),
      });
      if (view.link) view.publicShareUrl = publicOrigin(env) + view.link;
      out.push(view);
    }
  }
  return out;
}

export async function trackView(env, id, viewerId, { slot, lyrics } = {}) {
  return (await trackViews(env, [id], viewerId, { slots: slot ? { [id]: slot } : {}, lyrics }))[0] ?? null;
}

/** The beats with these [ids], in that order. */
export async function beatViews(env, ids, viewerId) {
  if (!ids.length) return [];
  const t = now(env);
  const m = marks(ids);
  const [rows, saved] = await env.DB.batch([
    env.DB.prepare(`SELECT b.*, ${personCols('u', 'u')} FROM beats b JOIN users u ON u.id = b.user_id WHERE b.id IN (${m})`).bind(...ids),
    env.DB.prepare(`SELECT beat_id FROM beat_saves WHERE user_id = ? AND beat_id IN (${m})`).bind(viewerId || '', ...ids),
  ]);
  const byId = new Map(rows.results.map((r) => [r.id, r]));
  const mine = new Set(saved.results.map((r) => r.beat_id));
  return ids.filter((id) => byId.has(id)).map((id) => {
    const r = byId.get(id);
    return {
      id: r.id,
      title: r.title,
      about: r.about,
      genre: r.genre,
      bpm: r.bpm,
      key: r.music_key,
      durationMs: r.duration_ms,
      cover: imagePath(r.cover),
      peaks: r.peaks,
      by: person(r, 'u', t),
      uses: r.uses_n,
      saves: r.saves_n,
      taken: r.taken_n,
      liveAt: r.live_at,
      status: r.status,
      audio: r.audio_key ? `/v1/beats/${r.id}/audio` : null,
      youSaved: mine.has(id),
      yours: r.user_id === viewerId,
    };
  });
}
