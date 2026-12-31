-- Ages (docs/age-access/HANDOFF.md). Nothing writes here until AGE_SIGNAL, YOUNG_ACCOUNTS or KIDS_SHELF is on.

-- Which sign-in the phone's store said it on, so that only that one can say it is grown up after all.
ALTER TABLE account_age_signals ADD COLUMN session_id TEXT;

-- An account of somebody under 18, the grown-up who looks after it, and what that grown-up allows.
CREATE TABLE young_people (
  user_id    TEXT PRIMARY KEY,
  code_hash  TEXT,                             -- for the grown-up to type in; works once and not for long
  code_until INTEGER NOT NULL DEFAULT 0,
  parent_id  TEXT,
  agreed_at  INTEGER,                          -- when that grown-up said yes, and to which words
  words      TEXT NOT NULL DEFAULT '',
  checked_by TEXT,                             -- the owner, who has to be sure of it before anything opens
  checked_at INTEGER,
  may_post   INTEGER NOT NULL DEFAULT 0 CHECK (may_post IN (0, 1))
);
CREATE INDEX young_people_parent ON young_people(parent_id);
CREATE INDEX young_people_code ON young_people(code_hash);
-- Songs they kept. Nobody else sees these: not the artist, not in any count.
CREATE TABLE young_saves (
  user_id  TEXT NOT NULL,
  track_id TEXT NOT NULL,
  at       INTEGER NOT NULL,
  PRIMARY KEY (user_id, track_id)
);
-- Songs somebody on the team heard to the end and found right for children. Heard without an account.
CREATE TABLE shelf (
  track_id TEXT PRIMARY KEY,
  title    TEXT NOT NULL,                      -- as it was when it was heard; a new title doesn't come along
  artist   TEXT NOT NULL,
  by_id    TEXT NOT NULL,
  added_at INTEGER NOT NULL
);
