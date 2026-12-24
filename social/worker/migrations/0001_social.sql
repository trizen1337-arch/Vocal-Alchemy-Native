-- Deivox social backend, all seven stages. D1 (SQLite).
-- Times are milliseconds since 1970 (UTC). Weeks are ISO weeks written "2026-W52".

-- Stage 1: accounts, profiles, follows, tracks, likes, comments, plays.
CREATE TABLE users (
  id            TEXT PRIMARY KEY,
  handle        TEXT NOT NULL UNIQUE COLLATE NOCASE,
  display_name  TEXT NOT NULL DEFAULT '',
  bio           TEXT NOT NULL DEFAULT '',
  role          TEXT NOT NULL DEFAULT 'user',      -- user | admin | reviewer
  banned        INTEGER NOT NULL DEFAULT 0,
  created_at    INTEGER NOT NULL,
  -- Judging: weight multiplies every rating this account gives.
  judge_weight  REAL NOT NULL DEFAULT 1.0,   -- from calibration results
  penalty       REAL NOT NULL DEFAULT 1.0,   -- from judge comments removed after a report
  judgments     INTEGER NOT NULL DEFAULT 0,
  calib_count   INTEGER NOT NULL DEFAULT 0,
  calib_err_avg REAL NOT NULL DEFAULT 0,
  credits       INTEGER NOT NULL DEFAULT 0,
  premium_until INTEGER NOT NULL DEFAULT 0,
  recovery_hash TEXT NOT NULL
);

CREATE TABLE sessions (
  token_hash  TEXT PRIMARY KEY,
  user_id     TEXT NOT NULL REFERENCES users(id),
  created_at  INTEGER NOT NULL,
  last_seen   INTEGER NOT NULL
);
CREATE INDEX sessions_user ON sessions(user_id);

-- While sign-ups are closed (the crew stage), every account needs a code.
CREATE TABLE invites (
  code        TEXT PRIMARY KEY,
  created_by  TEXT,
  uses_left   INTEGER NOT NULL,
  created_at  INTEGER NOT NULL
);

CREATE TABLE follows (
  follower_id TEXT NOT NULL,
  followee_id TEXT NOT NULL,
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (follower_id, followee_id)
);
CREATE INDEX follows_followee ON follows(followee_id);

CREATE TABLE tracks (
  id             TEXT PRIMARY KEY,
  user_id        TEXT NOT NULL REFERENCES users(id),
  title          TEXT NOT NULL,
  description    TEXT NOT NULL DEFAULT '',
  duration_ms    INTEGER NOT NULL,
  status         TEXT NOT NULL DEFAULT 'uploading', -- uploading | live | hidden | removed
  audio_key      TEXT,
  preview_key    TEXT,
  bytes          INTEGER NOT NULL DEFAULT 0,
  created_at     INTEGER NOT NULL,
  live_at        INTEGER,
  -- Stage 3: guaranteed listens, then listens bought with credits.
  judged_count   INTEGER NOT NULL DEFAULT 0,
  guarantee_until INTEGER,
  bonus_listens  INTEGER NOT NULL DEFAULT 0,
  is_calibration INTEGER NOT NULL DEFAULT 0,
  calib_score    REAL,
  -- Stage 5.
  crew_id        TEXT,
  contest_id     TEXT
);
CREATE INDEX tracks_user ON tracks(user_id, created_at);
CREATE INDEX tracks_live ON tracks(status, live_at);

CREATE TABLE likes (
  user_id    TEXT NOT NULL,
  track_id   TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, track_id)
);

CREATE TABLE comments (
  id          TEXT PRIMARY KEY,
  track_id    TEXT NOT NULL,
  user_id     TEXT NOT NULL,          -- kept even for judge comments; never shown to the artist
  body        TEXT NOT NULL,
  anonymous   INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'live', -- live | hidden | removed
  created_at  INTEGER NOT NULL
);
CREATE INDEX comments_track ON comments(track_id, created_at);

