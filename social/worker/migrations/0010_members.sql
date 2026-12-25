-- Membership, and credits as prizes.

-- What a credit was a prize for. The same prize never pays twice, however
-- often it is settled, and the number on the account follows by itself.
ALTER TABLE credit_ledger ADD COLUMN ref TEXT;
CREATE UNIQUE INDEX credit_ledger_ref ON credit_ledger(user_id, reason, ref) WHERE ref IS NOT NULL;
CREATE TRIGGER credit_prize AFTER INSERT ON credit_ledger WHEN NEW.ref IS NOT NULL BEGIN
  UPDATE users SET credits = credits + NEW.delta WHERE id = NEW.user_id;
END;

-- What the first places of a contest get, "100,60,30". Nothing: the usual.
ALTER TABLE contests ADD COLUMN credits TEXT NOT NULL DEFAULT '';

-- How someone came to be a member, a line for every time. Until when is
-- users.premium_until, which has been there since the start.
CREATE TABLE memberships (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  how        TEXT NOT NULL,             -- credits | gift | paid | ended
  days       INTEGER NOT NULL,
  by_user    TEXT,                      -- who gave it
  created_at INTEGER NOT NULL,
  ends_at    INTEGER NOT NULL
);
CREATE INDEX memberships_user ON memberships(user_id, created_at);

-- A member's free sends to Hot beyond the one everybody has.
CREATE TABLE member_pushes (
  user_id   TEXT NOT NULL,
  week      TEXT NOT NULL,
  n         INTEGER NOT NULL,           -- the second, the third
  track_id  TEXT NOT NULL,
  starts_at INTEGER NOT NULL,
  ends_at   INTEGER NOT NULL,
  PRIMARY KEY (user_id, week, n)
);
CREATE INDEX member_pushes_live ON member_pushes(ends_at);
