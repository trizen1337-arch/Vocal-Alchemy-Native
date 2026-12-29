// D1's writer serializes claims and budget reservations. Every downstream
// write checks the claim generation and expiry in the same transaction.
import { dayOf, now } from './util.js';
import { RULES } from './rules.js';
import { ReviewDeferred } from './ai.js';

const B = RULES.barvis;
// Production leases use the primary's clock at execution as well as the
// worker's. Tests supply a clock so expiry and midnight are deterministic.
const DB_NOW = "(strftime('%s', 'now') * 1000 + substr(strftime('%f', 'now'), 4, 3))";

export function dailyLimit(env) {
  const cap = Number(env.BARVIS_DAILY_LIMIT);
  return Number.isInteger(cap) && cap > 0 && cap <= 2880 ? cap : B.perDay;
}

export async function queueTired(env) {
  const u = await env.DB.prepare('SELECT review_starts, hears, writes FROM ai_days WHERE day = ?').bind(dayOf(now(env))).first();
  return !!u && (u.review_starts >= dailyLimit(env) || u.hears + u.writes + RULES.ai.song > RULES.ai.stop);
}

export async function claim(env) {
  const A = RULES.ai, at = env.clock ? '?1' : `MAX(?1, ${DB_NOW})`;
  return env.DB.prepare(
    `WITH clock(at) AS MATERIALIZED (SELECT ${at})
     UPDATE barvis_notes SET state = 'busy', tries = tries + 1, attempts = MAX(attempts, tries) + 1,
       started_at = COALESCE(started_at, (SELECT at FROM clock)), due_at = (SELECT at + ?2 FROM clock)
     WHERE id = (
       SELECT id FROM barvis_notes, clock WHERE state IN ('waiting', 'busy') AND due_at <= at
          AND (started_at IS NOT NULL OR COALESCE((
            SELECT review_starts < ?3 AND hears + writes + ?4 <= ?5
              FROM ai_days WHERE day = date(at / 1000, 'unixepoch')
          ), 1))
       ORDER BY kind = 'full' DESC, created_at, id LIMIT 1
     ) RETURNING id, track_id, user_id, kind, tries, cost, due_at, attempts, heard, heard_for, checkpoints`,
  ).bind(now(env), B.lostMs, dailyLimit(env), A.song, A.stop).first();
}

// Used both at admission to the pipeline and when authorizing each side effect.
const TRACK = `FROM tracks t JOIN users u ON u.id = t.user_id
  WHERE t.status = 'live' AND t.kind = 'song' AND t.battle_only = 0 AND t.is_calibration = 0
    AND t.audio_key IS NOT NULL AND t.audio_key != '' AND t.barvis_off = 0
    AND u.barvis_off = 0 AND u.banned = 0 AND u.deleted = 0`;
const FIELDS = ['audio_key', 'preview_key', 'duration_ms', 'lyrics', 'going_for', 'sound_tags', 'writing_tags', 'genre', 'facts', 'meant'];
const snapshot = (track) => JSON.stringify(FIELDS.map((field) => track[field]));
export const sameReviewInput = (before, after) => snapshot(before) === snapshot(after);
export const activeTrack = (env, n) => env.DB.prepare(`SELECT t.* ${TRACK} AND t.id = ? AND u.id = ?`).bind(n.track_id, n.user_id).first();

const owner = (env, n, t) => ({
  sql: `id = ? AND state = 'busy' AND attempts = ? AND due_at > ${env.clock ? '?' : `MAX(?, ${DB_NOW})`}`,
  args: [n.id, n.attempts, t],
});
export function authorized(env, n, track, t) {
  const lease = owner(env, n, t);
  return {
    sql: `${lease.sql} AND EXISTS (SELECT 1 ${TRACK} AND t.id = barvis_notes.track_id AND u.id = barvis_notes.user_id
      AND json_array(${FIELDS.map((field) => `t.${field}`).join(', ')}) = ?)`,
    args: [...lease.args, snapshot(track)],
  };
}

export function leaseQuery(env, n, track, t) {
  const lease = authorized(env, n, track, t);
  return { sql: `SELECT 1 FROM barvis_notes WHERE ${lease.sql}`, args: lease.args };
}

// Check expiry once at the start of the D1 batch. Once fenced, only that
// transaction can observe 'settling', even if the clock advances mid-batch.
export function settleClaim(env, n, lease) {
  const guard = { sql: "id = ? AND attempts = ? AND state = 'settling'", args: [n.id, n.attempts] };
  return {
    begin: env.DB.prepare(`UPDATE barvis_notes SET state = 'settling' WHERE ${lease.sql}`).bind(...lease.args),
    guard,
    only: { sql: `SELECT 1 FROM barvis_notes WHERE ${guard.sql}`, args: guard.args },
  };
}

