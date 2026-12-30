CREATE TABLE enrollment_policy (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  open INTEGER NOT NULL CHECK (open IN (0, 1)),
  generate INTEGER NOT NULL CHECK (generate IN (0, 1)),
  rewards INTEGER NOT NULL CHECK (rewards IN (0, 1)),
  suspended INTEGER NOT NULL CHECK (suspended IN (0, 1)),
  credits INTEGER NOT NULL CHECK (credits >= 0),
  min_days INTEGER NOT NULL CHECK (min_days >= 7),
  min_songs INTEGER NOT NULL CHECK (min_songs >= 1),
  user_cap INTEGER NOT NULL CHECK (user_cap >= credits),
  total_cap INTEGER NOT NULL CHECK (total_cap >= user_cap)
);

CREATE TABLE referral_codes (
  user_id TEXT PRIMARY KEY,
  code TEXT NOT NULL UNIQUE,
  expires_at INTEGER NOT NULL,
  remaining INTEGER NOT NULL CHECK (remaining >= 0)
);

CREATE TABLE referral_signups (
  id TEXT PRIMARY KEY,
  recruit_id TEXT NOT NULL UNIQUE,
  referrer_id TEXT NOT NULL CHECK (referrer_id != recruit_id),
  created_at INTEGER NOT NULL,
  earned INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX referral_signups_referrer ON referral_signups(referrer_id, created_at DESC);
CREATE UNIQUE INDEX referral_ledger_identity ON credit_ledger(ref) WHERE reason = 'referral';
CREATE INDEX referral_ledger_day ON credit_ledger(day) WHERE reason = 'referral';
