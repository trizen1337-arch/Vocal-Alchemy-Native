// Ages: what the phone's store says, which group somebody is in, and what that
// group may do. docs/age-access/HANDOFF.md has the reasons.
//
// Somebody under 18 never gets the grown-ups' Deivox with parts hidden. Their
// account reaches only the few routes listed here, and those answer with songs
// and nothing else, so a new route is closed to them until it is let in below.
//
// All of it is off until its setting is on: AGE_SIGNAL takes what the store
// says, YOUNG_ACCOUNTS ("16_17" or "13_15,16_17") lets a group have accounts,
// FEED_NEEDS_AGE keeps feeds plain until the store or the owner says 18 or over.

import { bandOfRange, isMinor, younger } from './age.js';
import { requireUser, requireFresh, peekUser } from './auth.js';
import { reserveVerified, releaseAttempt } from './authLimits.js';
import { runAll } from './notices.js';
import { privateJson, body, fail, flag, now, newId, sha256, HOUR } from './util.js';

export const WORDS = '1'; // what a parent agrees to, in web/public/js/young.js
const CODE_FOR = HOUR;
const DIGITS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

/** The groups that may have accounts. Never under 13: for them there is the shelf, the studio, and a page their parent runs. */
export const groupsOpen = (env) => String(env.YOUNG_ACCOUNTS || '').split(',').map((s) => s.trim()).filter((s) => s === '13_15' || s === '16_17');
/**
 * Where somebody under 18 may join, by where Cloudflare sees them: 'US' is all of it, '-US-CA' all but California, 'any' everywhere.
 * Left out are the states whose laws ask for more than is built: an age that's checked and not typed, tools for parents, or the
 * store's own answer. Which law it is stands in docs/age-access/TURN-ON.md. YOUNG_PLACES replaces this list.
 */
const PLACES = 'US,-US-AL,-US-AR,-US-CA,-US-CO,-US-CT,-US-LA,-US-MS,-US-MT,-US-NE,-US-NY,-US-TN,-US-TX,-US-UT,-US-VT';
/** A place nobody can tell counts as closed. It only ever decides for people under 18. */
export function placeOpen(request, env) {
  const places = String(env.YOUNG_PLACES || PLACES).split(',').map((s) => s.trim());
  if (places.includes('any')) return true;
  const { country, regionCode } = request.cf || {};
  // In a country with places left out, one that can't be told might be one of them.
  if (!country || (!regionCode && places.some((p) => p.startsWith(`-${country}-`)))) return false;
  const here = [country, `${country}-${regionCode}`];
  return here.some((p) => places.includes(p)) && !here.some((p) => places.includes(`-${p}`));
}
export const requireOpenPlace = (request, env) => { if (!placeOpen(request, env)) fail(403, 'place_closed', "Accounts for people under 18 aren't open where you are yet. The studio works without one"); };
export const signalOn = (env) => flag(env, 'AGE_SIGNAL');
export const shelfOn = (env) => flag(env, 'KIDS_SHELF');
const strict = (env) => signalOn(env) || groupsOpen(env).length > 0;
export const agesFeature = (env, request) => ({ ask: signalOn(env), groups: placeOpen(request, env) ? groupsOpen(env) : [], shelf: shelfOn(env) });

/** Beyond doubt: the owner, Google's own reviewer, and whoever the owner looked into. What a store says doesn't change it. */
const settled = (user) => !!(user.owner || user.play_reviewer || (user.age_source === 'reviewed' && user.age_band === 'adult'));

/** The group [user] is in. The youngest of what they said and what a store said counts. */
export async function groupOf(env, user) {
  if (settled(user)) return 'adult';
  let group = user.age_band;
  if (user.age_signal !== 0) {
    for (const r of (await env.DB.prepare('SELECT band FROM account_age_signals WHERE user_id = ?').bind(user.id).all()).results) group = younger(group, r.band);
  }
  return group;
}

