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
import { reserveMail, parentHash } from './authLimits.js';
import { normalizeEmail } from './identityEmail.js';
import { mailOn, writeToParent } from './youngMail.js';
import { runAll } from './notices.js';
import { privateJson, body, fail, flag, now, newId, randomToken, sha256, DAY } from './util.js';

export const WORDS = '2'; // what a parent agrees to, in web/public/js/young.js. A new number asks everyone again
const LINK_FOR = 7 * DAY;

/** The groups that may have accounts. Never under 13: for them there is the shelf and the studio. None while no mail can go to a parent. */
export const groupsOpen = (env) => !mailOn(env) ? [] : String(env.YOUNG_ACCOUNTS || '').split(',').map((s) => s.trim()).filter((s) => s === '13_15' || s === '16_17');
/**
 * Where somebody under 18 may join, by where Cloudflare sees them: 'US' is all of it, '-US-CA' all but California, 'any' everywhere.
 * With '13_15:' in front it counts for that group alone. Left out are the states whose laws ask for more than is built: an age that's
 * checked and not typed, a parent who is proven to be one, tools for parents, or the store's own answer. Which law it is stands in
 * docs/age-access/TURN-ON.md. YOUNG_PLACES replaces this list.
 */
const PLACES = 'US,-US-AL,-US-AR,-US-CA,-US-CO,-US-CT,-US-LA,-US-MS,-US-MT,-US-NE,-US-NY,-US-TN,-US-TX,-US-UT,-US-VT,13_15:-US-FL,13_15:-US-GA,13_15:-US-OH,13_15:-US-VA';
/** A place nobody can tell counts as closed. It only ever decides for people under 18. */
export function placeOpen(request, env, group) {
  const places = String(env.YOUNG_PLACES || PLACES).split(',').map((s) => s.trim()).flatMap((s) => { const [who, p] = s.includes(':') ? s.split(':') : [group, s]; return who === group ? [p] : []; });
  if (places.includes('any')) return true;
  const { country, regionCode } = request.cf || {};
  // In a country with places left out, one that can't be told might be one of them.
  if (!country || (!regionCode && places.some((p) => p.startsWith(`-${country}-`)))) return false;
  const here = [country, `${country}-${regionCode}`];
  return here.some((p) => places.includes(p)) && !here.some((p) => places.includes(`-${p}`));
}
export const requireOpenPlace = (request, env, group) => { if (!placeOpen(request, env, group)) fail(403, 'place_closed', "Accounts for your age group aren't open where you are yet. The studio works without one"); };
export const signalOn = (env) => flag(env, 'AGE_SIGNAL');
export const shelfOn = (env) => flag(env, 'KIDS_SHELF');
const strict = (env) => signalOn(env) || groupsOpen(env).length > 0;
export const agesFeature = (env, request) => ({ ask: signalOn(env), groups: groupsOpen(env).filter((g) => placeOpen(request, env, g)), shelf: shelfOn(env) });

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

