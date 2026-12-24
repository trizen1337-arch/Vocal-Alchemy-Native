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

/** Crowns for one win. The same [reason] and [ref] never pay twice, so settling twice is harmless. */
export const crown = (env, userId, delta, reason, ref) => [
  env.DB.prepare(`INSERT OR IGNORE INTO crown_ledger (id, user_id, delta, reason, ref, created_at) VALUES (?, ?, ?, ?, ?, ?)`)
    .bind(newId('w_'), userId, delta, reason, ref, now(env)),
  env.DB.prepare(`UPDATE users SET crowns = (SELECT COALESCE(SUM(delta), 0) FROM crown_ledger WHERE user_id = ?1) WHERE id = ?1`).bind(userId),
];
