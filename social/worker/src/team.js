// What the team can do, who of it can do what, and the record of it.
//
// Mods keep the place clean and pick what's worth hearing: everything they
// do can be undone. Admins also take things down for good, close accounts
// and run contests and news. Money, admins and gifts of credits stay with
// the owner. Nobody decides about themselves or about someone who stands
// beside or above them.

import { fail, json, body, int, now, newId, str, forget, marks, HOUR, DAY, flag } from './util.js';
import { mapCounts } from './listener/mapcount.js';
import { requireUser, requireAdmin, requireAbove, requireFresh, requireTeam, rank, standing } from './auth.js';
import { RULES } from './rules.js';
import { REASONS, target, setStatus, readiness, signupsOpen } from './moderation.js';
import { userByHandle } from './graph.js';
import { notice, runAll } from './notices.js';
import { siteBytes, siteLimit, webBytes } from './storage.js';
import { person, personCols } from './views.js';
import { shopOpen, shopReady, takings } from './pay.js';
import { waitingReviews } from './teamreviews.js';
import { serve } from './media.js';
import { pickState } from './editorialPicks.js';
import { isIndependent } from './editorialConflicts.js';
import { eligible, holdsRole, KEYS } from './editorialAccess.js';
import { held, closedBySafety } from './safety.js';

const NEEDS = {
  radio: 1, shelf: 1, beatday: 1, dismiss: 1, hide: 1, restore: 1, picture_off: 1, picture_on: 1, warn: 1, mute: 1, unmute: 1,
  remove: 2, ban: 2, unban: 2, verify: 2, member: 2, reset: 2, role: 2, untest: 2, credits: 3,
};
const TO_PEOPLE = ['warn', 'mute', 'unmute', 'ban', 'unban'];
const ACTS = ['dismiss', 'hide', 'restore', 'remove', 'picture_off', 'picture_on', ...TO_PEOPLE];
const SAID = ['hide', 'restore', 'remove', 'picture_off', 'picture_on', 'warn', 'mute', 'unmute']; // the person hears of these

/** The pictures people put on things, each by the column it stands in. The team can take one off and leave the rest. */
const PICTURES = { user: ['avatar', 'banner'], track: ['cover'], beat: ['cover'], playlist: ['cover'], crew: ['picture', 'banner'], room: ['picture'] };
const spot = (type, id, which) => `${type}:${id}:${which}`;
/** The last picture the team took off there, while its file is still kept. */
const takenOff = (env, type, id, which) => env.DB.prepare(`SELECT id, taken_at FROM images WHERE taken_from = ? ORDER BY taken_at DESC LIMIT 1`).bind(spot(type, id, which)).first();

/** A line in the record, as a statement for a batch. */
export const logged = (env, by, action, type, id, { about = null, note = '', was = null, auditId = newId('m_'), onlyChanged = false } = {}) => env.DB.prepare(
  `INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, note, created_at, person_id, was)
   SELECT ?, ?, ?, ?, ?, ?, ?, ?, ? ${onlyChanged ? 'WHERE changes() > 0' : ''}`,
).bind(auditId, by.id, action, type, id, String(note).slice(0, 500), now(env), about, was);

// What is between an account and the admins, and what only the owner decides on.
// Neither stands in the record for those it isn't meant for, wherever it is read.
const FOR_ADMINS = ['credits', 'reset_password', 'member', 'role', 'editorial_permission', 'editorial_title', 'test_song', 'untest_song', 'problem_done', 'problem_open'];
const FOR_OWNER = ['editorial_reward_policy', 'enrollment_policy', 'age_hold', 'age_reviewed', 'young_ok', 'young_no'];
const readable = (user) => {
  const kept = [...(rank(user) > 1 ? [] : FOR_ADMINS), ...(user.owner ? [] : FOR_OWNER)];
  return kept.length ? `AND m.action NOT IN (${kept.map((a) => `'${a}'`).join(', ')})` : '';
};
// A judge's words stay out of what the team reads about a person: beside a name they'd say who judged.
const NO_JUDGE = `(m.target_type != 'comment' OR EXISTS (SELECT 1 FROM comments c WHERE c.id = m.target_id AND c.anonymous = 0))`;