/** Null for a grown-up, or {group, state: closed | parent | asked | open, mayPost, mayChat}. */
export async function youngOf(env, user) {
  // Previously enrolled minors stay restricted after enrolment is disabled.
  // Preserve the legacy off-switch for un-enrolled, signal-only adult accounts.
  if (!strict(env) && !isMinor(user.age_band) && (!user.age_signal || !await env.DB.prepare('SELECT 1 FROM young_people WHERE user_id = ?').bind(user.id).first())) return null;
  const group = await groupOf(env, user);
  if (!isMinor(group)) return null;
  if (!groupsOpen(env).includes(group)) return { group, state: 'closed', mayPost: false, mayChat: false };
  const r = await env.DB.prepare('SELECT * FROM young_people WHERE user_id = ?').bind(user.id).first();
  const state = saidYes(r) ? 'open' : r?.parent_hash && r.code_until > now(env) ? 'asked' : 'parent';
  return { group, state, mayPost: state === 'open' && !!r.may_post, mayChat: state === 'open' && !!r.may_chat };
}
const saidYes = (r) => !!(r?.parent_hash && r.agreed_at && r.words === WORDS);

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
  'POST /v1/parent/(look|say|back|delete|link|no)', // a parent on the same phone; the link decides, not who is signed in
);
const WAITING = list('POST /v1/me/young/(parent|code)');
const OPEN = list('GET /v1/young/songs', 'PUT,DELETE /v1/young/songs/[^/]+/save', 'POST /v1/me/rules', 'POST /v1/reports');
const POSTING = list('POST /v1/young/songs', 'PUT /v1/young/songs/[^/]+/audio');
const CHAT = list('GET /v1/young/rooms', 'GET,POST /v1/young/rooms/[^/]+/messages', 'DELETE /v1/young/rooms/[^/]+/messages/[^/]+', 'PUT /v1/young/rooms/[^/]+/messages/[^/]+/hide', 'DELETE /v1/young/hidden');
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
    if (inside(CHAT, method, path)) { if (y.mayChat) return; fail(403, 'ask_parent', 'Your parent or guardian can switch on the chat'); }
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
//
// Whoever is under 18 gives a parent's address. A link goes there, and with it that parent says yes, decides and changes
// their mind, without an account. Whether it really is the parent nobody here can tell, and nothing says that it was proven.

const oddAddress = () => fail(400, 'bad_email', "That doesn't look like an email address");
const rowOf = (env, id) => env.DB.prepare('SELECT * FROM young_people WHERE user_id = ?').bind(id).first();

/** POST /v1/me/young/parent {email}: writes to them. A new one takes the place of the one before. */
export async function askParent(request, env) {
  const user = await requireUser(request, env), group = await groupOf(env, user), t = now(env);
  requireOpenPlace(request, env, group);
  const email = normalizeEmail((await body(request)).email) ?? oddAddress(), hash = await parentHash(env, email);
  if (await env.DB.prepare('SELECT 1 FROM young_mail_no WHERE hash = ?').bind(hash).first()) fail(403, 'not_there', "We can't write to that address. Ask your parent or guardian for another one");
  await reserveMail(env, user.id, hash);
  const key = randomToken();
  const r = await env.DB.prepare(`INSERT INTO young_people (user_id, code_hash, code_until, parent_hash) VALUES (?1, ?2, ?3, ?4)
    ON CONFLICT(user_id) DO UPDATE SET code_hash = ?2, code_until = ?3, parent_hash = ?4, agreed_at = NULL, may_post = 0, may_chat = 0 WHERE agreed_at IS NULL OR words != ?5`)
    .bind(user.id, await sha256(`young:${key}`), t + LINK_FOR, hash, WORDS).run();
  if (!r.meta.changes) fail(409, 'already_open');
  await send(env, email, user, key, false);
  return myAge(request, env);
}
async function send(env, email, child, key, again) {
  // What went wrong with a mail is never logged with the address in it.
  try { await writeToParent(env, email, child.handle, key, again); } catch (e) { console.error(JSON.stringify({ at: 'parent mail', error: String(e?.code || e?.name || 'failed') })); fail(502, 'mail_failed', "The mail didn't go out. Try again in a while"); }
}
/** Apps from before the mail still ask for a code. */
export const noCode = () => fail(410, 'update_first', 'Update Deivox, or ask your parent or guardian from the website');
/** And look for the people somebody looks after. There are none that hang on an account. */
export const noAccounts = async (request, env) => { await requireUser(request, env); return privateJson({ on: false, people: [] }); };

