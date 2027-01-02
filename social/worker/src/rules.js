// Every fairness and anti-gaming number from the social plan, in one place,
// so they can be tuned once real people use it.

export const RULES = {
  // Stage 1
  freeStorageBytes: 1024 ** 3,        // 1 GB
  premiumStorageBytes: 5 * 1024 ** 3, // 5 GB
  maxUploadBytes: 25 * 1024 ** 2,     // a 4-minute song at Opus 128 kbps is ~3.8 MB
  maxPreviewBytes: 2 * 1024 ** 2,
  statsMs: 60_000,                    // how old an artist's own statistics may be
  placesFrom: 5,                      // listeners in a month before it shows where they are
  keepVisitsDays: 400,
  replay: { gapMs: 5_000, perDay: 200 }, // one song by one listener: a listen takes this long, and a day has an end
  latePlayMs: 3 * 86400_000,          // how long after a listen a phone may still tell of it
  uploadsPerDay: 15,                  // songs that went up; tries that came to nothing are free
  draftsPerDay: 150,                  // and these are the tries
  maxPieceBytes: 2 * 1024 ** 2,       // of a song that comes in pieces
  maxTrackMs: 15 * 60_000,
  // R2's free tier is 10 GB. Uploads stop for everyone past this, so the bill stays $0.
  siteStorageBytes: 9 * 1000 ** 3,
  cypher: {
    spots: 10, bars: [4, 8, 12, 16, 24, 32], openPerHost: 3, spotsHeld: 5, invites: 20,
    holdHours: 48,                    // a spot without a verse
    openDays: 14, lateDays: 30,       // how long people can join, and the host may still finish it after
    keepDays: 14,                     // the verses, after the song is out
    aroundBars: 6,                    // sent with a verse: the lead-in and its tail
    longestMs: 13 * 60_000, verseBytes: 6 * 1024 ** 2,
  },
  shared: {
    people: 10, openPerHost: 8, invites: 20, needs: 6,
    awayMs: 10 * 60_000,              // in the studio and not heard of for this long: the next one may go in
    projectBytes: 3 * 1024 ** 2, fileBytes: 24 * 1024 ** 2, files: 300,
    songBytes: 160 * 1024 ** 2,       // all the recordings of one song
    keepVersions: 8, wordsMax: 4000, wordsWaiting: 5,
    keepDays: 30,                     // its files, after it is published or called off
  },
  heldUploadMs: 3600_000,             // an upload not finished by then was cut off
  keepRemovedDays: 30,                // files of songs a moderator took down, in case it was a mistake
  keepCollabDays: 30,                 // files of a collab after it is marked done

  maxPictureBytes: 700 * 1024,        // the app sends 1080 px JPEGs of 100-300 KB
  pictureKeptSeconds: 3600,           // how long a phone or browser shows a picture without asking whether it is still up
  maxBeatBytes: 30 * 1024 ** 2,
  lyricsMax: 6000,
  tagsPerTrack: 10,
  featsPerTrack: 9,                   // ten artists on a song, the poster included
  tagsAsked: 30,                      // people asked onto songs who haven't answered, per poster
  tagsPerDay: 30,
  tagAgainDays: 30,                   // before somebody who said no can be asked onto the same song again
  commentsPerMinute: 12,
  rookieDays: 30,
  // Titles (titling.js)
  titles: {
    wornMost: 3,
    judges: 3,                        // who have to have marked a song before its marks count for one
    stayedDays: 14,                   // somebody you brought was still here after this long
    everyHours: 20, atOnce: 12,       // the daily pass, a few people at a time
  },
  playMilestones: [10, 50, 100, 250, 500, 1000, 2500, 5000, 10_000, 25_000, 50_000, 100_000, 250_000, 500_000, 1_000_000],

  // Sign-in
  loginFailuresAllowed: 8,            // per address and handle, or per verified session or account
  loginWindowMs: 15 * 60_000,         // ... in 15 minutes
  addressFailuresAllowed: 40,         // per endpoint category and source, across handles
  resetCodeMs: 24 * 3600_000,         // an admin's reset code lasts a day
  sessionIdleDays: 90,                // a phone not used this long is signed out ...
  sessionMaxDays: 365,                // ... and every phone signs in again once a year
  confirmMs: 10 * 60_000,             // how long a typed password covers risky changes
  invitesOpen: 5,                     // unused invites one person can have out
  inviteDays: 30,

  // Stage 2
  autoHideReports: 3,                 // distinct reporters before content hides for review
  removedCommentWeightFactor: 0.8,
  // Quiet pages (quiet.js)
  quiet: { families: 25, pages: 3, songs: 30, perDay: 5 },
  // The safety desk (safety.js)
  safety: {
    accountDays: 7,                   // an account this old hides something with one report
    misuses: 2,                       // ... unless this many were found to be misuse
    perDay: 10,                       // ... or it reported more than this in a day
    aroundDays: 30,                   // of a conversation, kept with a reported message
    keepDays: 365,                    // after the report was filed, as the law asks
  },

  // Problem reports
  problemMax: 2000,
  problemDetailsMax: 12_000,
  problemsPerDay: 10,                 // from one account or address
  problemsFromStrangers: 300,         // open ones from people who aren't signed in, all together
  keepDoneProblemsDays: 30,
  keepProblemsDays: 180,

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
  // A rating pays for what is written, not for being there (critique.js, ranks.js).
  judgeRank: {
    over: 50,                         // the last so many ratings make the rank
    compare: 60,                      // and a comment is held against the last so many
    newUntil: 10,                     // ratings before there is a rank to show
    tough: 5,                         // feedback with a rating up to this is tough
    words: 0.55, ear: 0.2, marks: 0.25,
    names: [['golden', 82], ['sharp', 71], ['good', 60], ['fair', 40], ['shaky', 0]],
  },
  creditPerHelpful: 1,                // when the artist marks a judge's words as helpful
  helpfulPerDay: 10,

  // Stage 4
  pushHours: 24,
  hotWindowDays: 14,
  // How Hot moves. A rating counts for half of what it says once judges worth
  // [sureAt] have given it, and for all of it after many. A song cools to a third in a day and to a tenth in three;
  // songs that stand close to each other take turns; what somebody has heard
  // makes room for what they haven't; and a new song has one of the fresh
  // places for its first day, or until enough judges have heard it.
  hot: { sureAt: 1, coolHours: 24, coolPower: 1.6, turnHours: 3, turnBy: 0.4, heardDays: 7, heardFactor: 0.3, newHours: 24, newJudged: 5 },
  boostEvery: 5,                      // at most 1 in 5 Hot feed slots is a boost slot
  pushEvery: 4,                       // every 4th organic slot is a fresh (pushed) slot
  sendsPerWeek: 1,                    // free days in Hot, for everyone
  creditPushCost: 20,                 // a day in Hot for credits earned by judging
  creditPushesPerWeek: 5,
  // Other people's songs: one artist gets so many sends a week from others, so
  // that nobody fills Hot with second accounts.
  sentByOthersPerWeek: 3,
  hotCacheMs: 2 * 60_000,
  chartCacheMs: 10 * 60_000,
  settleEveryMs: 3 * 60_000,          // how often results that fell due are looked for

  // Battles
  battleAnswerHours: 72,              // someone called out by name
  battleOpenDays: 14,                 // a call open to anyone
  battleVoteHours: 48,
  battleHearFraction: 0.5,            // of each verse, before a vote counts ...
  battleHearCapMs: 40_000,            // ... or this much, whichever is less
  battleCrewFactor: 0.5,              // a vote from the crew of one side only
  battleCrownVotes: 3,                // fewer votes than this and a win pays no crowns
  battlesOpenPerUser: 3,
  // Credits for what crowns are for, and for taking part.
  prizes: { battle: 5, battlesPerDay: 3, contest: [100, 60, 30], contestEntry: 5, chart: [30, 20, 10], beatday: [15, 10, 5], clash: 5, beatUsed: 2 },
  crowns: { battle: 3, contest: [10, 6, 3], chart: [5, 3, 2], beatday: [3, 2, 1], clash: [5] },

  // Beats
  beatsPerDay: 10,
  beatRestDays: 21,                   // before the same beat is beat of the day again

  // Stage 6
  maxCollabFileBytes: 50 * 1024 ** 2,
  messageMax: 2000,
  messagesPerMinute: 30,
  requestsPerDay: 10,                 // first messages to people you aren't connected to
  // Who could fit on a song (fits.js).
  fits: { people: 3, aroundDays: 45, afterNoDays: 30, judged: 4, liked: 7.5, newerSongs: 5 },
  collabsAsked: 5,                    // collab invites waiting for a yes

  // Chat rooms
  publicRoomsPerUser: 2,              // admins have no limit
  privateRoomsPerUser: 20,
  privateRoomMax: 100,
  roomMessagesPerMinute: 20,
  onlineMs: 6 * 60_000,               // seen this recently counts as online

  // Career: credits paid once for each first, and a little for coming back.
  career: { picture: 2, follow3: 1, judge: 1, song: 3, crew: 2, battle: 3, beat: 2, contest: 3, tenListens: 3, friend: 5 },
  checkin: [1, 1, 1, 2, 2, 2, 5],     // day 1..7 of a streak, then around again
  weekly: { judge: 5, song: 1, vote: 1, comment: 3 },
  weeklyCredits: 10,

  // Membership. Never anything that decides how a song does.
  member: {
    sendsPerWeek: 3, uploadsPerDay: 30, checkinTimes: 2,
    weekCost: 120, weekDays: 7,       // for credits, for whoever would rather earn it
    monthCost: 400, monthDays: 30,
    aheadDays: 60,                    // and not further ahead than this
  },

  // The shop on the website. The least that is left after the payment fee
  // decides the smallest pack: of $0.99 about $0.66 arrives, of $1.99 about $1.63.
  shop: {
    memberCents: 399,                 // a month
    packs: [{ id: 'credits_60', credits: 60, cents: 99 }, { id: 'credits_200', credits: 200, cents: 199 }, { id: 'credits_550', credits: 550, cents: 499 }, { id: 'credits_1200', credits: 1200, cents: 999 }],
    graceDays: 3,                     // while a card that didn't go through is tried again
    triesPerHour: 10,
  },
  giftMax: 5000,                      // credits the owner can give in one go

  // A judge session: so many judges by then, or credits back for the missing ones.
  hearing: {
    sizes: [{ judges: 10, each: 10 }, { judges: 25, each: 9 }, { judges: 50, each: 8 }],
    hours: 72,
    activeDays: 14,                   // who judged this lately counts as around
  },

  // A review by a person of the team (teamreviews.js). As many credits as the $1.99 pack has.
  teamReview: {
    credits: 200,
    hours: 72,                        // done by then, or the credits go back
    finishHours: 2,                   // more, for one that somebody is writing right then
    holdHours: 24,                    // with whoever took it, without a sign of life
    openMost: 12,                     // in the line at once: more than the team can hear isn't sold
    hear: 0.95,                       // of the song, before there is a page to write on
    wordsLeast: 6, endLeast: 5, wordsMax: 600, momentsMax: 12,
    alike: 0.5,                       // to what the same person wrote about another song
  },
  // Membership for somebody else, for credits or by card on the website.
  gift: { aheadDays: 180, perDay: 10 },

  // Cloudflare's AI models (ai.js). The account has 10,000 neurons a day for
  // nothing; past that it would be billed, so everything stops before that.
  ai: {
    stop: 9000,                       // of the 10,000: our own count can be a little off
    writes: 5000,                     // at most this much of it for writing, so that songs still get heard
    freeWrites: 2500,                 // and this much for people without a membership, so that members find some left
    paid: 0,                          // what members may write past all that. Every 1,000 are 1.1 cents on the bill, so it stays 0 until the owner says so
    song: 350,                        // what hearing one song can take
    bars: 170,                        // what one tap for bars can take
  },

  // Barvis listens (barvis.js), inside the same free share: a song takes 200
  // to 340 of the 10,000 neurons a day.
  barvis: {
    perDay: 40,                       // songs a day for everyone together; the rest wait for tomorrow
    memberPerDay: 10, memberFullPerWeek: 3, freeSongs: 1,    // members on every song, everybody else on their first
    tries: 3, againMs: 2 * 60_000, lostMs: 10 * 60_000,
    listenMs: 8 * 60_000,             // longer songs are read and measured, not listened to for words
    tagsEach: 4, goesBy: 2,           // of each kind on a song, and how many of them, the first ones, Barvis holds it against
    offerFrom: 3,                     // a tag this many artists have used is offered to everyone
    goalMax: 200,
    learnFrom: 5,                     // artists of a style who say it's no mistake, and more than half of those it was said to
    judgesFrom: 10,                   // judges before the team sees how a style's judges see it
    full: { credits: 60, cents: 99 }, // the full read; members have included reviews every seven days
  },

  radio: { picksMax: 100, size: 40, ahead: 20, cacheMs: 5 * 60_000,
    chartEach: 2,                     // songs of one artist among what the chart adds to the line
    newShare: 0.25,                   // of what the picks leave open: songs that still wait for their first listeners
    station: 12,                      // songs a station hands out at a time
    stationFrom: 4 },                 // songs a genre or a mood needs before it has a station

  // What a song is (music/profile.js) and what goes with what (music/dmie.js).
  // No model is asked for any of this: it is arithmetic on what is known already.
  music: {
    catchUp: 25,                      // songs from before that get their profile each time the house is kept
    historyMost: 40,                  // changes kept for a song
    changesPerDay: 8,                 // how often an artist may change a song's details in a day
    saysFrom: 3, saysPerDay: 60,      // listeners who agree before it counts, and how much one of them may say in a day
    pool: 1600, poolEach: 12, poolMs: 10 * 60_000, // songs looked at when something is suggested, at most this many of one artist
    quietPlays: 40, quietFollowers: 500, // a song that not many have heard, by an artist not many follow
    seats: 'MMFMBMFMWM',              // what each ten suggestions are: Match, Fresh ears wanted, a Bridge to another sound, a Wild card
    yours: 'MMFMBAFMWA',              // the same on one's own station: after each surprise something they know (A), see docs/listener-radio/RESEARCH.md
    worn: 12,                         // heard this often lately, a song they know has a rest
    jump: 0.07,                       // what a leap in energy from one song to the next costs, for each step beyond the first
    mix: 24, mixSeats: 'MFMBAMFMWA', mixRestDays: 30, newDays: 21, // the mix that is new every week, and how long a song counts as new
    apart: 5, perArtist: 2,           // songs between two of the same artist, and how many of theirs in one go
    restDays: 3,                      // a song heard lately waits, unless there is nothing else
    tasteDays: 120, tasteMost: 48, tasteMs: 6 * 60 * 60_000, wantsMost: 60, tellEach: 100,
  },

  crewMax: 50,
  crewsOwned: 3,

  playlistsPerUser: 30,
  playlistMax: 200,
};

/** One-tap reactions. The app has the words and pictures for each. */
export const REACTIONS = ['fire', 'dope', 'bars', 'goat', 'smooth', 'cold'];

export const GENRES = ['boom-bap', 'trap', 'drill', 'melodic', 'lo-fi', 'conscious', 'storytelling', 'freestyle', 'gospel', 'r-and-b', 'rock', 'electronic', 'other'];