const PERSON = `id, handle, display_name, role, owner, banned, deleted, verified, premium_until, muted_until, created_at, credits`;
const nameOf = (type, row) => (type === 'user' ? row.display_name || row.handle : ['message', 'room_message', 'comment'].includes(type) ? '' : row.title || row.name || '');
const wasUs = (env, type, id) => env.DB.prepare(`SELECT action, was FROM mod_actions WHERE target_type = ? AND target_id = ? AND action IN ('hide', 'remove', 'restore') ORDER BY rowid DESC LIMIT 1`).bind(type, id).first();

/** What it is about, and whose it is. What people wrote in private is there for the team only when someone reported it. */
async function find(env, type, id) {
  // What the safety desk has isn't there for the team, admins included.
  if (await held(env, type, id)) fail(403, 'with_owner', 'The owner is looking after this');
  const { t, row } = await target(env, type, id);
  const room = type === 'room_message' ? await env.DB.prepare(`SELECT kind FROM rooms WHERE id = ?`).bind(row.room_id).first() : type === 'room' ? row : null;
  if (type === 'message' || (room && room.kind !== 'public')) {
    if (!(await env.DB.prepare(`SELECT 1 FROM reports WHERE target_type = ? AND target_id = ? LIMIT 1`).bind(type, id).first())) fail(404, 'no_target');
  }
  const who = await env.DB.prepare(`SELECT ${PERSON} FROM users WHERE id = ?`).bind(row[t.owner]).first();
  return { t, row, who, judge: type === 'comment' && !!row.anonymous };
}

/** Why [user] can't decide about [who], or null when they can. */
async function barred(env, user, { who, judge, row }) {
  if (user.owner) return null;
  if (who.id === user.id) return ['yours', 'This is yours. Someone else on the team has to decide'];
  if (standing(who) >= rank(user)) return standing(who) > 1 ? ['owner_only', 'Only the owner can do that to an admin'] : ['ask_admin', 'They’re on the team too. An admin has to decide'];
  if (judge && (await env.DB.prepare(`SELECT 1 FROM tracks WHERE id = ? AND user_id = ?`).bind(row.track_id, user.id).first())) return ['yours', 'This is about your song. Someone else on the team has to decide'];
  return null;
}

const clean = (s, max) => String(s ?? '').replaceAll('|', '/').replace(/\s+/g, ' ').trim().slice(0, max);

/** Being closed out ends what somebody was trusted with, and a review they had taken goes back in the line. The owner's stays. */
export const endTrust = (env, userId) => [
  env.DB.prepare(`UPDATE users SET role = 'user' WHERE id = ? AND owner = 0`).bind(userId),
  env.DB.prepare(`DELETE FROM editorial_assignments WHERE user_id = ? AND kind = 'permission' AND enabled = 1 AND user_id NOT IN (SELECT id FROM users WHERE owner = 1)`).bind(userId),
  releaseReviews(env, userId),
];
/** Songs someone took to review go back into the line. */
export const releaseReviews = (env, userId) => env.DB.prepare(`UPDATE team_reviews SET status = 'waiting', by_id = NULL,
  taken_at = NULL, ping_at = NULL, heard_ms = 0 WHERE by_id = ? AND status = 'taken'`).bind(userId);