CREATE TABLE plays (
  track_id  TEXT NOT NULL,
  user_id   TEXT NOT NULL,
  day       TEXT NOT NULL,            -- one counted play per listener per track per day
  week      TEXT NOT NULL,
  source    TEXT NOT NULL,            -- organic | push | boost | crew
  created_at INTEGER NOT NULL,
  PRIMARY KEY (track_id, user_id, day)
);
CREATE INDEX plays_week ON plays(week, track_id);

-- Stage 2: report, block, review queue.
CREATE TABLE blocks (
  blocker_id TEXT NOT NULL,
  blocked_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (blocker_id, blocked_id)
);
CREATE INDEX blocks_blocked ON blocks(blocked_id);

CREATE TABLE reports (
  id          TEXT PRIMARY KEY,
  reporter_id TEXT NOT NULL,
  target_type TEXT NOT NULL,          -- track | comment | user | message
  target_id   TEXT NOT NULL,
  reason      TEXT NOT NULL,
  note        TEXT NOT NULL DEFAULT '',
  status      TEXT NOT NULL DEFAULT 'open', -- open | upheld | dismissed
  created_at  INTEGER NOT NULL,
  UNIQUE (reporter_id, target_type, target_id)
);
CREATE INDEX reports_open ON reports(status, created_at);

CREATE TABLE mod_actions (
  id         TEXT PRIMARY KEY,
  admin_id   TEXT NOT NULL,
  action     TEXT NOT NULL,
  target_type TEXT NOT NULL,
  target_id  TEXT NOT NULL,
  note       TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);

