export const KEYS = {
  permission: ['reviewer', 'judge', 'curator'],
  title: ['founding_reviewer', 'founding_judge', 'founding_curator'],
};

// Use the same restrictive bands, holds and verified signals as community access.
// The SQL predicate is also used inside writes so a revoked grant cannot be used later.
export const eligible = (u) => `${u}.banned = 0 AND ${u}.deleted = 0 AND ${u}.play_reviewer = 0
  AND ${u}.age_hold = 0 AND ${u}.age_band IN ('unknown', 'adult')
  AND NOT EXISTS (SELECT 1 FROM account_age_signals WHERE user_id = ${u}.id AND band != 'adult')`;

const inheritedReview = (u) => `(${u}.owner = 1 OR ${u}.role IN ('reviewer', 'mod', 'admin'))`;
export function permissionSql(u, key) {
  if (!KEYS.permission.includes(key)) throw new TypeError('Unknown editorial permission');
  return `(${eligible(u)} AND ${assignedSql(u, key)})`;
}

export const grantSql = (u, key) => `(SELECT enabled FROM editorial_assignments
  WHERE user_id = ${u}.id AND kind = 'permission' AND key = '${key}')`;

function assignedSql(u, key) {
  return `COALESCE(
    ${grantSql(u, key)},
    ${key === 'reviewer' ? inheritedReview(u) : '0'}
  )`;
}

// Owner authority for song selections is separate from assigned editorial roles.
export const selectionSql = (u, at) => `(${eligible(u)} AND ${u}.muted_until <= ${at}
  AND (${u}.owner = 1 OR ${assignedSql(u, 'curator')}))`;

export const reviewerSql = (u) => permissionSql(u, 'reviewer');

/** Whether the owner gave [user] a role in the music, held back for now or not. */
export const holdsRole = async (env, user) => user.role === 'reviewer'
  || !!(await env.DB.prepare(`SELECT 1 FROM editorial_assignments WHERE user_id = ? AND kind = 'permission' AND enabled = 1 LIMIT 1`).bind(user.id).first());