/** POST /v1/admin/actions {action, targetType, targetId, reason?, note?, hours?} */
export async function act(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const b = await body(request);
  const action = String(b.action || '');
  const type = String(b.targetType || '');
  const id = String(b.targetId || '');
  if (!ACTS.includes(action)) fail(400, 'bad_action');
  if (rank(user) < NEEDS[action]) fail(403, 'ask_admin', 'That takes an admin');
  const found = await find(env, type, id);
  const { t, row, who, judge } = found;
  if (TO_PEOPLE.includes(action) && who.id === user.id) fail(400, 'self');
  if (action === 'unban' && !user.owner && (await closedBySafety(env, who.id))) fail(403, 'with_owner', 'The owner is looking after this');
  const no = await barred(env, user, found);
  if (no) fail(403, ...no);
  // Silence would stop the work the owner gave them, so a mod doesn't decide it alone.
  if (['mute', 'unmute'].includes(action) && rank(user) < 2 && (await holdsRole(env, who))) fail(403, 'ask_admin', 'They help run Deivox too. An admin has to decide');
  const reason = b.reason ? (REASONS.includes(b.reason) ? b.reason : fail(400, 'bad_reason')) : '';
  const note = b.note ? str(b.note, { max: 500, name: 'note' }) : '';
  const at = now(env);
  const stmts = [];
  let was = null;
  let extra = '';
  const close = (status) => env.DB.prepare(`UPDATE reports SET status = ? WHERE target_type = ? AND target_id = ? AND status = 'open'`).bind(status, type, id);
  const weight = (sql) => judge && env.DB.prepare(`UPDATE users SET penalty = ${sql} WHERE id = ?`).bind(who.id);
  switch (action) {
    case 'hide':
    case 'remove': {
      if (t.person) fail(400, 'use_ban');
      if (row.status === 'removed') fail(409, 'gone', 'It’s down already');
      const last = await wasUs(env, type, id);
      was = row.status === 'hidden' ? last?.was ?? 'live' : row.status;
      stmts.push(...setStatus(env, type, t, row, action === 'hide' ? 'hidden' : 'removed'), close('upheld'));
      // Words of a judge the team takes away cost that judge some weight, once.
      if (last?.action !== 'hide') stmts.push(weight(`MAX(${RULES.minJudgeWeight}, penalty * ${RULES.removedCommentWeightFactor})`));
      break;
    }
    case 'restore': {
      if (t.person) fail(400, 'use_unban');
      const last = await wasUs(env, type, id);
      const ours = ['hide', 'remove'].includes(last?.action);
      if (row.status === 'removed' && !ours) fail(409, 'not_ours', 'They took it down themselves');
      if (row.status === 'removed' && rank(user) < 2) fail(403, 'ask_admin', 'That takes an admin');
      if (t.files && row.status === 'removed' && !row.audio_key && row.kind !== 'photo') fail(409, 'files_gone', 'Its files are deleted, so it can’t come back');
      if (!['removed', 'hidden'].includes(row.status)) fail(409, 'is_up', 'It’s up already');
      stmts.push(...setStatus(env, type, t, row, (ours && last.was) || 'live'), close('dismissed'));
      if (ours) stmts.push(weight(`MIN(1, penalty / ${RULES.removedCommentWeightFactor})`));
      break;
    }
    // Off at once, and its file waits as long as a removed song's does, so it can come back.
    case 'picture_off': {
      const which = PICTURES[type]?.includes(b.which) ? b.which : fail(400, 'bad_picture');
      if (!row[which]) fail(409, 'gone', 'There’s no picture there');
      if (row.kind === 'photo') fail(400, 'use_hide', 'The picture is all there is to it. Hide it instead');
      extra = which;
      stmts.push(
        env.DB.prepare(`UPDATE images SET taken_at = ?, taken_from = ? WHERE id = ? AND EXISTS (SELECT 1 FROM ${t.table} WHERE id = ? AND ${which} = ?)`).bind(at, spot(type, id, which), row[which], id, row[which]),
        env.DB.prepare(`UPDATE ${t.table} SET ${which} = NULL WHERE id = ? AND ${which} = ?`).bind(id, row[which]),
        ...['discover', 'hot', 'radio'].map((k) => forget(env, k)),
      );
      break;
    }
    case 'picture_on': {
      const which = PICTURES[type]?.includes(b.which) ? b.which : fail(400, 'bad_picture');
      const old = await takenOff(env, type, id, which);
      if (!old) fail(409, 'files_gone', 'Its file is deleted, so it can’t come back');
      if (row[which]) fail(409, 'is_up', 'There’s a newer picture there');
      extra = which;
      stmts.push(
        env.DB.prepare(`UPDATE ${t.table} SET ${which} = ? WHERE id = ? AND ${which} IS NULL`).bind(old.id, id),
        env.DB.prepare(`UPDATE images SET taken_at = NULL, taken_from = NULL WHERE id = ? AND EXISTS (SELECT 1 FROM ${t.table} WHERE id = ? AND ${which} = ?)`).bind(old.id, id, old.id),
        ...['discover', 'hot', 'radio'].map((k) => forget(env, k)),
      );
      break;
    }
    case 'dismiss':
      stmts.push(close('dismissed'));
      break;
    case 'warn':
      if (!reason) fail(400, 'bad_reason', 'Say what it’s about');
      stmts.push(!t.person && close('upheld'));
      break;
    case 'mute': {
      const hours = int(b.hours, { min: 1, max: 24 * 90, name: 'hours' });
      extra = String(hours);
      stmts.push(env.DB.prepare(`UPDATE users SET muted_until = ? WHERE id = ?`).bind(at + hours * HOUR, who.id));
      break;
    }
    case 'unmute':
      stmts.push(env.DB.prepare(`UPDATE users SET muted_until = 0 WHERE id = ?`).bind(who.id));
      break;
    case 'ban':
    case 'unban':
      requireFresh(env, user);
      stmts.push(env.DB.prepare(`UPDATE users SET banned = ? WHERE id = ? AND deleted = 0`).bind(action === 'ban' ? 1 : 0, who.id), forget(env, 'hot'), forget(env, 'discover'), forget(env, 'radio'));
      // A ban ends what they were trusted with. Lifting it lets them back in, and nothing more: a role is given again or it isn't.
      if (action === 'ban') {
        was = [who.role, ...(await env.DB.prepare(`SELECT key FROM editorial_assignments WHERE user_id = ? AND kind = 'permission' AND enabled = 1`).bind(who.id).all()).results.map((r) => r.key)].join(',');
        stmts.push(
          env.DB.prepare(`DELETE FROM sessions WHERE user_id = ?`).bind(who.id), close('upheld'),
          ...endTrust(env, who.id),
        );
      }
      break;
  }
  await runAll(env, [
    ...stmts,
    logged(env, user, action, type, id, { about: who.id, was, note: [extra && (action === 'mute' ? `${extra} h` : extra), reason, note].filter(Boolean).join(': ') }),
    // Whoever it's about hears what happened and why, never who it was.
    SAID.includes(action) && who.id !== user.id && notice(env, {
      to: who.id, key: `team:${['mute', 'unmute'].includes(action) ? 'mute' : `${type}:${id}`}`, kind: 'team', track: type === 'track' ? id : null,
      body: [action, type, reason, extra, clean(nameOf(type, row), 50), clean(note, 90)].join('|'),
    }),
  ]);
  return json({ ok: true });
}