/** Whoever has the link. */
async function byLink(env, b) {
  const y = typeof b.key === 'string' && b.key.length < 100 && await env.DB.prepare(`SELECT y.*, u.handle FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE y.code_hash = ? AND y.code_until > ? AND y.parent_hash IS NOT NULL`)
    .bind(await sha256(`young:${b.key}`), now(env)).first();
  return y || fail(404, 'bad_link', 'This link is over, or a newer one took its place');
}
async function parentView(env, id) {
  const child = await env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(id).first(), y = await rowOf(env, id), group = await groupOf(env, child), on = groupsOpen(env).includes(group);
  const { results } = await env.DB.prepare(`SELECT title FROM tracks WHERE user_id = ? AND kind = 'young' AND status IN ('young', 'hidden') ORDER BY created_at DESC LIMIT 200`).bind(id).all();
  return privateJson({ handle: child.handle, group, on, yes: saidYes(y), agreedAt: saidYes(y) ? y.agreed_at : null, mayPost: !!y.may_post, mayChat: !!y.may_chat, until: y.code_until, songs: results.map((r) => r.title) });
}
/** POST /v1/parent/look {key} */
export const lookAsParent = async (request, env) => parentView(env, (await byLink(env, await body(request))).user_id);
/** POST /v1/parent/say {key, agreed: true, words, mayPost, mayChat}: the yes, and every change to it. A no to one of the two works whatever is switched off. */
export async function sayAsParent(request, env) {
  const b = await body(request), y = await byLink(env, b);
  if (typeof b.mayPost !== 'boolean' || typeof b.mayChat !== 'boolean') fail(400, 'bad_field');
  const child = await env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(y.user_id).first(), group = await groupOf(env, child);
  const more = !saidYes(y) || (b.mayPost && !y.may_post) || (b.mayChat && !y.may_chat);
  if (more && !groupsOpen(env).includes(group)) fail(403, 'not_open', "Accounts for this age group aren't open right now");
  if (!saidYes(y) && (b.agreed !== true || b.words !== WORDS)) fail(400, 'agree_first', 'Read what your yes covers and say that you are their parent or guardian');
  await env.DB.prepare('UPDATE young_people SET agreed_at = COALESCE(CASE WHEN words = ?1 THEN agreed_at END, ?2), words = ?1, may_post = ?3, may_chat = ?4 WHERE user_id = ?5 AND code_hash = ?6')
    .bind(saidYes(y) ? y.words : WORDS, now(env), b.mayPost ? 1 : 0, b.mayChat ? 1 : 0, y.user_id, y.code_hash).run();
  return parentView(env, y.user_id);
}
/** Statements for when a yes is gone: the account waits again, and what it put up comes down. */
const sentBack = (env, id) => [
  env.DB.prepare(`UPDATE young_people SET code_hash = NULL, code_until = 0, parent_hash = NULL, agreed_at = NULL, may_post = 0, may_chat = 0 WHERE user_id = ?`).bind(id),
  env.DB.prepare(`UPDATE tracks SET status = 'removed', removed_at = ? WHERE user_id = ? AND (kind = 'young' OR status = 'uploading') AND status != 'removed'`).bind(now(env), id),
  env.DB.prepare(`UPDATE room_messages SET status = 'removed', body = '', touched_at = ? WHERE user_id = ? AND status != 'removed'`).bind(now(env), id),
  env.DB.prepare(`UPDATE rooms SET last_body = '', last_by = NULL WHERE last_by = ?`).bind(id),
];
/** POST /v1/parent/back {key} takes the yes back. /delete takes the account away with everything in it. /no is for somebody who isn't the parent. */
export async function leaveAsParent(request, env, how, erase) {
  const y = await byLink(env, await body(request));
  if (how === 'delete') await erase(env, await env.DB.prepare('SELECT * FROM users WHERE id = ?').bind(y.user_id).first());
  else await runAll(env, [how === 'no' && env.DB.prepare('INSERT OR IGNORE INTO young_mail_no (hash, at) VALUES (?, ?)').bind(y.parent_hash, now(env)), ...sentBack(env, y.user_id)]);
  return privateJson({ ok: true });
}
/** POST /v1/parent/link {handle, email}: a new link, to the address that said yes. The answer is the same whether it fits or not. */
export async function newLink(request, env) {
  const b = await body(request), email = normalizeEmail(b.email) ?? oddAddress(), hash = await parentHash(env, email), t = now(env);
  if (!mailOn(env)) fail(503, 'not_open', "Deivox can't send mail right now. Write to us instead");
  const child = await env.DB.prepare('SELECT u.id, u.handle FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE u.handle = ? AND y.parent_hash = ?').bind(String(b.handle ?? '').trim().replace(/^@/, ''), hash).first();
  if (child) {
    const key = randomToken();
    // Too many, or a mail that failed, is told to nobody: it would say that the two belong together.
    try {
      await reserveMail(env, `link:${child.id}`, hash);
      await env.DB.prepare('UPDATE young_people SET code_hash = ?, code_until = ? WHERE user_id = ? AND parent_hash = ?').bind(await sha256(`young:${key}`), t + LINK_FOR, child.id, hash).run();
      await send(env, email, child, key, true);
    } catch { /* see above */ }
  }
  return privateJson({ ok: true });
}
/** An address nobody answered from isn't kept longer than its link. */
export const sweepYoung = (env) => env.DB.prepare('UPDATE young_people SET parent_hash = NULL, code_hash = NULL, code_until = 0 WHERE agreed_at IS NULL AND parent_hash IS NOT NULL AND code_until < ?').bind(now(env));

