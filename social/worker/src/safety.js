// The safety desk: what someone reported as sexual and about someone under 18.
//
// It hides at the first report, a locked copy goes into a bucket of its own,
// and from then on it isn't there for anybody but the owner: not for whoever
// posted it, not for mods, not for admins. The copy is locked with the owner's
// public key, and the key that opens it is on neither Cloudflare nor GitHub.
// A person always decides, and a person always files the report. The design,
// and the law behind it, is in docs/audit/CHILD-SAFETY-DESIGN.md.

import { fail, json, privateJson, body, now, newId, str, flag, bucket, forget, DAY } from './util.js';
import { requireUser, requireFresh } from './auth.js';
import { RULES } from './rules.js';
import { notice, runAll } from './notices.js';
import { target, setStatus } from './moderation.js';
import { endTrust } from './team.js';
import { drop } from './storage.js';
import { keyOf } from './media.js';

export const REASON = 'child_safety';
const S = RULES.safety;

/** On only when there is a place to keep things and a key to lock them with. */
export const deskOn = (env) => flag(env, 'SAFETY_DESK') && !!env.HOLD && !!env.HOLD_PUBLIC_KEY;

// Locking -----------------------------------------------------------------------

const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
const sha = async (bytes) => hex(await crypto.subtle.digest('SHA-256', bytes));

/**
 * Locks [bytes]: a fresh AES key for this one item, itself locked with the
 * owner's RSA key. One byte of version, two of length, the locked key, twelve
 * of nonce, then the rest. web/public/js/hold.js opens it.
 */
export async function lock(env, bytes) {
  const spki = Uint8Array.from(atob(String(env.HOLD_PUBLIC_KEY).replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0));
  const pub = await crypto.subtle.importKey('spki', spki, { name: 'RSA-OAEP', hash: 'SHA-256' }, false, ['encrypt']);
  const raw = crypto.getRandomValues(new Uint8Array(32)), iv = crypto.getRandomValues(new Uint8Array(12));
  const aes = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt']);
  const [head, inside] = await Promise.all([
    crypto.subtle.encrypt({ name: 'RSA-OAEP' }, pub, raw),
    crypto.subtle.encrypt({ name: 'AES-GCM', iv }, aes, bytes),
  ]);
  const out = new Uint8Array(3 + head.byteLength + 12 + inside.byteLength);
  out.set([1, head.byteLength >> 8, head.byteLength & 255]);
  out.set(new Uint8Array(head), 3);
  out.set(iv, 3 + head.byteLength);
  out.set(new Uint8Array(inside), 15 + head.byteLength);
  return { bytes: out, lock: (await sha(spki)).slice(0, 16) };
}

const wrote = (env, id, by, did) => env.DB.prepare(`INSERT INTO hold_log (at, hold_id, by_id, did) VALUES (?, ?, ?, ?)`).bind(now(env), id, by, did);

// Holding -----------------------------------------------------------------------

/** Whether this is with the owner now, or was reported: then it isn't there for anyone else, also if the desk is switched off again. */
export async function held(env, type, id) {
  return !!(await env.DB.prepare(`SELECT 1 FROM holds WHERE target_type = ? AND target_id = ? AND state IN ('open', 'reported', 'ended') LIMIT 1`).bind(type, id).first());
}
/** Whether an account was closed over a report, which only the owner can undo. */
export async function closedBySafety(env, personId) {
  return !!(await env.DB.prepare(`SELECT 1 FROM holds WHERE person_id = ? AND state IN ('reported', 'ended') LIMIT 1`).bind(personId).first());
}

const HIDES = ['track', 'beat', 'comment', 'message', 'room_message', 'playlist', 'quiet', 'user'];
const PICTURES = { user: ['avatar', 'banner'], track: ['cover'], beat: ['cover'], playlist: ['cover'], crew: ['picture', 'banner'], room: ['picture'] };

/**
 * Whether one report by [viewer] is enough: an account that has been here a
 * while and hasn't misused this before. Something the owner looked at already
 * and put back needs the usual number of people as well.
 */