// The sheet behind "Team tools" ---------------------------------------------

const line = (r) => ({ at: r.created_at, by: r.by_name || r.by_handle || 'Someone', action: r.action, note: r.note, type: r.target_type });
const LOG = `m.*, u.handle by_handle, u.display_name by_name FROM mod_actions m LEFT JOIN users u ON u.id = m.admin_id`;

/** GET /v1/team/:type/:id : how it stands, what this member of the team can do about it, and what was done before. */
export async function card(request, env, type, id) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const found = await find(env, type, id);
  const { t, row, who, judge } = found;
  const at = now(env);
  const no = await barred(env, user, found);
  const last = t.person ? null : await wasUs(env, type, id);
  const role = await holdsRole(env, who);
  const [open, log, warned, radio, shelves] = (await env.DB.batch([
    env.DB.prepare(`SELECT reason, note FROM reports WHERE target_type = ? AND target_id = ? AND status = 'open' ORDER BY created_at DESC LIMIT 50`).bind(type, id),
    t.person
      ? env.DB.prepare(`SELECT ${LOG} WHERE (m.person_id = ?1 OR (m.target_type = 'user' AND m.target_id = ?1)) AND ${NO_JUDGE} ${readable(user)} ORDER BY m.created_at DESC, m.rowid DESC LIMIT 20`).bind(id)
      : env.DB.prepare(`SELECT ${LOG} WHERE m.target_type = ? AND m.target_id = ? ${readable(user)} ORDER BY m.created_at DESC, m.rowid DESC LIMIT 10`).bind(type, id),
    env.DB.prepare(`SELECT SUM(action = 'warn') warned, SUM(action IN ('hide', 'remove')) taken FROM mod_actions m WHERE person_id = ? AND created_at > ? ${judge ? '' : `AND ${NO_JUDGE}`}`).bind(who.id, at - 90 * DAY),
    env.DB.prepare(`SELECT r.note, u.handle, u.display_name FROM radio r LEFT JOIN users u ON u.id = r.added_by WHERE r.track_id = ?`).bind(id),
    env.DB.prepare(`SELECT p.title FROM playlist_tracks x JOIN playlists p ON p.id = x.playlist_id AND p.official = 1 AND p.status = 'live' WHERE x.track_id = ? LIMIT 5`).bind(id),
  ])).map((r) => r.results);
  const can = [];
  // Each picture on it, and each the team took off that can still come back.
  const pictures = [];
  for (const which of PICTURES[type] ?? []) {
    const off = row[which] ? null : await takenOff(env, type, id, which);
    if (row[which] || off) pictures.push({ which, path: `/v1/team/${type}/${encodeURIComponent(id)}/picture/${which}`, off: !!off });
  }
  const add = (...list) => { for (const a of list) if (rank(user) >= NEEDS[a]) can.push(a); };
  const song = type === 'track' && row.status === 'live' && row.kind === 'song' && !row.is_calibration && !row.battle_only;
  const editorial = song ? await pickState(env, user, id, at) : null;
  // Nobody picks what they have a part in. Taking it off the radio is another matter.
  const own = song ? !(await isIndependent(env, user, id)) : type === 'beat' && row.user_id === user.id;
  if (song && !own) add('radio', 'shelf');
  else if (song && radio.length) add('radio');
  if (type === 'track' && row.is_calibration && (who.id === user.id || !no)) add('untest');
  if (editorial && (editorial.can_approve || row.featured_at !== null)) can.push('feature');
  if (type === 'beat' && row.status === 'live' && !own) add('beatday');
  if (!no) {
    if (open.length) add('dismiss');
    if (!t.person) {
      const back = !t.files || row.audio_key || row.kind === 'photo';
      if (row.status !== 'removed') { if (row.status !== 'hidden' || open.length) add('hide'); if (row.status === 'hidden') add('restore'); add('remove'); }
      else if (rank(user) > 1 && back && ['hide', 'remove'].includes(last?.action)) add('restore');
    }
    if (row.kind !== 'photo' && pictures.some((p) => !p.off)) add('picture_off');
    if (pictures.some((p) => p.off)) add('picture_on');
    if (who.id !== user.id && !who.deleted) add('warn', ...(role && rank(user) < 2 ? [] : [who.muted_until > at ? 'unmute' : 'mute']), who.banned ? 'unban' : 'ban');
  }
  if (t.person && !who.deleted) {
    if (!no) add('verify', 'member');
    if (!no && who.id !== user.id && !who.owner) add(...(role && !user.owner ? [] : ['reset']), 'role');
    add('credits');
  }
  return json({
    can,
    why: no?.[1] ?? null,
    pictures,
    item: t.person ? null : {
      type, id, name: nameOf(type, row), text: ['message', 'room_message', 'comment'].includes(type) ? row.body : '', status: row.status, at: row.created_at,
      canSpotlight: !!(editorial?.can_approve || editorial?.ends_at),
      own,
      spotlight: editorial?.ends_at ? { note: editorial.note, endsAt: editorial.ends_at } : null,
      radio: radio[0] ? { by: radio[0].display_name || radio[0].handle || '', note: radio[0].note } : null, featured: !!row.featured_at, shelves: shelves.map((s) => s.title),
    },
    reports: { open: open.length, reasons: [...new Set(open.map((r) => r.reason))], notes: open.map((r) => r.note).filter(Boolean).slice(0, 5) },
    // A judge stays a judge, for the team as well.
    person: {
      id: judge ? null : who.id, handle: judge ? null : who.handle, name: judge ? 'A judge' : who.display_name || who.handle, role: judge ? 'user' : who.owner ? 'owner' : who.role, helps: !judge && role,
      verified: !judge && !!who.verified, memberUntil: !judge && who.premium_until > at ? who.premium_until : null, mutedUntil: who.muted_until > at ? who.muted_until : null, banned: !!who.banned,
      since: judge ? null : who.created_at, warned: warned[0].warned ?? 0, taken: warned[0].taken ?? 0, credits: rank(user) > 2 && !judge ? who.credits : null,
    },
    log: log.map(line),
  });
}

