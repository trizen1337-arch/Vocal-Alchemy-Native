import * as ambassador from './ambassador.js';
import { reviewerSql, selectionSql } from './editorialAccess.js';
import { holdBeforeLeaving } from './safety.js';
import { ageView, leavingYoung } from './ages.js';
import { grownSql } from './age.js';
import { leavingQuiet } from './quiet.js';
import { artistPath, publicArtist, publicOrigin } from './publicLinks.js';
import { requireCommunityRules, rulesAccepted } from './communityRules.js';
// Someone's page, what they can change about it, and taking an account away.

import { fail, json, body, now, str, forget, DAY } from './util.js';
import { requireUser, requireFresh, rank } from './auth.js';
import { waiting } from './team.js';
import { stopRenewing } from './pay.js';
import { RULES } from './rules.js';
import { signupsOpen } from './moderation.js';
import { imagePath, trackView, person, personCols, show, staffOf, worn } from './views.js';
import { runAll } from './notices.js';
import { setPicture } from './media.js';
import { drop, userBytes, storageLimit } from './storage.js';
import { leavingShared } from './shared.js';
import { letGo } from './barvis.js';
import { forgetTags } from './kinds.js';

const LINKS = { instagram: 'instagram.com', youtube: 'youtube.com', spotify: 'spotify.com', soundcloud: 'soundcloud.com', tiktok: 'tiktok.com', apple: 'music.apple.com', site: null };

const linksOf = (u) => { try { return JSON.parse(u.links); } catch { return []; } };