/** Null for a grown-up, or {group, state: closed | parent | check | open, mayPost}. */
export async function youngOf(env, user) {
  // Previously enrolled minors stay restricted after enrolment is disabled.
  // Preserve the legacy off-switch for un-enrolled, signal-only adult accounts.
  if (!strict(env) && !isMinor(user.age_band) && (!user.age_signal || !await env.DB.prepare('SELECT 1 FROM young_people WHERE user_id = ?').bind(user.id).first())) return null;
  const group = await groupOf(env, user);
  if (!isMinor(group)) return null;
  if (!groupsOpen(env).includes(group)) return { group, state: 'closed', mayPost: false };
  const r = await env.DB.prepare(`SELECT y.*, p.handle parent FROM young_people y LEFT JOIN users p ON p.id = y.parent_id AND p.banned = 0 AND p.deleted = 0 WHERE y.user_id = ?`).bind(user.id).first();
  const state = !r?.parent ? 'parent' : !r.checked_at ? 'check' : 'open';
  return { group, state, mayPost: state === 'open' && group === '16_17' && !!r.may_post, ...(r?.parent && { parent: r.parent }) };
}

/** Whether feeds stay the same for everyone and songs stop at their end: under 18, or until 18 is more than something they typed. */
export const plainFor = (env, user) => isMinor(user.age_band) || !!user.age_signal || (flag(env, 'FEED_NEEDS_AGE') && !settled(user) && !user.age_adult);

// What is open to whom --------------------------------------------------------

const list = (...rows) => rows.map((r) => { const [methods, path] = r.split(' '); return [methods.split(','), new RegExp(`^${path}$`)]; });
// Their account is theirs, whatever their age: to look after, to take their songs from, and to delete.
const ALWAYS = list(
  'GET,DELETE /v1/me', 'GET /v1/me/(identity|devices|age)', 'POST /v1/me/age-signal', 'POST /v1/(signout|login)', 'POST /v1/password/claim',
  'POST /v1/me/(confirm|password|recovery-code)', 'POST,PUT,DELETE /v1/me/two-step', 'DELETE /v1/me/devices(/[^/]+)?', 'DELETE /v1/me/(rules|google|email|public-profile)',
  'GET /v1/(health|legal|app|features|community-rules|emoji)', 'GET /(rules|privacy|terms|takedown|delete-account|child-safety)', 'POST /v1/problems',
  'GET /v1/shelf', 'GET /v1/shelf/[^/]+/audio', 'POST /v1/shelf/[^/]+/report', 'GET /v1/young/mine', 'GET /v1/young/songs/[^/]+/audio', 'DELETE /v1/young/songs/[^/]+', 'GET /v1/looks/[^/]+',
);
const WAITING = list('POST /v1/me/young/code');
const OPEN = list('GET /v1/young/songs', 'PUT,DELETE /v1/young/songs/[^/]+/save', 'POST /v1/me/rules', 'POST /v1/reports');
const POSTING = list('POST /v1/young/songs', 'PUT /v1/young/songs/[^/]+/audio');
const inside = (rules, method, path) => rules.some(([m, re]) => m.includes(method) && re.test(path));

/** Called before every route. Whoever is known to be under 18 gets no further than their group's list. */
export async function gate(request, env, method, path) {
  if (!request.headers.get('authorization')) return;
  const user = await peekUser(request, env);
  // Everybody else pays nothing for this: it's all in the row that was read anyway.
  if (!user || (!isMinor(user.age_band) && !user.age_signal)) return;
  const y = await youngOf(env, user);
  if (!y || inside(ALWAYS, method, path)) return;
  if (y.state === 'open') {
    if (inside(OPEN, method, path)) return;
    if (inside(POSTING, method, path)) { if (y.mayPost) return; fail(403, 'ask_parent', 'Your parent or guardian can switch on posting songs'); }
    fail(403, 'not_for_you', "This part of Deivox isn't open to your age group");
  }
  if (y.state === 'closed') fail(403, 'age_closed', "Deivox accounts aren't open to your age group. You can still use the studio, take your songs with you and delete your account");
  if (inside(WAITING, method, path)) return;
  fail(403, 'parent_first', 'A parent or guardian has to say yes first');
}