/** GET /v1/team/:type/:id/picture/:which: what stands there, or stood there last, also when nobody else can see it. */
export async function pictureOf(request, env, type, id, which) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const { row } = await find(env, type, id);
  if (!PICTURES[type]?.includes(which)) fail(400, 'bad_picture');
  const pic = row[which] ?? (await takenOff(env, type, id, which))?.id;
  if (!pic) fail(404, 'no_picture');
  return serve(env, pic, 'private, no-store');
}

// What waits, and what was done -----------------------------------------------

/** GET /v1/admin/reports: open reports grouped by what they point at. */
export async function queue(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const rows = (await env.DB.prepare(
    `SELECT target_type, target_id, COUNT(*) reports, GROUP_CONCAT(DISTINCT reason) reasons, MIN(created_at) first_at, MAX(note) note
       FROM reports WHERE status = 'open' GROUP BY target_type, target_id ORDER BY reports DESC, first_at LIMIT 100`,
  ).all()).results;
  const items = [];
  for (const r of rows) {
    if (await held(env, r.target_type, r.target_id)) {
      items.unshift({ targetType: r.target_type, targetId: r.target_id, safety: true, reports: r.reports, reasons: [], note: '', firstAt: r.first_at, status: 'hidden', ownerId: null, ownerHandle: null, judge: false, why: 'The owner is looking after this', preview: '' });
      continue;
    }
    const found = await find(env, r.target_type, r.target_id).catch(() => null);
    if (!found) continue;
    const { row, who, judge } = found;
    const no = await barred(env, user, found);
    items.push({
      targetType: r.target_type,
      targetId: r.target_id,
      reports: r.reports,
      reasons: r.reasons.split(','),
      note: r.note,
      firstAt: r.first_at,
      status: row.status ?? (row.banned ? 'banned' : 'live'),
      ownerId: judge ? null : who.id,
      ownerHandle: judge ? null : who.handle,
      judge,
      why: no?.[1] ?? null,
      preview: row.title || row.body || row.name || row.handle || row.description || '',
    });
  }
  return json({ items, rank: rank(user) });
}

