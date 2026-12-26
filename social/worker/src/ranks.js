// A judge's rank: what their words were worth, how close they come on the
// hidden test songs, and what artists say about their feedback. It moves
// credits for nobody and mutes nobody; it stands beside what they write.

import { RULES } from './rules.js';

const R = RULES.judgeRank;
const between = (x, a, b) => Math.min(b, Math.max(a, x));

/** 0 to 100, from the last ratings ([{points, mark}]) and the test songs. 50 is where everyone starts, and few ratings can't move it far. */
export function rankOf(rows, { calib_count: n = 0, calib_err_avg: err = 0 } = {}) {
  const said = rows.filter((r) => r.points !== null && r.points !== undefined);
  const words = said.reduce((a, r) => a + r.points, 0) / (said.length + 8);
  const marked = said.filter((r) => r.mark);
  const marks = marked.reduce((a, r) => a + r.mark, 0) / (marked.length + 4);
  // Spot on is 1, two and a half points beside it 0, five or more -1.
  const ear = n ? (between(1 - err / 2.5, -1, 1) * n) / (n + 2) : 0;
  return Math.round(between(50 + 50 * (R.words * words + R.ear * ear + R.marks * marks), 0, 100) * 10) / 10;
}

/** The name of a rank, as artists see it. */
export function earOf(rank, ratings) {
  if (ratings < R.newUntil) return 'new';
  return R.names.find(([, from]) => rank >= from)[0];
}

/**
 * How far an artist's "helpful" and "not helpful" count, from what they said to
 * tough feedback that the rules found useful: [no] of [all]. Someone who waves
 * all of it away counts for little, in both directions.
 */
export const fairness = (no, all) => between(1 - 1.3 * (no / (all + 4)), 0.2, 1);