const CHECKPOINT_VERSION = 1; // Stage prompts and options are also part of their checkpoint keys.
const TRANSCRIPT_VERSION = 1; // Change after changing the audio cutting, recognition or normalization.
export const heardIdentity = (track, model, language) => JSON.stringify([TRANSCRIPT_VERSION, track.audio_key, track.duration_ms, model, language]);

export function scopedReview(env, n, track) {
  const checkpoints = JSON.parse(n.checkpoints);
  const scoped = Object.create(env);
  scoped.barvisLeaseUntil = n.due_at;
  scoped.barvisLease = (t) => leaseQuery(env, n, track, t);
  scoped.barvisCheckpoint = async (key, work, usable = (value) => value != null) => {
    const bytes = new TextEncoder().encode(JSON.stringify([CHECKPOINT_VERSION, track.audio_key, key]));
    const hash = Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', bytes)), (byte) => byte.toString(16).padStart(2, '0')).join('');
    if (Object.hasOwn(checkpoints, hash)) return structuredClone(checkpoints[hash]);
    const value = await work();
    if (!usable(value)) return value;
    const data = JSON.stringify(value);
    if (data.length > 32_768) return value;
    const lease = authorized(env, n, track, now(env));
    try {
      const saved = await env.DB.prepare(
        `UPDATE barvis_notes SET checkpoints = CASE WHEN length(checkpoints) + length(?) <= 262144
          THEN json_set(checkpoints, ?, json(?)) ELSE checkpoints END WHERE ${lease.sql}`,
      ).bind(data, `$.${hash}`, data, ...lease.args).run();
      if (!saved.meta.changes) throw new ReviewDeferred('checkpoint lease unavailable');
    } catch (error) {
      throw new ReviewDeferred('checkpoint unavailable', { cause: error });
    }
    return value;
  };
  return scoped;
}

export function waitForReview(env, n, due, { defer = false, track = null } = {}) {
  const lease = track ? authorized(env, n, track, now(env)) : owner(env, n, now(env));
  return env.DB.prepare(`UPDATE barvis_notes SET state = 'waiting', due_at = ?, tries = tries - ? WHERE ${lease.sql}`)
    .bind(due, defer ? 1 : 0, ...lease.args);
}

export function refund(env, guard) {
  const t = now(env);
  // The existing ledger uniqueness rule and credit trigger make the refund
  // idempotent and credit the balance inside the enclosing D1 batch.
  return env.DB.prepare(
    `INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
     SELECT 'l_bv_' || barvis_notes.id, user_id, cost, 'read_back', ?, ?, barvis_notes.id
     FROM barvis_notes WHERE cost > 0 AND ${guard.sql}
       AND EXISTS (SELECT 1 FROM users WHERE id = barvis_notes.user_id AND banned = 0)`,
  ).bind(dayOf(t), t, ...guard.args);
}

export function cancelReviews(env, where, args, { wipe = false } = {}) {
  const open = `${where} AND state IN ('waiting', 'busy')`;
  const clear = "heard = '', heard_for = '', checkpoints = '{}'";
  return [
    refund(env, { sql: open, args }),
    wipe
      ? env.DB.prepare(`UPDATE barvis_notes SET state = 'gone', result = '', says = '', ${clear} WHERE ${where}`).bind(...args)
      : env.DB.prepare(`UPDATE barvis_notes SET
          state = CASE WHEN state IN ('waiting', 'busy') THEN 'gone' ELSE state END, ${clear}
          WHERE ${where} AND (state IN ('waiting', 'busy') OR heard != '' OR checkpoints != '{}')`).bind(...args),
  ];
}

export function cancelClaim(env, n) {
  const lease = owner(env, n, now(env));
  const { begin, guard } = settleClaim(env, n, {
    sql: `${lease.sql} AND NOT EXISTS (SELECT 1 ${TRACK} AND t.id = barvis_notes.track_id AND u.id = barvis_notes.user_id)`,
    args: lease.args,
  });
  return [
    begin,
    refund(env, guard),
    env.DB.prepare(`UPDATE barvis_notes SET state = 'gone', result = '', heard = '', heard_for = '', says = '', checkpoints = '{}'
      WHERE ${guard.sql}`).bind(...guard.args),
  ];
}