const TABLES = { track: ['tracks', 'title'], beat: ['beats', 'title'], battle: ['battles', 'title'], playlist: ['playlists', 'title'], crew: ['crews', 'name'], room: ['rooms', 'name'], user: ['users', 'handle'], contest: ['contests', 'title'], news: ['news', 'title'] };

/** GET /v1/admin/log?before=ms: everything the team did, newest first. */
export async function log(request, env, url) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const before = Number(url.searchParams.get('before')) || Number.MAX_SAFE_INTEGER;
  const rows = (await env.DB.prepare(
    `SELECT ${LOG} WHERE m.created_at < ? ${readable(user)} ORDER BY m.created_at DESC, m.rowid DESC LIMIT 40`,
  ).bind(before).all()).results;
  const names = new Map();
  for (const [type, [table, col]] of Object.entries(TABLES)) {
    const ids = [...new Set(rows.filter((r) => r.target_type === type).map((r) => r.target_id))];
    if (ids.length) for (const x of (await env.DB.prepare(`SELECT id, ${col} name FROM ${table} WHERE id IN (${marks(ids)})`).bind(...ids).all()).results) names.set(`${type}:${x.id}`, x.name);
  }
  return json({
    items: rows.map((r) => ({ id: r.id, ...line(r), targetId: r.target_id, name: names.get(`${r.target_type}:${r.target_id}`) ?? '' })),
    next: rows.length === 40 ? rows[rows.length - 1].created_at : null,
  });
}

