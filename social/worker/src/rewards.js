// Credits are earned and spent; crowns are won. Both keep a ledger, and both
// come back as statements to run beside whatever earned them.

import { now, newId, dayOf } from './util.js';

export const credit = (env, userId, delta, reason) => {
  const t = now(env);
  return [
    env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at) VALUES (?, ?, ?, ?, ?, ?)`)
      .bind(newId('l_'), userId, delta, reason, dayOf(t), t),
    env.DB.prepare(`UPDATE users SET credits = MAX(0, credits + ?) WHERE id = ?`).bind(delta, userId),
  ];
};

/** Credits as a prize. The same [reason] and [ref] never pay twice, nor more than [perDay] of a reason in a day; the account's number follows by a trigger. */
export const prize = (env, userId, delta, reason, ref, perDay = 0) => {
  const t = now(env);
  return env.DB.prepare(
    `INSERT OR IGNORE INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
     SELECT ?1, id, ?3, ?4, ?5, ?6, ?7 FROM users WHERE id = ?2 AND banned = 0 AND ?3 > 0
        AND (?8 = 0 OR (SELECT COUNT(*) FROM credit_ledger WHERE user_id = ?2 AND reason = ?4 AND day = ?5) < ?8)`,
  ).bind(newId('l_'), userId, delta, reason, dayOf(t), t, String(ref), perDay);
};

/** Crowns for one win. The same [reason] and [ref] never pay twice, so settling twice is harmless. */
export const crown = (env, userId, delta, reason, ref) => [
  env.DB.prepare(`INSERT OR IGNORE INTO crown_ledger (id, user_id, delta, reason, ref, created_at) VALUES (?, ?, ?, ?, ?, ?)`)
    .bind(newId('w_'), userId, delta, reason, ref, now(env)),
  env.DB.prepare(`UPDATE users SET crowns = (SELECT COALESCE(SUM(delta), 0) FROM crown_ledger WHERE user_id = ?1) WHERE id = ?1`).bind(userId),
];