async function believed(env, viewer, type, id) {
  if (viewer.owner || viewer.byLink) return true; // whoever has a quiet page's link was given it
  const t = now(env);
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM reports r JOIN holds h ON h.target_type = r.target_type AND h.target_id = r.target_id AND h.misuse = 1
               WHERE r.reporter_id = ?1 AND r.reason = '${REASON}' AND r.created_at <= h.decided_at) misused,
            (SELECT COUNT(*) FROM reports WHERE reporter_id = ?1 AND reason = '${REASON}' AND created_at > ?2) today,
            (SELECT COUNT(*) FROM holds WHERE target_type = ?3 AND target_id = ?4 AND state = 'released') cleared`,
  ).bind(viewer.id, t - DAY, type, id).first();
  return viewer.created_at <= t - S.accountDays * DAY && r.misused < S.misuses && r.today <= S.perDay && !r.cleared;
}

/**
 * A song by somebody under 18, which nobody heard before it was up: one report takes it down until a person looked. Not by
 * somebody who did that to three today already, or was told twice that there was nothing wrong, and not once a person put it back.
 */
export async function oneIsEnough(env, viewer, id) {
  const r = await env.DB.prepare(
    `SELECT (SELECT COUNT(*) FROM reports r JOIN tracks t ON t.id = r.target_id AND t.kind = 'young' WHERE r.reporter_id = ?1 AND r.target_type = 'track' AND r.created_at > ?2) today,
            (SELECT COUNT(*) FROM reports r JOIN tracks t ON t.id = r.target_id AND t.kind = 'young' WHERE r.reporter_id = ?1 AND r.target_type = 'track' AND r.status = 'dismissed') wrong,
            (SELECT COUNT(*) FROM reports WHERE target_type = 'track' AND target_id = ?3 AND status = 'dismissed') cleared`,
  ).bind(viewer.id, now(env) - DAY, id).first();
  return r.today <= 3 && r.wrong < 2 && !r.cleared;
}

/** What a report for this reason sets off, once it is written down. */
export async function takeIn(env, viewer, type, id, t, row) {
  const at = now(env);
  const people = (await env.DB.prepare(`SELECT COUNT(DISTINCT reporter_id) n FROM reports WHERE target_type = ? AND target_id = ? AND status = 'open'`).bind(type, id).first()).n;
  const hides = HIDES.includes(type) && (t.person || ['live', 'young'].includes(row.status)) && ((await believed(env, viewer, type, id)) || (row.kind === 'young' && await oneIsEnough(env, viewer, id)) || people >= RULES.autoHideReports);
  let hold = await env.DB.prepare(`SELECT * FROM holds WHERE target_type = ? AND target_id = ? AND state = 'open'`).bind(type, id).first();
  const fresh = !hold;
  if (fresh) {
    const who = await env.DB.prepare(`SELECT id, handle, created_at FROM users WHERE id = ?`).bind(row[t.owner]).first();
    const made = newId('h_');
    await runAll(env, [
      env.DB.prepare(`INSERT OR IGNORE INTO holds (id, opened_at, person_id, handle, joined_at, target_type, target_id) VALUES (?, ?, ?, ?, ?, ?, ?)`)
        .bind(made, at, row[t.owner], who?.handle ?? '', who?.created_at ?? null, type, id),
      wrote(env, made, 'deivox', 'held'),
    ]);
    // Two at the same moment: the first one's is the one.
    hold = await env.DB.prepare(`SELECT * FROM holds WHERE target_type = ? AND target_id = ? AND state = 'open'`).bind(type, id).first();
  }
  // Out of sight first, then the copy, which takes longer.
  if (hides && !hold.hid) await hide(env, hold, type, id, t, row);
  if (!hold.copied_at) await copy(env, hold).catch((e) => console.error(JSON.stringify({ at: 'hold', error: String(e?.message || e) })));
  await tellOwner(env, viewer.id);
  return hides || !!hold.hid;
}

async function hide(env, hold, type, id, t, row) {
  const at = now(env), was = { status: row.status ?? null };
  const pics = t.person ? PICTURES.user.filter((w) => row[w]) : [];
  for (const w of pics) was[w] = row[w];
  // One song of a quiet page closes the page.
  if (type === 'quiet') was.page = (await env.DB.prepare(`SELECT status FROM quiet_pages WHERE id = ?`).bind(row.page_id).first())?.status;
  await runAll(env, [
    ...(t.person ? [] : setStatus(env, type, t, row, 'hidden')),
    ...pics.flatMap((w) => [
      env.DB.prepare(`UPDATE images SET taken_at = ?, taken_from = ? WHERE id = ?`).bind(at, `user:${id}:${w}`, row[w]),
      env.DB.prepare(`UPDATE users SET ${w} = NULL WHERE id = ? AND ${w} = ?`).bind(id, row[w]),
    ]),
    pics.length && forget(env, 'discover'),
    was.page === 'live' && env.DB.prepare(`UPDATE quiet_pages SET status = 'hidden' WHERE id = ?`).bind(row.page_id),
    // What a list of conversations shows of the newest message is a copy of it.
    ...lastLines(env, type, row, 'Message hidden'),
    env.DB.prepare(`UPDATE holds SET hid = 1, was = ? WHERE id = ?`).bind(JSON.stringify(was), hold.id),
  ]);
}
function lastLines(env, type, row, says) {
  if (type === 'message') return [env.DB.prepare(`UPDATE dm_threads SET last_body = ? WHERE last_at = ? AND ((user_id = ? AND other_id = ?) OR (user_id = ? AND other_id = ?))`).bind(says, row.created_at, row.from_id, row.to_id, row.to_id, row.from_id)];
  if (type === 'room_message') return [env.DB.prepare(`UPDATE rooms SET last_body = ? WHERE id = ? AND last_at = ?`).bind(says, row.room_id, row.created_at)];
  return [];
}

/** Locks everything about it away. Done again from the start if it stopped halfway. */
async function copy(env, hold) {
  const { row } = await target(env, hold.target_type, hold.target_id);
  const was = JSON.parse(hold.was), type = hold.target_type, parts = [];
  const file = async (kind, key) => {
    const got = key && await bucket(env).get(key);
    if (got) parts.push({ kind, type: got.httpMetadata?.contentType || 'application/octet-stream', bytes: new Uint8Array(await new Response(got.body).arrayBuffer()) });
  };
  const words = await around(env, type, row);
  parts.push({ kind: 'text', type: 'application/json', bytes: new TextEncoder().encode(JSON.stringify(words)) });
  for (const p of parts.splice(0)) await keep(env, hold.id, p);
  // One at a time, so that no more than one file is ever held here.
  for (const [kind, key] of [['audio', row.audio_key], ['preview', row.preview_key], ...(PICTURES[type] ?? []).map((w) => [w, (row[w] ?? was[w]) && keyOf(row[w] ?? was[w])])]) {
    await file(kind, key);
    for (const p of parts.splice(0)) await keep(env, hold.id, p);
  }
  await runAll(env, [env.DB.prepare(`UPDATE holds SET copied_at = ? WHERE id = ?`).bind(now(env), hold.id), wrote(env, hold.id, 'deivox', 'copied')]);
}
async function keep(env, holdId, { kind, type, bytes }) {
  const key = `${holdId}/${kind}`, locked = await lock(env, bytes);
  await env.HOLD.put(key, locked.bytes, { httpMetadata: { contentType: 'application/octet-stream' } });
  await env.DB.prepare(`INSERT OR REPLACE INTO hold_items (hold_id, key, kind, type, sha256, bytes, lock) VALUES (?, ?, ?, ?, ?, ?, ?)`)
    .bind(holdId, key, kind, type, await sha(bytes), bytes.length, locked.lock).run();
}

/** The words of it, and around it: for a message, what the two wrote to each other in the month before. */
async function around(env, type, row) {
  const at = now(env), pick = (...cols) => Object.fromEntries(cols.filter((c) => row[c] !== undefined && row[c] !== null && row[c] !== '').map((c) => [c, row[c]]));
  const it = pick('id', 'title', 'name', 'handle', 'display_name', 'bio', 'city', 'links', 'description', 'about', 'lyrics', 'topic', 'rules', 'body', 'attach', 'track_id', 'room_id', 'from_id', 'to_id', 'user_id', 'created_at', 'live_at');
  const [reports, before] = (await env.DB.batch([
    env.DB.prepare(`SELECT reason, note, created_at FROM reports WHERE target_type = ? AND target_id = ? ORDER BY created_at`).bind(type, row.id),
    type === 'message'
      ? env.DB.prepare(`SELECT id, from_id, to_id, body, status, created_at FROM messages WHERE ((from_id = ?1 AND to_id = ?2) OR (from_id = ?2 AND to_id = ?1)) AND created_at > ?3 ORDER BY created_at DESC LIMIT 1000`).bind(row.from_id, row.to_id, at - S.aroundDays * DAY)
      : type === 'room_message'
        ? env.DB.prepare(`SELECT id, user_id, body, status, created_at FROM room_messages WHERE room_id = ? AND created_at BETWEEN ? AND ? ORDER BY created_at LIMIT 200`).bind(row.room_id, row.created_at - DAY, row.created_at + DAY)
        : env.DB.prepare(`SELECT 1 WHERE 0`),
  ])).map((r) => r.results);
  return { kind: type, it, reports, around: before, copiedAt: at };
}

const tellOwner = async (env, not = null) => {
  const owner = await env.DB.prepare(`SELECT id FROM users WHERE owner = 1`).first();
  if (owner && owner.id !== not) await runAll(env, [notice(env, { to: owner.id, key: 'safety', kind: 'reports' })]);
};

// Deciding -----------------------------------------------------------------------

/** The owner, with two-step sign-in on. [fresh]: and the password typed just now. */
async function owner(request, env, fresh = true) {
  const user = await requireUser(request, env);
  if (!deskOn(env) || !user.owner) fail(404, 'not_found');
  if (!user.totp_on) fail(403, 'two_step_first', 'Turn on two-step sign-in first');
  if (fresh) requireFresh(env, user);
  return user;
}
const view = (h) => ({
  id: h.id, type: h.target_type, state: h.state, openedAt: h.opened_at, handle: h.handle, hidden: !!h.hid, copied: !!h.copied_at,
  reports: h.reports, reportNo: h.report_no, reportedAt: h.reported_at, keepUntil: h.keep_until,
});
const HOLDS = `SELECT h.*, (SELECT COUNT(*) FROM reports r WHERE r.target_type = h.target_type AND r.target_id = h.target_id AND r.reason = '${REASON}') reports FROM holds h`;

/** GET /v1/safety/holds: what waits, and what is kept. Nothing of what is in it. */
export async function list(request, env) {
  await owner(request, env, false);
  const rows = (await env.DB.prepare(`${HOLDS} WHERE h.state IN ('open', 'reported') ORDER BY h.state = 'open' DESC, h.opened_at LIMIT 200`).all()).results;
  return privateJson({ items: rows.map(view) });
}

async function one(env, id) {
  return (await env.DB.prepare(`${HOLDS} WHERE h.id = ?`).bind(id).first()) || fail(404, 'no_hold');
}
/** GET /v1/safety/holds/:id: what the CyberTipline asks for, as far as Deivox has it. */
export async function open(request, env, id) {
  const user = await owner(request, env);
  const h = await one(env, id);
  await wrote(env, id, user.id, 'opened').run();
  const [items, log] = (await env.DB.batch([
    env.DB.prepare(`SELECT kind, type, sha256, bytes, lock FROM hold_items WHERE hold_id = ? ORDER BY kind = 'text' DESC, kind`).bind(id),
    env.DB.prepare(`SELECT at, did FROM hold_log WHERE hold_id = ? ORDER BY at, rowid`).bind(id),
  ])).map((r) => r.results);
  return privateJson({ hold: { ...view(h), accountId: h.person_id, joinedAt: h.joined_at, targetId: h.target_id, items, log } });
}
/** GET /v1/safety/holds/:id/items/:kind: the locked copy. Only the owner's own key opens it, on their own machine. */
export async function item(request, env, id, kind) {
  const user = await owner(request, env);
  await one(env, id);
  const x = await env.DB.prepare(`SELECT key FROM hold_items WHERE hold_id = ? AND kind = ?`).bind(id, kind).first() || fail(404, 'no_item');
  const got = await env.HOLD.get(x.key) || fail(404, 'no_item');
  await wrote(env, id, user.id, 'looked').run();
  return new Response(got.body, { headers: { 'content-type': 'application/octet-stream', 'cache-control': 'private, no-store', 'x-content-type-options': 'nosniff' } });
}

/** POST /v1/safety/holds/:id {do: 'report', reportNo} | {do: 'release', misuse?} | {do: 'keep', until} */
export async function decide(request, env, id) {
  const user = await owner(request, env);
  const h = await one(env, id), b = await body(request), at = now(env);
  if (b.do === 'keep') {
    const until = Number(b.until);
    if (h.state !== 'reported') fail(409, 'not_reported', 'Only something you reported is kept longer');
    if (!Number.isSafeInteger(until) || until <= h.keep_until || until > at + 10 * 365 * DAY) fail(400, 'bad_field', 'Pick a later day');
    await runAll(env, [env.DB.prepare(`UPDATE holds SET keep_until = ? WHERE id = ?`).bind(until, id), wrote(env, id, user.id, 'kept')]);
  } else {
    if (h.state !== 'open') fail(409, 'decided', 'This is decided already');
    if (b.do === 'report') await reported(env, user, h, str(b.reportNo ?? '', { min: 3, max: 60, name: 'the report’s number' }));
    else if (b.do === 'release') await released(env, user, h, b.misuse === true);
    else fail(400, 'bad_action');
  }
  return privateJson({ hold: view(await one(env, id)) });
}

/** It was that, and the owner has filed it: the locked copy is the only one left, and the account is closed. */
async function reported(env, user, h, reportNo) {
  const at = now(env), type = h.target_type;
  // Nothing is deleted before the copy is whole.
  if (!h.copied_at) await copy(env, h);
  const { t, row } = await target(env, type, h.target_id), was = JSON.parse(h.was);
  const pics = (PICTURES[type] ?? []).map((w) => row[w] ?? was[w]).filter(Boolean);
  const wipe = {
    track: `audio_key = NULL, preview_key = NULL, cover = NULL, bytes = 0, title = 'Removed', description = '', lyrics = '', peaks = '', shared = 0`,
    beat: `audio_key = NULL, cover = NULL, bytes = 0, title = 'Removed', about = '', peaks = ''`,
    playlist: `cover = NULL, title = 'Removed', about = ''`, comment: `body = ''`, quiet: `audio_key = NULL, bytes = 0, title = '', beat = '', peaks = ''`, message: `body = ''`, room_message: `body = ''`,
    user: `avatar = NULL, banner = NULL`, crew: `picture = NULL, banner = NULL`, room: `picture = NULL`,
  }[type];
  await drop(env, [row.audio_key, row.preview_key, ...pics.map(keyOf)]);
  await runAll(env, [
    ...(t.person ? [] : setStatus(env, type, t, row, 'removed')),
    wipe && env.DB.prepare(`UPDATE ${t.table} SET ${wipe} WHERE id = ?`).bind(row.id),
    ...lastLines(env, type, row, 'Message deleted'),
    ...pics.map((p) => env.DB.prepare(`DELETE FROM images WHERE id = ?`).bind(p)),
    env.DB.prepare(`UPDATE reports SET status = 'upheld' WHERE target_type = ? AND target_id = ? AND status = 'open'`).bind(type, h.target_id),
    env.DB.prepare(`UPDATE users SET banned = 1 WHERE id = ? AND deleted = 0 AND owner = 0`).bind(h.person_id),
    ...endTrust(env, h.person_id), // as with any ban
    env.DB.prepare(`DELETE FROM sessions WHERE user_id = ? AND user_id NOT IN (SELECT id FROM users WHERE owner = 1)`).bind(h.person_id),
    ...['hot', 'radio', 'discover'].map((k) => forget(env, k)),
    env.DB.prepare(`UPDATE holds SET state = 'reported', report_no = ?, reported_at = ?, decided_at = ?, keep_until = ? WHERE id = ?`).bind(reportNo, at, at, at + S.keepDays * DAY, h.id),
    wrote(env, h.id, user.id, 'reported'),
  ]);
}

/** It wasn't that: it comes back as it was, and the copy goes at once. */
async function released(env, user, h, misuse) {
  const at = now(env), type = h.target_type, was = JSON.parse(h.was);
  const found = h.hid ? await target(env, type, h.target_id).catch(() => null) : null;
  const back = [];
  if (found && found.t.person) {
    for (const w of PICTURES.user) if (was[w]) back.push(
      env.DB.prepare(`UPDATE users SET ${w} = ? WHERE id = ? AND ${w} IS NULL AND deleted = 0 AND EXISTS (SELECT 1 FROM images WHERE id = ?)`).bind(was[w], h.target_id, was[w]),
      env.DB.prepare(`UPDATE images SET taken_at = NULL, taken_from = NULL WHERE id = ? AND EXISTS (SELECT 1 FROM users WHERE id = ? AND ${w} = ?)`).bind(was[w], h.target_id, was[w]),
    );
  } else if (found?.row.status === 'hidden') {
    back.push(...setStatus(env, type, found.t, found.row, was.status || 'live'), ...lastLines(env, type, found.row, String(found.row.body ?? '').slice(0, 120)));
    if (was.page === 'live') back.push(env.DB.prepare(`UPDATE quiet_pages SET status = 'live' WHERE id = ? AND status = 'hidden'
      AND NOT EXISTS (SELECT 1 FROM holds h JOIN quiet_songs s ON s.id = h.target_id WHERE h.target_type = 'quiet' AND h.state = 'open' AND h.id != ? AND s.page_id = quiet_pages.id)
      AND NOT EXISTS (SELECT 1 FROM reports WHERE target_type = 'quiet_page' AND target_id = quiet_pages.id AND status = 'open')`).bind(found.row.page_id, h.id));
  }
  await runAll(env, [
    ...back,
    env.DB.prepare(`UPDATE reports SET status = 'dismissed' WHERE target_type = ? AND target_id = ? AND reason = '${REASON}' AND status = 'open'`).bind(type, h.target_id),
    env.DB.prepare(`UPDATE holds SET state = 'released', misuse = ?, decided_at = ?, handle = '' WHERE id = ?`).bind(misuse ? 1 : 0, at, h.id),
    wrote(env, h.id, user.id, 'released'),
  ]);
  await empty(env, h.id);
}
async function empty(env, holdId) {
  const keys = (await env.DB.prepare(`SELECT key FROM hold_items WHERE hold_id = ?`).bind(holdId).all()).results.map((r) => r.key);
  if (keys.length) await env.HOLD.delete(keys);
  await env.DB.prepare(`DELETE FROM hold_items WHERE hold_id = ?`).bind(holdId).run();
}

// By itself ---------------------------------------------------------------------

/** Copies that didn't finish, what a year has passed for, and a word to the owner every day something waits. */
export async function sweepHolds(env) {
  if (!env.HOLD || !env.HOLD_PUBLIC_KEY) return;
  const t = now(env);
  const [undone, over, waits, left] = (await env.DB.batch([
    env.DB.prepare(`SELECT * FROM holds WHERE state = 'open' AND copied_at IS NULL LIMIT 3`),
    env.DB.prepare(`SELECT id FROM holds WHERE state = 'reported' AND keep_until < ? LIMIT 10`).bind(t),
    env.DB.prepare(`SELECT 1 FROM holds WHERE state = 'open' AND opened_at < ? LIMIT 1`).bind(t - DAY),
    env.DB.prepare(`SELECT DISTINCT i.hold_id id FROM hold_items i JOIN holds h ON h.id = i.hold_id WHERE h.state = 'released' LIMIT 10`),
  ])).map((r) => r.results);
  for (const h of undone) await copy(env, h).catch((e) => console.error(JSON.stringify({ at: 'hold', error: String(e?.message || e) })));
  for (const h of left) await empty(env, h.id);
  for (const h of over) {
    await empty(env, h.id);
    await runAll(env, [env.DB.prepare(`UPDATE holds SET state = 'ended', handle = '' WHERE id = ?`).bind(h.id), wrote(env, h.id, 'deivox', 'ended')]);
  }
  if (waits.length) {
    const told = await env.DB.prepare(`SELECT n.created_at at FROM notices n JOIN users u ON u.id = n.user_id AND u.owner = 1 WHERE n.key = 'safety'`).first();
    if (!told || told.at < t - DAY) await tellOwner(env);
  }
}

/** Before an account goes for good: what is held about it has to be whole first. */
export async function holdBeforeLeaving(env, personId) {
  if (!env.HOLD || !env.HOLD_PUBLIC_KEY) return;
  const rows = (await env.DB.prepare(`SELECT * FROM holds WHERE person_id = ? AND state = 'open' AND copied_at IS NULL`).bind(personId).all()).results;
  for (const h of rows) await copy(env, h);
}

/** GET /v1/features: which of the parts that can be switched are on, so the apps show only what works. */
export const features = (env, more = {}) => json({ safety: deskOn(env), ...more });