/** How many things wait for this member of the team. */
export async function waiting(env, user) {
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM (SELECT 1 FROM reports WHERE status = 'open' GROUP BY target_type, target_id)) reports, (SELECT COUNT(*) FROM problems WHERE done_at IS NULL) problems`,
  ).first();
  return r.reports + (rank(user) > 1 ? r.problems : 0) + (await waitingReviews(env, user));
}

/** Tells the team that something came in. One line in their activity, however much waits. */
export async function tellTeam(env, { not = [] } = {}) {
  const team = (await env.DB.prepare(`SELECT id FROM users u WHERE (owner = 1 OR (role IN ('mod', 'admin') AND ${eligible('u')})) AND banned = 0 AND deleted = 0 LIMIT 50`).all()).results.filter((u) => !not.includes(u.id));
  await runAll(env, team.map((u) => notice(env, { to: u.id, key: 'reports', kind: 'reports' })));
}

/** GET /v1/admin/stats: how the place is doing. Mods see what is theirs to do; how full it is and what is missing before it opens is for admins, money for the owner. */
export async function stats(request, env) {
  const user = await requireUser(request, env);
  requireTeam(user);
  const t = now(env);
  const mine = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM (SELECT 1 FROM reports WHERE status = 'open' GROUP BY target_type, target_id)) reports, (SELECT COUNT(*) FROM radio) picks,
            (SELECT COUNT(*) FROM playlists WHERE official = 1 AND status = 'live') shelves, (SELECT COUNT(*) FROM users WHERE last_active > ?1 AND deleted = 0) week`,
  ).bind(t - 7 * DAY).first();
  mine.reviews = await waitingReviews(env, user);
  if (rank(user) < 2) return json({ rank: rank(user), ...mine });
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM users WHERE deleted = 0) users,
            (SELECT COUNT(*) FROM tracks WHERE status = 'live') songs, (SELECT COUNT(*) FROM beats WHERE status = 'live') beats,
            (SELECT COUNT(*) FROM battles WHERE status IN ('open', 'voting', 'done')) battles, (SELECT COUNT(*) FROM crews WHERE status = 'live') crews,
            (SELECT COUNT(*) FROM files) files, (SELECT COUNT(*) FROM files WHERE kept = 0) uploading,
            (SELECT COUNT(*) FROM problems WHERE done_at IS NULL) problems, (SELECT COUNT(*) FROM users WHERE premium_until > ?1 AND deleted = 0) members`,
  ).bind(t).first();
  return json({
    rank: rank(user), ...mine, ...r,
    bytes: await siteBytes(env) + await webBytes(env),
    bytesMax: siteLimit(env),
    ready: await readiness(env),
    signups: await signupsOpen(env),
    payments: await shopOpen(env),
    ...(user.owner && { shop: await shopReady(env), takings: await takings(env) }),
    ...(user.owner && flag(env, 'BARVIS_LEADS') && { maps: await mapCounts(env) }),
  });
}

// Who helps -------------------------------------------------------------------

/**
 * GET /v1/admin/team: whoever has a place in the team. With ?roles=1 also
 * whoever has a role in the music or a title, and which: an app from before
 * there were any would call them all reviewers.
 */
export async function people(request, env, url) {
  const user = await requireUser(request, env);
  requireAdmin(user);
  if (url.searchParams.get('roles') === '1') return json({ people: await helpers(env, user) });
  const rows = (await env.DB.prepare(
    `SELECT ${personCols('u', 'u')}, u.role, u.owner, u.last_active, (SELECT COUNT(*) FROM mod_actions m WHERE m.admin_id = u.id AND m.created_at > ?) did FROM users u
      WHERE u.deleted = 0 AND (u.role IN ('reviewer', 'mod', 'admin') OR u.owner = 1) ORDER BY u.owner DESC, u.role = 'admin' DESC, u.role = 'mod' DESC, u.last_active DESC LIMIT 100`,
  ).bind(now(env) - 30 * DAY).all()).results;
  return json({ people: rows.map((r) => ({ ...person(r, 'u'), role: r.owner ? 'owner' : r.role, did: r.did })) });
}

/** What someone's lines in editorial_assignments come to, beside their place in the team. */
export function rolesOf(role, lines) {
  const said = (kind, on) => KEYS[kind].filter((key) => lines.some((l) => l.kind === kind && l.key === key && !!l.enabled === on));
  const given = said('permission', true), refused = said('permission', false);
  return {
    role, given, refused,
    // Reviewing comes with a place in the team, unless the owner took it away.
    can: KEYS.permission.filter((key) => given.includes(key) || (key === 'reviewer' && !refused.includes(key) && role !== 'user')),
    titles: said('title', true),
  };
}

async function helpers(env, user) {
  const [people, lines] = (await env.DB.batch([
    env.DB.prepare(
      `SELECT ${personCols('u', 'u')}, u.id uid, u.role, u.owner, (${eligible('u')}) fit, (SELECT COUNT(*) FROM mod_actions m WHERE m.admin_id = u.id AND m.created_at > ?) did FROM users u
        WHERE u.deleted = 0 AND (u.role IN ('reviewer', 'mod', 'admin') OR u.owner = 1 OR EXISTS (SELECT 1 FROM editorial_assignments a WHERE a.user_id = u.id AND a.enabled = 1))
        ORDER BY u.owner DESC, u.role = 'admin' DESC, u.role = 'mod' DESC, u.last_active DESC LIMIT 200`,
    ).bind(now(env) - 30 * DAY),
    env.DB.prepare('SELECT user_id, kind, key, enabled FROM editorial_assignments'),
  ])).map((r) => r.results);
  return people.map((r) => ({
    ...person(r, 'u'), did: r.did, ...rolesOf(r.owner ? 'owner' : r.role, lines.filter((l) => l.user_id === r.uid)),
    // Why someone's role does nothing for now is between them and the owner.
    ...(user.owner && !r.owner && { held: !r.fit }),
  }));
}

/** POST /v1/admin/roles {handle, role: user|reviewer|mod|admin}. Only the owner changes admin or legacy reviewer roles. */
export async function setRole(request, env) {
  const admin = await requireUser(request, env);
  requireAdmin(admin);
  requireFresh(env, admin);
  const b = await body(request);
  if (!['user', 'reviewer', 'mod', 'admin'].includes(b.role)) fail(400, 'bad_role');
  const u = await userByHandle(env, b.handle || '', { young: b.role === 'user' });
  if (u.play_reviewer && b.role !== 'user') fail(403, 'play_reviewer_role', 'Play reviewer accounts have ordinary user access');
  if (u.owner || (!admin.owner && [u.role, b.role].some((role) => role === 'admin' || role === 'reviewer'))) {
    fail(403, 'owner_only', 'Only the owner changes admin or legacy reviewer roles');
  }
  if (b.role !== 'user' && !(await env.DB.prepare(`SELECT 1 FROM users u WHERE u.id = ? AND ${eligible('u')}`).bind(u.id).first())) {
    fail(409, 'not_now', 'This account can’t take a role right now');
  }
  const changesModerator = (u.role === 'mod') !== (b.role === 'mod');
  const auditId = newId('m_');
  const [changed] = await runAll(env, [
    env.DB.prepare(`UPDATE users SET role = ? WHERE id = ? AND role = ? AND owner = 0 AND deleted = 0 AND banned = 0`)
      .bind(b.role, u.id, u.role),
    logged(env, admin, 'role', 'user', u.id, { about: u.id, note: b.role, was: u.role, auditId, onlyChanged: true }),
    // Delegated admins can still manage moderators. Preserve the target's prior
    // inherited review access so that a moderation change cannot grant or revoke it.
    !admin.owner && changesModerator && env.DB.prepare(`INSERT INTO editorial_assignments (user_id, kind, key, enabled)
      SELECT ?, 'permission', 'reviewer', ? WHERE changes() > 0
      ON CONFLICT (user_id, kind, key) DO NOTHING`).bind(u.id, u.role === 'mod' ? 1 : 0),
    // A reset code from before would let its maker into an account that can now do more.
    ['reviewer', 'admin'].includes(b.role) && env.DB.prepare(`DELETE FROM password_claims WHERE user_id = ?`).bind(u.id),
    b.role !== 'user' && b.role !== u.role && notice(env, {
      to: u.id, key: 'role', kind: 'role', actor: admin.id, body: b.role,
      only: { sql: 'SELECT 1 FROM mod_actions WHERE id = ?', args: [auditId] },
    }),
  ]);
  if (!changed.meta.changes) fail(409, 'role_changed', 'Retry with the current account role');
  return json({ ok: true });
}

/** POST /v1/admin/credits {handle, credits, note?}: a gift, or making good on something. The owner's alone, since credits can be bought. */
export async function giveCredits(request, env) {
  const user = await requireUser(request, env);
  if (!user.owner) fail(403, 'owner_only', 'Only the owner gives credits');
  requireFresh(env, user);
  const b = await body(request);
  const n = int(b.credits, { min: 1, max: RULES.giftMax, name: 'credits' });
  const note = b.note ? str(b.note, { max: 140, name: 'note' }) : '';
  const u = await userByHandle(env, b.handle || '');
  const id = newId('l_');
  const t = now(env);
  await runAll(env, [
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref) VALUES (?, ?, ?, 'gift', ?, ?, ?)`).bind(id, u.id, n, new Date(t).toISOString().slice(0, 10), t, id),
    logged(env, user, 'credits', 'user', u.id, { about: u.id, note: `${n}${note ? `: ${note}` : ''}` }),
    notice(env, { to: u.id, key: `gift:${id}`, kind: 'gift', actor: user.id, body: `${n}|${clean(note, 140)}` }),
  ]);
  return json({ ok: true });
}

// Picking ---------------------------------------------------------------------

/** POST /v1/admin/verify {handle, on} */
export async function verify(request, env) {
  const user = await requireUser(request, env);
  requireAdmin(user);
  const b = await body(request);
  const on = b.on !== false;
  const u = await userByHandle(env, b.handle || '');
  requireAbove(user, u);
  await runAll(env, [
    env.DB.prepare(`UPDATE users SET verified = ? WHERE id = ?`).bind(on ? 1 : 0, u.id),
    on && notice(env, { to: u.id, key: 'verified', kind: 'verified' }),
    logged(env, user, on ? 'verify' : 'unverify', 'user', u.id, { about: u.id }),
    forget(env, 'discover'),
  ]);
  return json({ ok: true });
}
