// The meter. Cloudflare gives every account so many "neurons" a day for its AI
// models and bills what goes past them. Nobody here is to be billed for Barvis:
// every asking goes through run(), which writes down what it took, and before the
// free share is used up he stops until the next day. It starts anew at midnight UTC,
// as Cloudflare's does. The counts here are our own, so there is room left below.

import { dayOf, now } from './util.js';
import { RULES } from './rules.js';

const A = RULES.ai;
/** Neurons for a token in and a token out, from Cloudflare's prices of 26 December 2026 ($0.011 for 1,000 neurons). */
const TOKENS = {
  '@cf/deepseek-ai/deepseek-v4.1-flash-1214': [0.0273, 0.1091],
  '@cf/zai-org/glm-4.7-flash': [0.0055, 0.0364],
  '@cf/google/gemma-4-26b-a4b-it': [0.0091, 0.0273],
};
const DEAR = [0.13, 0.4];          // one that isn't in the list counts as an expensive one
const EAR = 46.63 / 60;            // speech recognition, for a second
const DECIDE = 32;                 // clef-omni, for one asking with sound

/** What one asking took. */
export function neurons(model, input, r) {
  if (/whisper/.test(model)) return EAR * (Number(r?.transcription_info?.duration) || (input.audio?.length || 0) * 0.75 / 16000 || 60);
  if (/clef/.test(model)) return DECIDE;
  const [i, o] = TOKENS[model] || DEAR, u = r?.usage || {};
  const chars = (input.messages || []).reduce((n, m) => n + String(m.content).length, 0);
  return i * (u.prompt_tokens ?? chars / 3.5) + o * (u.completion_tokens ?? input.max_tokens ?? 500);
}

const add = async (env, by, n) => env.DB.prepare(`INSERT INTO ai_days (day, ${by}) VALUES (?1, ?2) ON CONFLICT (day) DO UPDATE SET ${by} = MAX(0, ${by} + ?2)`).bind(dayOf(now(env)), n).run();

// A resource, database or lease interruption must escape the listener's
// provider fallback and retry logic. The queue will defer or drop the claim.
export class ReviewDeferred extends Error {
  constructor(message, { cause, retryAt } = {}) {
    super(message, { cause });
    this.retryAt = retryAt;
  }
}

export const reviewStage = (env, key, work, usable) =>
  env.barvisCheckpoint ? env.barvisCheckpoint(key, work, usable) : work();

const reserveEstimate = (model, input, seconds) => {
  if (/whisper/.test(model)) return Math.ceil(EAR * (seconds + 1));
  if (/clef/.test(model)) return DECIDE;
  const [i, o] = TOKENS[model] || DEAR;
  const bytes = new TextEncoder().encode(JSON.stringify(input.messages || [])).length;
  return Math.ceil(i * (bytes + 256) + o * (input.max_tokens ?? 500));
};

async function runForReview(env, model, input, seconds) {
  const reserved = reserveEstimate(model, input, seconds);
  if (!Number.isFinite(reserved) || reserved <= 0) throw new ReviewDeferred('invalid inference estimate');
  const t = now(env), day = dayOf(t), lease = env.barvisLease(t);
  let booked;
  try {
    booked = await env.DB.prepare(
      `INSERT INTO ai_days (day, hears)
       SELECT ?1, ?2 WHERE ?2 <= ?3 ${env.clock ? '' : "AND ?1 = date('now')"} AND EXISTS (${lease.sql})
       ON CONFLICT (day) DO UPDATE SET hears = hears + ?2
       WHERE hears + writes + ?2 <= ?3`,
    ).bind(day, reserved, A.stop, ...lease.args).run();
  } catch (error) {
    throw new ReviewDeferred('inference reservation unavailable', { cause: error });
  }
  if (!booked.meta.changes) throw new ReviewDeferred('budget or lease unavailable', {
    retryAt: Date.parse(`${day}T00:00:00Z`) + 86_400_000,
  });
  // Charge the reservation's UTC day. If it rolled while D1 was replying,
  // leave the conservative charge in place and obtain a fresh one on resume.
  if (dayOf(now(env)) !== day || now(env) >= env.barvisLeaseUntil) throw new ReviewDeferred('reservation expired');
  const response = await env.AI.run(model, input);
  // Only reconcile with metered usage. An exception, absent usage or an
  // ambiguous response leaves the entire reservation charged.
  const usage = response?.usage;
  const duration = response?.transcription_info?.duration;
  const measured = /whisper/.test(model)
    ? Number.isFinite(duration) && duration > 0
    : [usage?.prompt_tokens, usage?.completion_tokens].every((n) => Number.isFinite(n) && n >= 0);
  if (measured) {
    const actual = neurons(model, input, response);
    try {
      const settled = await env.DB.prepare(`UPDATE ai_days SET hears = MAX(0, hears + ?) WHERE day = ?`)
        .bind(actual - reserved, day).run();
      if (!settled.meta.changes) throw new ReviewDeferred('reservation missing');
    } catch (error) {
      throw new ReviewDeferred('inference accounting unavailable', { cause: error });
    }
  }
  return response;
}

/** Asks a model and writes down what it took. [by]: 'hears' or 'writes'. [tell] hears the count instead, for who has taken it beforehand. */
export async function run(env, model, input, { by = 'hears', tell = null, seconds } = {}) {
  if (env.barvisLease) return runForReview(env, model, input, seconds);
  let r;
  try { r = await env.AI.run(model, input); return r; } finally {
    // One that broke off may have taken something as well.
    const n = neurons(model, input, r) * (r ? 1 : 0.3);
    if (tell) tell(n); else await add(env, by, n).catch((e) => console.error(JSON.stringify({ at: 'meter', error: String(e?.message || e) })));
  }
}

export async function used(env) {
  return (await env.DB.prepare(`SELECT hears, writes FROM ai_days WHERE day = ?`).bind(dayOf(now(env))).first()) || { hears: 0, writes: 0 };
}
/** Whether there is enough of the free share left today to hear one more song to its end. */
export const canHear = async (env) => { const u = await used(env); return u.hears + u.writes + A.song <= A.stop; };

/** Takes [n] of today's share for writing, or gives false. Many at once can't get past it. */
export async function take(env, n, member = false) {
  const most = member ? A.writes + A.paid : A.freeWrites, stop = A.stop + (member ? A.paid : 0);
  const day = dayOf(now(env));
  await env.DB.prepare(`INSERT OR IGNORE INTO ai_days (day) VALUES (?)`).bind(day).run();
  return !!(await env.DB.prepare(`UPDATE ai_days SET writes = writes + ?2 WHERE day = ?1 AND writes + ?2 <= ?3 AND hears + writes + ?2 <= ?4`).bind(day, n, most, stop).run()).meta.changes;
}
/** After the writing: what it really took, against what was taken for it. */
export const settle = (env, taken, really) => add(env, 'writes', really - taken);