// What the store says ----------------------------------------------------------

/**
 * Keeps what a store said about whoever uses this phone. It comes by way of the app, so it isn't proof: saying somebody
 * is younger always counts, and only the sign-in that said so can say otherwise later. It never makes anybody a checked grown-up
 * for the team's sake; for that there is the owner's review.
 */
export async function keepSignal(env, user, source, band, at = now(env), sessionId = user.session_id) {
  if (!['google_play', 'os'].includes(source) || band === 'unknown') return;
  if (settled(user)) return; // looked into by the owner: clear and convincing, and it stays
  await env.DB.prepare(
    `INSERT INTO account_age_signals (user_id, provider, band, observed_at, session_id) SELECT id, ?1, ?2, ?3, ?4 FROM users WHERE id = ?5 AND deleted = 0
     ON CONFLICT(user_id, provider) DO UPDATE SET band = excluded.band, observed_at = excluded.observed_at, session_id = excluded.session_id
     WHERE excluded.observed_at >= account_age_signals.observed_at
       AND (excluded.session_id = account_age_signals.session_id OR instr('under_13 13_15 16_17 adult', excluded.band) <= instr('under_13 13_15 16_17 adult', account_age_signals.band))`,
  ).bind(source, band, at, sessionId ?? null, user.id).run();
}
export const signalFrom = (s) => (s && ['google_play', 'os'].includes(s.source) ? { source: s.source, band: bandOfRange(s.lower) } : null);

/** POST /v1/me/age-signal {source: google_play | os, lower}: the lower end of the store's range, and nothing else of it. */
export async function takeSignal(request, env) {
  if (!signalOn(env)) fail(404, 'not_found');
  const user = await requireUser(request, env), s = signalFrom(await body(request));
  if (!s || s.band === 'unknown') fail(400, 'bad_field');
  await keepSignal(env, user, s.source, s.band);
  return myAge(request, env);
}

/** GET /v1/me/age, for the apps to know which Deivox to show. */
export async function myAge(request, env) {
  const id = (await requireUser(request, env)).id;
  const user = await env.DB.prepare(`SELECT u.*, EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = u.id AND band != 'adult') age_signal,
      EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = u.id AND band = 'adult') age_adult FROM users u WHERE id = ?`).bind(id).first();
  return privateJson(await ageView(env, user));
}
export const ageView = async (env, user) => ({
  young: await youngOf(env, user), plain: plainFor(env, user),
  // From before birthdays were asked. The Google Play copy no longer asks everybody at its door then, so it asks these.
  ...(groupsOpen(env).length && user.age_band === 'unknown' && !user.owner && !user.play_reviewer && { askAdult: true }),
});

// A parent's yes ---------------------------------------------------------------

/** POST /v1/me/young/code: eight letters for the grown-up, good for an hour and once. */
export async function makeCode(request, env) {
  requireOpenPlace(request, env);
  const user = await requireUser(request, env), t = now(env);
  const code = [...crypto.getRandomValues(new Uint8Array(8))].map((b) => DIGITS[b & 31]).join('');
  await env.DB.prepare(`INSERT INTO young_people (user_id, code_hash, code_until) VALUES (?1, ?2, ?3)
    ON CONFLICT(user_id) DO UPDATE SET code_hash = ?2, code_until = ?3 WHERE parent_id IS NULL`).bind(user.id, await sha256(`young:${code}`), t + CODE_FOR).run();
  return privateJson({ code: `${code.slice(0, 4)}-${code.slice(4)}`, until: t + CODE_FOR });
}

/** A grown-up who may look after somebody: they gave a birthday and it said 18 or over, and nothing says otherwise. */
async function grownUp(request, env) {
  const user = await requireUser(request, env);
  if ((!user.owner && user.age_band !== 'adult') || user.age_hold || user.play_reviewer || isMinor(await groupOf(env, user))) fail(403, 'grown_ups_only', 'This needs an account whose date of birth says 18 or over');
  return user;
}
const SAID = `(SELECT band FROM account_age_signals WHERE user_id = u.id AND band != 'adult' ORDER BY instr('under_13 13_15 16_17', band) LIMIT 1)`;
const theirs = async (env, parent, handle) => (await env.DB.prepare(`SELECT y.*, u.handle, u.display_name name FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE y.parent_id = ? AND u.handle = ?`)
  .bind(parent.id, String(handle).replace(/^@/, '')).first()) || fail(404, 'no_user');

