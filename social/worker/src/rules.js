// Every fairness and anti-gaming number from the social plan, in one place,
// so they can be tuned once real people use it.

export const RULES = {
  // Stage 1
  freeStorageBytes: 1024 ** 3,        // 1 GB
  premiumStorageBytes: 5 * 1024 ** 3, // 5 GB
  maxUploadBytes: 25 * 1024 ** 2,     // a 4-minute song at Opus 128 kbps is ~3.8 MB
  maxPreviewBytes: 2 * 1024 ** 2,
  uploadsPerDay: 10,
  maxTrackMs: 15 * 60_000,
  // R2's free tier is 10 GB. Uploads stop for everyone past this, so the bill stays $0.
  siteStorageBytes: 9 * 1024 ** 3,

  // Sign-in
  loginFailuresAllowed: 8,            // per handle ...
  loginWindowMs: 15 * 60_000,         // ... in 15 minutes
  resetCodeMs: 24 * 3600_000,         // an admin's reset code lasts a day

  // Stage 2
  autoHideReports: 3,                 // distinct reporters before content hides for review
  removedCommentWeightFactor: 0.8,

  // Stage 3: judge sessions
  guaranteedListens: 10,
  guaranteeHours: 72,
  creditPerJudgment: 1,
  dailyCreditCap: 30,
  pairCooldownDays: 30,               // same judge never gets the same artist twice in 30 days
  listenFraction: 0.6,                // 60% of the track ...
  listenCapMs: 90_000,                // ... or 90 seconds, whichever comes first
  pingSlackMs: 5_000,                 // heard time can't run ahead of the wall clock
  skipsPerSession: 3,
  sessionIdleMs: 30 * 60_000,
  calibrationEvery: 20,               // about 1 in 20 tracks served is a calibration track
  newAccountDays: 7,
  newAccountJudgments: 20,
  newAccountFactor: 0.25,
  pairDiscountFactor: 0.25,
  pairHighScore: 8,                   // a "high" rating, for the pair discount
  pairHighCount: 2,                   // high ratings each way before the discount kicks in
  pairWindowDays: 90,
  flatScoresWindow: 15,               // last N ratings checked for "rates everything the same"
  flatScoresFactor: 0.5,
  minJudgeWeight: 0.1,

  // Stage 4
  pushHours: 24,
  hotWindowDays: 14,
  boostEvery: 5,                      // at most 1 in 5 Hot feed slots is a boost slot
  pushEvery: 4,                       // every 4th organic slot is a fresh (pushed) slot

  // Stage 6
  maxCollabFileBytes: 50 * 1024 ** 2,
  messageMax: 2000,

  // Chat rooms
  publicRoomsPerUser: 2,              // admins have no limit
  privateRoomsPerUser: 20,
  privateRoomMax: 100,
  roomMessagesPerMinute: 20,

  // Stage 7
  boostHours: { boost_24h: 24, boost_72h: 72, boost_7d: 168 },
  reviewDays: 7,
};

export const PRODUCTS = {
  premium_monthly: { kind: 'subscription' },
  boost_24h: { kind: 'boost' },
  boost_72h: { kind: 'boost' },
  boost_7d: { kind: 'boost' },
  pro_review: { kind: 'review' },
};