/** The links on a profile: https only, and each on the site it says it is. */
function cleanLinks(list) {
  if (!Array.isArray(list)) fail(400, 'bad_links');
  if (list.length > 6) fail(400, 'too_many_links', 'Up to 6 links');
  return list.map((l) => {
    const kind = String(l?.kind || '');
    if (!(kind in LINKS)) fail(400, 'bad_links');
    let text = str(l.url, { min: 3, max: 200, name: 'link' });
    if (!/^https?:\/\//i.test(text)) text = `https://${text}`;
    let url;
    try { url = new URL(text); } catch { fail(400, 'bad_links', "That link doesn't work"); }
    url.protocol = 'https:';
    const host = url.hostname.toLowerCase();
    const want = LINKS[kind];
    if (want && host !== want && !host.endsWith(`.${want}`) && !(kind === 'youtube' && host === 'youtu.be')) {
      fail(400, 'bad_links', `That isn't a ${kind} link`);
    }
    return { kind, url: url.toString() };
  });
}

/** Someone's page: who they are, their numbers, their crew and their battles. */
export async function profileOf(env, id, viewerId) {
  const own = viewerId === id;
  const t = now(env);
  const [user, sums, battles, crew, rel] = await env.DB.batch([
    env.DB.prepare(`SELECT *, (${publicArtist}) share_eligible, NOT ${grownSql('u')} minor, EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = u.id AND band != 'adult') age_signal, EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = u.id AND band = 'adult') age_adult ${own ? `, ${selectionSql('u', '?1')} can_curate, ${reviewerSql('u')} can_review` : ''} FROM users u WHERE id = ?2`).bind(t, id),
    env.DB.prepare(
      `SELECT COUNT(*) tracks, COALESCE(SUM(plays_n), 0) plays, COALESCE(SUM(likes_n), 0) likes, COALESCE(SUM(featured_at IS NOT NULL), 0) featured
         FROM tracks WHERE user_id = ? AND status = 'live' AND is_calibration = 0 AND battle_only = 0`,
    ).bind(id),
    env.DB.prepare(
      `SELECT COUNT(*) n, COALESCE(SUM(winner_id = ?1), 0) wins, COALESCE(SUM(winner_id IS NOT NULL AND winner_id != ?1), 0) losses
         FROM battles WHERE (by_id = ?1 OR to_id = ?1) AND status = 'done'`,
    ).bind(id),
    env.DB.prepare(
      `SELECT c.name, c.slug, c.picture, c.hiring, m.role FROM crew_members m JOIN crews c ON c.id = m.crew_id AND c.status = 'live'
        WHERE m.user_id = ? ORDER BY m.joined_at LIMIT 1`,
    ).bind(id),
    env.DB.prepare(
      `SELECT EXISTS(SELECT 1 FROM follows WHERE follower_id = ?1 AND followee_id = ?2) following,
              EXISTS(SELECT 1 FROM follows WHERE follower_id = ?2 AND followee_id = ?1) followsYou,
              EXISTS(SELECT 1 FROM blocks WHERE blocker_id = ?1 AND blocked_id = ?2) blocked,
              (SELECT COUNT(*) FROM contest_results WHERE user_id = ?2 AND place = 1) contests`,
    ).bind(viewerId || '', id),
  ]);
  const u = user.results[0];
  if (!u) return null;
  const n = sums.results[0];
  const c = crew.results[0];
  const r = rel.results[0];
  const out = {
    id: u.id,
    handle: u.handle,
    displayName: u.display_name,
    publicProfileUrl: u.public_profile && u.share_eligible ? publicOrigin(env) + artistPath(u.handle) : null,
    bio: u.bio,
    avatar: imagePath(u.avatar),
    banner: imagePath(u.banner),
    city: u.city,
    links: linksOf(u),
    verified: !!u.verified,
    rookie: t - u.created_at < RULES.rookieDays * DAY,
    since: u.created_at,
    online: !u.hide_online && u.last_active > t - RULES.onlineMs,
    followers: u.followers_n,
    following: u.following_n,
    tracks: n.tracks,
    plays: n.plays,
    likes: n.likes,
    featured: n.featured,
    crowns: u.crowns,
    respect: u.props,
    judged: u.judgments,
    battles: { n: battles.results[0].n, wins: battles.results[0].wins, losses: battles.results[0].losses },
    contestWins: r.contests,
    crew: c ? { name: c.name, slug: c.slug, picture: imagePath(c.picture), hiring: !!c.hiring, role: c.role } : null,
    premium: u.premium_until > t,
  };
  if (!u.minor || own) {
    const tags = worn(u.worn), staff = staffOf(u.role, u.owner);
    if (tags.length) Object.assign(out, { title: tags[0], tags });
    if (staff) out.staff = staff;
  }
  if (own && show.titles) out.titlesOn = true;
  if (u.pinned_track) out.pinned = await trackView(env, u.pinned_track, viewerId);
  if (out.pinned && out.pinned.status !== 'live') out.pinned = null;
  if (own) {
    out.role = u.role;
    out.mutedUntil = u.muted_until > t ? u.muted_until : null;
    if (rank(u)) { out.team = rank(u); out.waiting = await waiting(env, u); }
    out.credits = u.credits;
    out.memberUntil = u.premium_until > t ? u.premium_until : null;
    out.hideOnline = !!u.hide_online;
    out.barvisOff = !!u.barvis_off;
    out.othersMaySend = !u.no_sends;
    out.suggestMe = !u.no_fits;
    out.hereFor = u.here_for;
    if (u.owner && await ambassador.allowed(env,u,'POSTS').catch(() => false)) out.canPostAsBarvis = true;
    out.messagesFrom = u.dm_from;
    out.storageUsed = await userBytes(env, id);
    out.storageLimit = storageLimit(env, u);
    out.hasPassword = !!u.password_hash;
    out.twoStep = !!u.totp_on;
    out.rulesAccepted = await rulesAccepted(env, id);
    out.owner = !!u.owner;
    out.canCurate = !!u.can_curate;
    out.canReview = !!u.can_review;
    out.judgeFor = u.judge_for;
    const age = await ageView(env, u);
    if (age.young) out.young = age.young;
    out.plain = age.plain;
    if (age.askAdult) out.askAdult = true;
  } else if (u.minor) {
    // Of somebody under 18 others see a name and songs, and nothing to find or reach them by.
    Object.assign(out, { bio: '', city: '', links: [], avatar: null, banner: null, online: false, crew: null, publicProfileUrl: null, noContact: true, youFollow: !!r.following, followsYou: false, youBlocked: !!r.blocked });
  } else if (viewerId) {
    out.youFollow = !!r.following;
    out.followsYou = !!r.followsYou;
    out.youBlocked = !!r.blocked;
  }
  return out;
}

export async function me(request, env) {
  const user = await requireUser(request, env);
  return json({ user: await profileOf(env, user.id, user.id), open: await signupsOpen(env) });
}

/** To listen, to make music, or both. */
export const hereForOf = (x) => (['listen', 'make', 'both'].includes(x) ? x : fail(400, 'bad_field', 'Say whether you listen, make music, or both'));

/** PATCH /v1/me {displayName?, bio?, city?, links?, pinnedTrackId?, hideOnline?, messagesFrom?, barvisOff?, othersMaySend?, suggestMe?, hereFor?} */
export async function updateMe(request, env) {
  const user = await requireUser(request, env);
  const b = await body(request);
  if (['displayName', 'bio', 'city', 'links'].some(field => Object.hasOwn(b, field))
    || (b.pinnedTrackId !== undefined && b.pinnedTrackId !== null)) {
    await requireCommunityRules(request, env, 'editPublicProfile');
  }
  const name = b.displayName !== undefined ? str(b.displayName, { min: 1, max: 40, name: 'name' }) : user.display_name;
  const bio = b.bio !== undefined ? str(b.bio, { max: 300, name: 'bio' }) : user.bio;
  const city = b.city !== undefined ? str(b.city, { max: 40, name: 'place' }) : user.city;
  const links = b.links !== undefined ? JSON.stringify(cleanLinks(b.links)) : user.links;
  const hide = b.hideOnline !== undefined ? (b.hideOnline === true ? 1 : 0) : user.hide_online;
  const quiet = b.barvisOff !== undefined ? (b.barvisOff === true ? 1 : 0) : user.barvis_off;
  const alone = b.othersMaySend !== undefined ? (b.othersMaySend === true ? 0 : 1) : user.no_sends;
  const unnamed = b.suggestMe !== undefined ? (b.suggestMe === true ? 0 : 1) : user.no_fits;
  const from = b.messagesFrom !== undefined ? (['requests', 'connected'].includes(b.messagesFrom) ? b.messagesFrom : fail(400, 'bad_field')) : user.dm_from;
  const hereFor = b.hereFor !== undefined ? hereForOf(b.hereFor) : user.here_for;
  let pinned = user.pinned_track;
  if (b.pinnedTrackId !== undefined) {
    pinned = b.pinnedTrackId === null ? null
      : (await env.DB.prepare(`SELECT id FROM tracks WHERE id = ? AND user_id = ? AND status = 'live'`).bind(String(b.pinnedTrackId), user.id).first())?.id;
    if (pinned === undefined) fail(404, 'no_track');
  }
  await runAll(env, [
    env.DB.prepare(`UPDATE users SET display_name = ?, bio = ?, city = ?, links = ?, hide_online = ?, dm_from = ?, pinned_track = ?, barvis_off = ?, no_sends = ?, no_fits = ?, here_for = ? WHERE id = ?`)
      .bind(name, bio, city, links, hide, from, pinned, quiet, alone, unnamed, hereFor, user.id),
    // Switched off for good: nothing more waits, and what was paid for it comes back.
    ...(quiet && !user.barvis_off ? await letGo(env, 'user_id = ?', user.id) : []),
  ]);
  return json({ user: await profileOf(env, user.id, user.id) });
}

/** PUT or DELETE /v1/me/avatar and /v1/me/banner */
export async function myPicture(request, env, which, on) {
  const user = await requireUser(request, env);
  await setPicture(request, env, user, { kind: which, table: 'users', column: which, id: user.id, old: user[which], on });
  return json({ user: await profileOf(env, user.id, user.id) });
}

/** GET /v1/me/blocks */
export async function myBlocks(request, env) {
  const user = await requireUser(request, env);
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')} FROM blocks b JOIN users u ON u.id = b.blocked_id WHERE b.blocker_id = ? AND u.deleted = 0 ORDER BY b.created_at DESC LIMIT 200`,
  ).bind(user.id).all()).results;
  const users = rows.map((r) => person(r, 'u'));
  if (ambassador.enabled(env) && await env.DB.prepare('SELECT 1 FROM blocks WHERE blocker_id=? AND blocked_id=?').bind(user.id,ambassador.bot.id).first()) users.push(ambassador.bot);
  return json({ users });
}