// For the owner ----------------------------------------------------------------

const SAID = `(SELECT band FROM account_age_signals WHERE user_id = u.id AND band != 'adult' ORDER BY instr('under_13 13_15 16_17', band) LIMIT 1)`;
const ownerOnly = async (request, env) => { const u = await requireUser(request, env); if (!u.owner) fail(403, 'owner_only'); return u; };
/** GET /v1/admin/young: whose parent said yes, and who waits for one. */
export async function youngQueue(request, env) {
  await ownerOnly(request, env);
  const { results } = await env.DB.prepare(`SELECT y.*, u.handle, u.age_band, ${SAID} said FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE y.parent_hash IS NOT NULL ORDER BY y.agreed_at DESC LIMIT 200`).all();
  return privateJson({ on: groupsOpen(env).length > 0, people: results.map((r) => ({ handle: r.handle, group: younger(r.age_band, r.said ?? 'unknown'), agreedAt: r.agreed_at, open: saidYes(r), mayPost: !!r.may_post, mayChat: !!r.may_chat })) });
}
/** POST /v1/admin/young {handle, ok: false}: the owner doubts that this was a parent. Only a parent can say yes. */
export async function sendBack(request, env) {
  const owner = await ownerOnly(request, env), b = await body(request);
  requireFresh(env, owner);
  if (typeof b.handle !== 'string' || b.ok !== false) fail(400, 'bad_field');
  const y = await env.DB.prepare(`SELECT y.user_id FROM young_people y JOIN users u ON u.id = y.user_id AND u.deleted = 0 WHERE u.handle = ?`).bind(b.handle).first() || fail(404, 'no_user');
  await runAll(env, [...sentBack(env, y.user_id),
    env.DB.prepare(`INSERT INTO mod_actions (id, admin_id, action, target_type, target_id, created_at, person_id) VALUES (?, ?, 'young_no', 'user', ?, ?, ?)`).bind(newId('m_'), owner.id, y.user_id, now(env), y.user_id)]);
  return youngQueue(request, env);
}

/** For when an account goes. */
export const leavingYoung = (env, id) => [
  env.DB.prepare('DELETE FROM young_people WHERE user_id = ?').bind(id),
  env.DB.prepare('DELETE FROM young_saves WHERE user_id = ?1 OR track_id IN (SELECT id FROM tracks WHERE user_id = ?1)').bind(id),
  env.DB.prepare('DELETE FROM shelf WHERE track_id IN (SELECT id FROM tracks WHERE user_id = ?)').bind(id),
];