-- Stage 3: judge sessions.
CREATE TABLE judge_sessions (
  id         TEXT PRIMARY KEY,
  judge_id   TEXT NOT NULL,
  started_at INTEGER NOT NULL,
  last_at    INTEGER NOT NULL,
  skips      INTEGER NOT NULL DEFAULT 0,
  served     INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX judge_sessions_judge ON judge_sessions(judge_id, last_at);

CREATE TABLE assignments (
  id          TEXT PRIMARY KEY,
  session_id  TEXT NOT NULL,
  judge_id    TEXT NOT NULL,
  track_id    TEXT NOT NULL,
  artist_id   TEXT NOT NULL,
  calibration INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL,
  heard_ms    INTEGER NOT NULL DEFAULT 0,
  last_ping_at INTEGER,
  status      TEXT NOT NULL DEFAULT 'open' -- open | rated | skipped | expired
);
CREATE INDEX assignments_pair ON assignments(judge_id, artist_id, created_at);
CREATE INDEX assignments_track ON assignments(track_id, status);

CREATE TABLE judgments (
  id          TEXT PRIMARY KEY,
  assignment_id TEXT NOT NULL UNIQUE,
  judge_id    TEXT NOT NULL,
  track_id    TEXT NOT NULL,
  artist_id   TEXT NOT NULL,
  score       INTEGER NOT NULL,       -- 1..10
  weight      REAL NOT NULL,
  calibration INTEGER NOT NULL DEFAULT 0,
  comment_id  TEXT,
  week        TEXT NOT NULL,
  created_at  INTEGER NOT NULL
);
CREATE INDEX judgments_track ON judgments(track_id);
CREATE INDEX judgments_judge ON judgments(judge_id, created_at);
CREATE INDEX judgments_week ON judgments(week, track_id);

CREATE TABLE credit_ledger (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  delta      INTEGER NOT NULL,
  reason     TEXT NOT NULL,
  day        TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX credit_ledger_user ON credit_ledger(user_id, day);

-- Stage 4: the free weekly push.
CREATE TABLE pushes (
  user_id   TEXT NOT NULL,
  week      TEXT NOT NULL,
  track_id  TEXT NOT NULL,
  starts_at INTEGER NOT NULL,
  ends_at   INTEGER NOT NULL,
  PRIMARY KEY (user_id, week)
);
CREATE INDEX pushes_live ON pushes(ends_at);

-- Stage 5: crews and contests.
CREATE TABLE crews (
  id          TEXT PRIMARY KEY,
  name        TEXT NOT NULL,
  slug        TEXT NOT NULL UNIQUE COLLATE NOCASE,
  owner_id    TEXT NOT NULL,
  invite_code TEXT NOT NULL UNIQUE,
  created_at  INTEGER NOT NULL
);
CREATE TABLE crew_members (
  crew_id   TEXT NOT NULL,
  user_id   TEXT NOT NULL,
  role      TEXT NOT NULL DEFAULT 'member', -- owner | member
  joined_at INTEGER NOT NULL,
  PRIMARY KEY (crew_id, user_id)
);
CREATE INDEX crew_members_user ON crew_members(user_id);
CREATE TABLE crew_pushes (
  crew_id   TEXT NOT NULL,
  week      TEXT NOT NULL,
  track_id  TEXT NOT NULL,
  by_user   TEXT NOT NULL,
  starts_at INTEGER NOT NULL,
  ends_at   INTEGER NOT NULL,
  PRIMARY KEY (crew_id, week)
);

CREATE TABLE contests (
  id          TEXT PRIMARY KEY,
  title       TEXT NOT NULL,
  rules       TEXT NOT NULL DEFAULT '',
  prize       TEXT NOT NULL DEFAULT '',
  beat_key    TEXT NOT NULL,
  beat_cleared INTEGER NOT NULL DEFAULT 0, -- only beats the producer cleared
  starts_at   INTEGER NOT NULL,
  ends_at     INTEGER NOT NULL,
  created_by  TEXT NOT NULL,
  created_at  INTEGER NOT NULL
);

-- Stage 6: collab handoff and direct messages.
CREATE TABLE collabs (
  id         TEXT PRIMARY KEY,
  title      TEXT NOT NULL,
  owner_id   TEXT NOT NULL,
  partner_id TEXT NOT NULL,
  turn_id    TEXT NOT NULL,          -- whose turn it is to add files
  turn_no    INTEGER NOT NULL DEFAULT 1,
  status     TEXT NOT NULL DEFAULT 'open', -- open | done
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX collabs_owner ON collabs(owner_id);
CREATE INDEX collabs_partner ON collabs(partner_id);
CREATE TABLE collab_files (
  id         TEXT PRIMARY KEY,
  collab_id  TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  kind       TEXT NOT NULL,          -- beat | stem | take
  name       TEXT NOT NULL,
  key        TEXT NOT NULL,
  bytes      INTEGER NOT NULL,
  turn       INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX collab_files_collab ON collab_files(collab_id, created_at);

CREATE TABLE messages (
  id         TEXT PRIMARY KEY,
  from_id    TEXT NOT NULL,
  to_id      TEXT NOT NULL,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'live',
  created_at INTEGER NOT NULL,
  read_at    INTEGER
);
CREATE INDEX messages_pair ON messages(from_id, to_id, created_at);
CREATE INDEX messages_to ON messages(to_id, created_at);

-- Stage 7: money. Nothing here is reachable while PAYMENTS_ENABLED is off.
CREATE TABLE purchases (
  id             TEXT PRIMARY KEY,
  user_id        TEXT NOT NULL,
  product_id     TEXT NOT NULL,
  purchase_token TEXT NOT NULL UNIQUE,
  track_id       TEXT,
  state          TEXT NOT NULL,        -- verified | consumed | refunded
  created_at     INTEGER NOT NULL
);
CREATE TABLE boosts (
  id          TEXT PRIMARY KEY,
  user_id     TEXT NOT NULL,
  track_id    TEXT NOT NULL,
  purchase_id TEXT NOT NULL,
  starts_at   INTEGER NOT NULL,
  ends_at     INTEGER NOT NULL
);
CREATE INDEX boosts_live ON boosts(ends_at);
CREATE TABLE reviews (
  id          TEXT PRIMARY KEY,
  track_id    TEXT NOT NULL,
  user_id     TEXT NOT NULL,
  purchase_id TEXT NOT NULL,
  reviewer_id TEXT,
  body        TEXT,
  status      TEXT NOT NULL DEFAULT 'waiting', -- waiting | delivered | refunded
  due_at      INTEGER NOT NULL,
  created_at  INTEGER NOT NULL,
  delivered_at INTEGER
);
CREATE INDEX reviews_reviewer ON reviews(reviewer_id, status);