const noted = (env, by, did, about) => env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at, person_id) VALUES (?, ?, ?, 'user', ?, ?, ?)`).bind(newId('m_'), by, did, about, now(env), about);

/** POST /v1/parent {code, agreed: true, words}. The password was typed a moment ago. */
export async function claimYoung(request, env) {
  if (!groupsOpen(env).length) fail(404, 'not_found');
  const user = await grownUp(request, env), b = await body(request);
  requireFresh(env, user);
  if (b.agreed !== true || b.words !== WORDS) fail(400, 'agree_first', 'Read what your yes covers and say that you are their parent or guardian');
  const attempt = await reserveVerified(env, 'young-code', user.id);
  const hash = await sha256(`young:${String(b.code ?? '').toUpperCase().replace(/[^A-Z0-9]/g, '')}`), t = now(env);
  const child = await env.DB.prepare('SELECT u.* FROM young_people y JOIN users u ON u.id = y.user_id WHERE y.code_hash = ? AND y.code_until > ? AND y.parent_id IS NULL').bind(hash, t).first();
  if (!child || !groupsOpen(env).includes(await groupOf(env, child))) fail(404, 'bad_code', "That code isn't right, or its hour is over. Ask for a new one");
  const r = await env.DB.prepare(`UPDATE young_people SET parent_id = ?1, agreed_at = ?2, words = ?3, code_hash = NULL, code_until = 0, checked_by = NULL, checked_at = NULL, may_post = 0
    WHERE code_hash = ?4 AND code_until > ?2 AND parent_id IS NULL AND user_id != ?1`).bind(user.id, t, WORDS, hash).run();
  if (!r.meta.changes) fail(404, 'bad_code', "That code isn't right, or its hour is over. Ask for a new one");
  await releaseAttempt(env, attempt).run();
  return mineAsParent(request, env);
}
/** GET /v1/parent */
export async function mineAsParent(request, env) {
  const user = await requireUser(request, env);
  const groups = groupsOpen(env);
  const { results } = await env.DB.prepare(`SELECT u.handle, u.display_name name, u.age_band, ${SAID} said, y.agreed_at, y.checked_at, y.may_post, (SELECT COUNT(*) FROM tracks WHERE user_id = u.id AND status = 'live') songs
    FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE y.parent_id = ? ORDER BY y.agreed_at`).bind(user.id).all();
  return privateJson({ on: groups.length > 0, people: results.map((r) => { const group = younger(r.age_band, r.said ?? 'unknown'), enabled = groups.includes(group); return { handle: r.handle, name: r.name, group, agreedAt: r.agreed_at, open: enabled && !!r.checked_at, mayPost: enabled && group === '16_17' && !!r.checked_at && !!r.may_post, songs: r.songs }; }) });
}
/** PATCH /v1/parent/:handle {mayPost} */
export async function setYoung(request, env, handle) {
  const b = await body(request);
  // A no needs nothing but being their parent here, as taking the whole yes back does: whatever is on hold or switched off.
  const user = b.mayPost === false ? await requireUser(request, env) : await grownUp(request, env);
  requireFresh(env, user);
  const y = await theirs(env, user, handle);
  if (typeof b.mayPost !== 'boolean') fail(400, 'bad_field');
  if (b.mayPost) {
    const child = await env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(y.user_id).first();
    if (!child || !groupsOpen(env).includes('16_17') || await groupOf(env, child) !== '16_17' || !y.checked_at) fail(403, 'not_for_you');
  }
  await env.DB.prepare(`UPDATE young_people SET may_post = ? WHERE user_id = ? AND parent_id = ?`).bind(b.mayPost ? 1 : 0, y.user_id, user.id).run();
  return mineAsParent(request, env);
}
/**
 * DELETE /v1/parent/:handle takes the yes back: the account waits again and its songs come down. POST /v1/parent/:handle/delete
 * takes the account away with everything in it. Both work whatever is switched on.
 */
export async function dropYoung(request, env, handle, erase = null) {
  const user = await requireUser(request, env);
  requireFresh(env, user);
  const y = await theirs(env, user, handle);
  if (erase) {
    await erase(env, await env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(y.user_id).first());
  } else {
    await runAll(env, [
      env.DB.prepare(`UPDATE young_people SET parent_id = NULL, agreed_at = NULL, checked_by = NULL, checked_at = NULL, may_post = 0 WHERE user_id = ? AND parent_id = ?`).bind(y.user_id, user.id),
      env.DB.prepare(`UPDATE tracks SET status = 'removed', removed_at = ? WHERE user_id = ? AND status IN ('live', 'uploading')`).bind(now(env), y.user_id),
    ]);
  }
  return privateJson({ ok: true });
}

// The owner's look at it -------------------------------------------------------

const ownerOnly = async (request, env) => { const u = await requireUser(request, env); if (!u.owner) fail(403, 'owner_only'); return u; };
/** GET /v1/admin/young: who waits for the owner, and who is in. */
export async function youngQueue(request, env) {
  await ownerOnly(request, env);
  const { results } = await env.DB.prepare(`SELECT u.handle, u.display_name name, u.age_band, ${SAID} said, p.handle parent, p.created_at parent_since, y.agreed_at, y.checked_at, y.may_post
    FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 JOIN users p ON p.id = y.parent_id AND p.deleted = 0 ORDER BY y.checked_at IS NOT NULL, y.agreed_at LIMIT 200`).all();
  return privateJson({ on: groupsOpen(env).length > 0, people: results.map((r) => ({ handle: r.handle, name: r.name, group: younger(r.age_band, r.said ?? 'unknown'), parent: r.parent, parentSince: r.parent_since, agreedAt: r.agreed_at, open: !!r.checked_at, mayPost: !!r.may_post })) });
}
/** POST /v1/admin/young {handle, ok}: the owner is sure that this is the parent, or isn't any more. */
export async function checkYoung(request, env) {
  const owner = await ownerOnly(request, env), b = await body(request);
  requireFresh(env, owner);
  if (typeof b.handle !== 'string' || typeof b.ok !== 'boolean') fail(400, 'bad_field');
  const y = await env.DB.prepare(`SELECT u.*, y.user_id FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE u.handle = ? AND y.parent_id IS NOT NULL`).bind(b.handle).first() || fail(404, 'no_user');
  if (b.ok && !groupsOpen(env).includes(await groupOf(env, y))) fail(403, 'not_for_you');
  await env.DB.batch([
    b.ok ? env.DB.prepare(`UPDATE young_people SET checked_by = ?, checked_at = ? WHERE user_id = ?`).bind(owner.id, now(env), y.user_id)
      : env.DB.prepare(`UPDATE young_people SET checked_by = NULL, checked_at = NULL, parent_id = NULL, agreed_at = NULL, may_post = 0 WHERE user_id = ?`).bind(y.user_id),
    noted(env, owner.id, b.ok ? 'young_ok' : 'young_no', y.user_id),
  ]);
  return youngQueue(request, env);
}

/** For when an account goes: theirs, or the one of whoever looked after somebody. */
export const leavingYoung = (env, id) => [
  env.DB.prepare('DELETE FROM young_people WHERE user_id = ?').bind(id),
  env.DB.prepare('DELETE FROM young_saves WHERE user_id = ?1 OR track_id IN (SELECT id FROM tracks WHERE user_id = ?1)').bind(id),
  env.DB.prepare('UPDATE young_people SET parent_id = NULL, agreed_at = NULL, checked_by = NULL, checked_at = NULL, may_post = 0 WHERE parent_id = ?').bind(id),
  env.DB.prepare('DELETE FROM shelf WHERE track_id IN (SELECT id FROM tracks WHERE user_id = ?)').bind(id),
];
