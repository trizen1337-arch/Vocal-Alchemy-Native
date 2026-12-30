import { requireFresh } from './auth.js';
import { requireOwner } from './editorial.js';
import { eligible, grantSql } from './editorialAccess.js';
import { independentWork } from './editorialConflicts.js';
import { hiddenFromSql } from './graph.js';
import { RULES } from './rules.js';
import { logged } from './team.js';
import { body, DAY, dayOf, fail, newId, now, privateJson } from './util.js';

const KINDS = ['review', 'judge'];
const REASONS = "('editorial_review', 'editorial_judge')";
const MANAGEMENT_LIMIT = 1_000_000;

const amount = (n, min, max) => {
  if (!Number.isSafeInteger(n) || n < min || n > max) fail(400, 'bad_editorial_reward_policy');
  return n;
};

async function policy(env) {
  const { results } = await env.DB.prepare('SELECT * FROM editorial_reward_policy').all();
  return Object.fromEntries(KINDS.map((kind) => {
    const row = results.find((r) => r.kind === kind);
    return [kind, { enabled: !!row?.enabled, creditsPerAward: row?.credits_per_award ?? null,
      dailyUserCap: row?.daily_user_cap ?? null, dailyTotalCap: row?.daily_total_cap ?? null }];
  }));
}

export async function rewardPolicy(request, env) {
  await requireOwner(request, env);
  return privateJson({ rewards: await policy(env) });
}

export async function setRewardPolicy(request, env, kind) {
  const owner = await requireOwner(request, env);
  requireFresh(env, owner);
  if (!KINDS.includes(kind)) fail(404, 'no_editorial_reward_kind');
  const b = await body(request);
  if (typeof b.enabled !== 'boolean') fail(400, 'bad_editorial_reward_policy');
  const ownerExists = `EXISTS (SELECT 1 FROM users u WHERE u.id = ?1 AND u.owner = 1 AND ${eligible('u')} AND u.muted_until <= ?2)`;
  const at = now(env);
  let update, note;
  if (b.enabled) {
    // The paid review itself cannot be used to mint credits between accounts.
    const perAward = amount(b.creditsPerAward, 1, kind === 'review' ? RULES.teamReview.credits - 1 : MANAGEMENT_LIMIT);
    const userCap = amount(b.dailyUserCap, perAward, MANAGEMENT_LIMIT);
    const totalCap = amount(b.dailyTotalCap, userCap, MANAGEMENT_LIMIT);
    update = env.DB.prepare(`INSERT INTO editorial_reward_policy (kind, enabled, credits_per_award, daily_user_cap, daily_total_cap)
      SELECT ?3, 1, ?4, ?5, ?6 WHERE ${ownerExists}
      ON CONFLICT(kind) DO UPDATE SET enabled = 1, credits_per_award = excluded.credits_per_award,
        daily_user_cap = excluded.daily_user_cap, daily_total_cap = excluded.daily_total_cap
      WHERE enabled = 0 OR credits_per_award != excluded.credits_per_award
        OR daily_user_cap != excluded.daily_user_cap OR daily_total_cap != excluded.daily_total_cap`)
      .bind(owner.id, at, kind, perAward, userCap, totalCap);
    note = `${kind} enabled, ${perAward} per award, ${userCap} per account per day, ${totalCap} per day`;
  } else {
    update = env.DB.prepare(`UPDATE editorial_reward_policy SET enabled = 0 WHERE kind = ?3 AND enabled = 1 AND ${ownerExists}`)
      .bind(owner.id, at, kind);
    note = `${kind} disabled`;
  }
  await env.DB.batch([update, logged(env, owner, 'editorial_reward_policy', 'editorial_reward', kind, { note, onlyChanged: true })]);
  return privateJson({ rewards: await policy(env) });
}

const SOURCE = {
  review: {
    permission: 'reviewer', actor: 'r.by_id', artist: 'r.user_id', table: 'team_reviews r',
    qualified: `r.status = 'done' AND r.cost > p.credits_per_award
      AND EXISTS (SELECT 1 FROM mod_actions WHERE id = ?7)`,
  },
  judge: {
    permission: 'judge', actor: 'r.judge_id', artist: 'r.artist_id', table: 'judgments r',
    qualified: `r.words = 'useful' AND r.feedback_only = 0 AND r.calibration = 0
      AND EXISTS (SELECT 1 FROM credit_ledger base WHERE base.user_id = r.judge_id
        AND base.reason = 'judged' AND base.ref = r.assignment_id AND base.delta > 0)`,
  },
};

/** Run in the batch that completed the work. Review deliveries use that batch's
 * audit id and judging uses its new judgment id, so a stale submit cannot claim. */
export function editorialBonus(env, kind, completionId, ledgerId, at, auditId) {
  const q = SOURCE[kind];
  return env.DB.prepare(`INSERT INTO credit_ledger (id, user_id, delta, reason, day, created_at, ref)
    SELECT ?1, e.id, p.credits_per_award, 'editorial_' || p.kind, ?3, ?4, t.id
    FROM editorial_reward_policy p JOIN ${q.table} ON r.id = ?2
      JOIN tracks t ON t.id = r.track_id
      JOIN users e ON e.id = ${q.actor}
      JOIN users a ON a.id = ${q.artist} AND a.id = t.user_id
    WHERE p.kind = ?5 AND p.enabled = 1 AND ${q.qualified}
      AND t.kind = 'song' AND t.status = 'live' AND t.battle_only = 0 AND t.is_calibration = 0
      AND ${eligible('e')} AND e.muted_until <= ?4 AND ${grantSql('e', q.permission)} = 1
      AND ${eligible('a')} AND a.created_at <= ?6
      AND ${independentWork('t', 'e.id')} ${hiddenFromSql('a.id').replaceAll('?', 'e.id')}
      AND NOT EXISTS (SELECT 1 FROM credit_ledger l WHERE l.user_id = e.id AND l.ref = t.id AND l.reason IN ${REASONS})
      AND NOT EXISTS (
        SELECT 1 FROM credit_ledger l JOIN tracks seen ON seen.id = l.ref
        WHERE l.user_id IN (e.id, a.id) AND l.reason IN ${REASONS} AND l.created_at > ?8
          AND ((l.user_id = e.id AND seen.user_id = a.id) OR (l.user_id = a.id AND seen.user_id = e.id))
      )
      AND p.credits_per_award + (SELECT COALESCE(SUM(l.delta), 0) FROM credit_ledger l
        WHERE l.user_id = e.id AND l.reason = 'editorial_' || p.kind AND l.day = ?3) <= p.daily_user_cap
      AND p.credits_per_award + (SELECT COALESCE(SUM(l.delta), 0) FROM credit_ledger l
        WHERE l.reason IN ${REASONS} AND l.reason = 'editorial_' || p.kind AND l.day = ?3) <= p.daily_total_cap
    ON CONFLICT DO NOTHING`).bind(ledgerId, completionId, dayOf(at), at, kind,
    at - RULES.newAccountDays * DAY, auditId ?? null, at - RULES.pairCooldownDays * DAY);
}
