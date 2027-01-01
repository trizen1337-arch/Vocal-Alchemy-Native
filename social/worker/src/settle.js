// What falls due by itself: battle results, contests, last week's charts,
// yesterday's beat, and uploads that were cut off. Whoever's phone asks next sets it going, at most every
// few minutes, and the timer does every ten; doing it twice changes nothing.

import { sweepYoung } from './ages.js';
import { sweepCodes } from './emailJoin.js';
import { cached, now, DAY } from './util.js';
import { RULES } from './rules.js';
import { settleBattles } from './battles.js';
import { settleContests } from './contests.js';
import { settleWeek } from './top.js';
import { settleBeatDays } from './beats.js';
import { sweepStorage } from './storage.js';
import { sweepPieces } from './pieces.js';
import { sweepCyphers } from './cyphers.js';
import { sweepShared } from './shared.js';
import { tidyProblems } from './problems.js';
import { settleHearings } from './hearings.js';
import { settleReviews } from './teamreviews.js';
import { stopForBanned } from './pay.js';
import { catchUp } from './music/profile.js';
import { tellMix } from './music/listening.js';
import { sweepHolds } from './safety.js';
import { sweepQuiet } from './quiet.js';
import { countTitles } from './titling.js';

export async function housekeeping(env) {
  await cached(env, 'settled', RULES.settleEveryMs, async () => {
    await settleBattles(env);
    await settleContests(env);
    await settleWeek(env);
    await settleBeatDays(env);
    await settleHearings(env);
    await settleReviews(env);
    await stopForBanned(env);
    await sweepHolds(env); // before the storage, which deletes
    await sweepStorage(env);
    await sweepPieces(env);
    await sweepCyphers(env);
    await sweepShared(env);
    await catchUp(env);
    await tellMix(env);
    await sweepQuiet(env);
    await countTitles(env);
    await env.DB.batch([
      sweepYoung(env),
      sweepCodes(env),
      env.DB.prepare('DELETE FROM google_flows WHERE expires_at <= ?').bind(now(env)),
      env.DB.prepare(`DELETE FROM login_failures WHERE at < ?`).bind(now(env) - DAY),
      env.DB.prepare(`DELETE FROM artist_spotlights WHERE ends_at <= ?`).bind(now(env)),
      env.DB.prepare(`DELETE FROM cache WHERE until < ?`).bind(now(env) - DAY),
      env.DB.prepare(`DELETE FROM visits WHERE created_at < ?`).bind(now(env) - RULES.keepVisitsDays * DAY),
      tidyProblems(env),
    ]);
    return true;
  });
}