/**
 * DELETE /v1/me: the account and everything it put here. Songs, beats,
 * pictures and files leave storage; what others wrote stays, and the handle
 * is free again.
 */
export async function deleteMe(request, env) {
  const user = await requireUser(request, env);
  if (user.password_hash) requireFresh(env, user);
  await erase(env, user);
  return json({ ok: true });
}
/** The account of [user] and all of it, asked for by themselves or by the parent who looks after it (ages.js). */
export async function erase(env, user) {
  if (user.owner && (await env.DB.prepare(`SELECT 1 FROM users WHERE id != ? AND deleted = 0 LIMIT 1`).bind(user.id).first())) {
    fail(409, 'owner_stays', "The owner's account stays as long as others use Deivox");
  }
  await holdBeforeLeaving(env, user.id);
  // Nobody goes on paying for an account that is gone.
  await stopRenewing(env, user.id);
  const id = user.id;
  const [files, crews, rooms, tagged] = (await env.DB.batch([
    // The ledger knows everything they stored; a contest's beat stays with the contest.
    env.DB.prepare(`SELECT key FROM files WHERE user_id = ? AND kind != 'contest'`).bind(id),
    env.DB.prepare(`SELECT c.id, (SELECT m.user_id FROM crew_members m WHERE m.crew_id = c.id AND m.user_id != ?1 ORDER BY m.role = 'mod' DESC, m.joined_at LIMIT 1) heir
                      FROM crews c WHERE c.owner_id = ?1 AND c.status = 'live'`).bind(id),
    env.DB.prepare(`SELECT r.id, (SELECT m.user_id FROM room_members m WHERE m.room_id = r.id AND m.user_id != ?1 ORDER BY m.role = 'mod' DESC, m.joined_at LIMIT 1) heir
                      FROM rooms r WHERE r.owner_id = ?1 AND r.kind != 'crew' AND r.status = 'live'`).bind(id),
    env.DB.prepare(`SELECT DISTINCT genre, sound_tags, writing_tags FROM tracks WHERE user_id = ? AND (sound_tags != '' OR writing_tags != '')`).bind(id),
  ])).map((r) => r.results);
  await leavingShared(env, id);
  await leavingQuiet(env, id);
  await drop(env, files.map((r) => r.key));
  const q = (sql, ...p) => env.DB.prepare(sql).bind(...p);
  await runAll(env, [
    q('DELETE FROM community_rules_acceptances WHERE user_id = ?', id),
    q('DELETE FROM play_beta_entries WHERE user_id = ? AND holds_seat = 0', id),
    q("UPDATE play_beta_entries SET status = 'withdrawn', user_id = NULL, updated_at = ? WHERE user_id = ?", now(env), id),
    q('DELETE FROM account_age_signals WHERE user_id = ?', id),
    ...leavingYoung(env, id),
    q('DELETE FROM editorial_assignments WHERE user_id = ?', id),
    q(`UPDATE tracks SET status = 'removed', title = 'Deleted song', bytes = 0, audio_key = NULL, preview_key = NULL, cover = NULL, lyrics = '', description = '', beat_credit = '', guests = '', shared = 0,
         sound_tags = '', writing_tags = '', going_for = '', facts = '', meant = '' WHERE user_id = ?`, id),
    q(`UPDATE beats SET status = 'removed', title = 'Deleted beat', about = '', bytes = 0, audio_key = NULL, cover = NULL WHERE user_id = ?`, id),
    q(`UPDATE battles SET status = 'cancelled' WHERE status IN ('open', 'voting') AND (by_id = ?1 OR to_id = ?1)`, id),
    q(`UPDATE battles SET title = '' WHERE by_id = ? AND title != ''`, id),
    q(`UPDATE collabs SET title = 'A song together' WHERE owner_id = ?`, id),
    q(`UPDATE cyphers SET status = 'removed', title = 'A cypher', beat_title = '', beat_key = NULL WHERE host_id = ?`, id),
    q(`DELETE FROM cypher_spots WHERE user_id = ?`, id),
    // Leagues and Battle Radio. Matches that were drawn stay, as battles do, with "Deleted account" in them;
    // so does what was paid for a place, for the books.
    q(`DELETE FROM league_entries WHERE artist = ?`, id),
    q(`DELETE FROM league_verses WHERE artist = ?`, id),
    q(`DELETE FROM playlist_pitches WHERE artist = ?`, id),
    q(`UPDATE battle_spotlights SET editor = '' WHERE editor = ?`, id),
    q(`UPDATE comments SET status = 'removed', body = '' WHERE user_id = ?`, id),
    q(`UPDATE messages SET status = 'removed', body = '' WHERE from_id = ?`, id),
    q(`UPDATE room_messages SET status = 'removed', body = '', touched_at = ? WHERE user_id = ?`, now(env), id),
    q(`UPDATE rooms SET last_body = '', last_by = NULL WHERE last_by = ?`, id),
    // Deivox's own playlists stay Deivox's when whoever made them goes.
    q(`UPDATE playlists SET user_id = COALESCE((SELECT id FROM users WHERE owner = 1 AND id != ?1), user_id) WHERE user_id = ?1 AND official = 1`, id),
    q(`DELETE FROM artist_spotlights WHERE artist_id = ?1 OR added_by = ?1`, id),
    // What they wrote for the team stays with the artist who paid for it, without their name; what they had in hand goes back into the line.
    q(`UPDATE team_reviews SET status = 'waiting', by_id = NULL, taken_at = NULL, heard_ms = 0 WHERE by_id = ? AND status = 'taken'`, id),
    q(`UPDATE radio SET note = '' WHERE added_by = ?`, id),
    q(`UPDATE playlists SET status = 'removed', title = 'Deleted playlist', about = '' WHERE user_id = ?`, id),
    ...['crews.picture', 'crews.banner', 'rooms.picture', 'contests.banner', 'news.picture'].map((x) => x.split('.')).map(([table, col]) =>
      q(`UPDATE ${table} SET ${col} = NULL WHERE ${col} IN (SELECT id FROM images WHERE user_id = ?)`, id)),
    ...['DELETE FROM images WHERE user_id = ?', 'DELETE FROM collab_files WHERE user_id = ?', 'DELETE FROM track_feats WHERE user_id = ?', 'DELETE FROM feat_asks WHERE user_id = ?', 'DELETE FROM feat_asks WHERE by_id = ?',
      'DELETE FROM track_tags WHERE track_id IN (SELECT id FROM tracks WHERE user_id = ?)',
      'DELETE FROM notices WHERE user_id = ?', 'DELETE FROM notices WHERE actor_id = ?', 'DELETE FROM follows WHERE follower_id = ?',
      'DELETE FROM follows WHERE followee_id = ?', 'DELETE FROM likes WHERE user_id = ?', 'DELETE FROM reactions WHERE user_id = ?', 'DELETE FROM comment_likes WHERE user_id = ?',
      'DELETE FROM chat_reactions WHERE user_id = ?', 'DELETE FROM room_message_likes WHERE user_id = ?', 'DELETE FROM playlist_tracks WHERE track_id IN (SELECT id FROM tracks WHERE user_id = ?)',
      'DELETE FROM beat_saves WHERE user_id = ?', 'DELETE FROM dm_threads WHERE user_id = ?', 'DELETE FROM dm_threads WHERE other_id = ?',
      'DELETE FROM room_members WHERE user_id = ?', 'DELETE FROM crew_members WHERE user_id = ?', 'DELETE FROM crew_requests WHERE user_id = ?',
      'DELETE FROM visits WHERE visitor_id = ?', 'DELETE FROM visits WHERE user_id = ?', 'DELETE FROM play_places WHERE user_id = ?',
      'DELETE FROM memberships WHERE user_id = ?', 'DELETE FROM subscriptions WHERE user_id = ?', "DELETE FROM orders WHERE user_id = ? AND status = 'open'", 'DELETE FROM hearings WHERE user_id = ?', 'DELETE FROM team_reviews WHERE user_id = ?',
      'DELETE FROM radio WHERE track_id IN (SELECT id FROM tracks WHERE user_id = ?)', 'DELETE FROM career_claims WHERE user_id = ?', 'DELETE FROM checkins WHERE user_id = ?', 'DELETE FROM user_titles WHERE user_id = ?', 'DELETE FROM sessions WHERE user_id = ?',
      'DELETE FROM password_claims WHERE user_id = ?', 'DELETE FROM barvis_notes WHERE user_id = ?', 'DELETE FROM style_says WHERE user_id = ?', 'DELETE FROM problems WHERE user_id = ?', 'DELETE FROM blocks WHERE blocker_id = ?'].map((sql) => q(sql, id)),
    q('DELETE FROM editorial_collaborators WHERE user_id = ?1 OR track_id IN (SELECT id FROM tracks WHERE user_id = ?1)', id),
    ...forgetTags(env, tagged),
    // What they ran goes to whoever has been there longest, or closes.
    ...crews.flatMap((c) => (c.heir
      ? [q(`UPDATE crews SET owner_id = ? WHERE id = ?`, c.heir, c.id), q(`UPDATE crew_members SET role = 'owner' WHERE crew_id = ? AND user_id = ?`, c.id, c.heir)]
      : [q(`UPDATE crews SET status = 'removed', name = 'Closed', about = '', slug = 'gone-' || id, invite_code = 'GONE' || id WHERE id = ?`, c.id), q(`UPDATE rooms SET status = 'removed', name = 'Closed', topic = '' WHERE crew_id = ?`, c.id)])),
    ...rooms.flatMap((r) => (r.heir
      ? [q(`UPDATE rooms SET owner_id = ? WHERE id = ?`, r.heir, r.id), q(`UPDATE room_members SET role = 'owner' WHERE room_id = ? AND user_id = ?`, r.id, r.heir)]
      : [q(`UPDATE rooms SET status = 'removed', name = 'Closed', topic = '' WHERE id = ?`, r.id)])),
    q(`UPDATE users SET handle = ?, display_name = 'Deleted account', bio = '', city = '', links = '[]', avatar = NULL, banner = NULL, worn = '', pinned_track = NULL,
         password_hash = NULL, recovery_hash = '', totp_secret = NULL, totp_on = 0, google_subject = NULL, verified_email = NULL, email_password_hash = NULL, age_band = 'unknown', age_hold = 0, age_source = NULL, age_recorded_at = NULL, role = 'user', owner = 0, muted_until = 0, premium_until = 0, banned = 1, deleted = 1, followers_n = 0, following_n = 0 WHERE id = ?`, `gone_${id.slice(2)}`, id),
    forget(env, 'hot'),
  ]);
}
