-- The safety desk (docs/audit/CHILD-SAFETY-DESIGN.md). Nothing writes here until SAFETY_DESK is on.
CREATE TABLE holds (
  id           TEXT PRIMARY KEY,
  opened_at    INTEGER NOT NULL,
  person_id    TEXT NOT NULL,                 -- a number only; the account may be gone
  handle       TEXT NOT NULL DEFAULT '',      -- as it was, for the report
  joined_at    INTEGER,
  target_type  TEXT NOT NULL,
  target_id    TEXT NOT NULL,
  state        TEXT NOT NULL DEFAULT 'open',  -- open | reported | released | ended
  hid          INTEGER NOT NULL DEFAULT 0,    -- whether opening it hid the thing
  was          TEXT NOT NULL DEFAULT '{}',    -- how it stood, to put it back
  copied_at    INTEGER,                       -- when all of it was locked away
  misuse       INTEGER NOT NULL DEFAULT 0,    -- released, and reported in bad faith
  report_no    TEXT,                          -- the CyberTipline's number
  reported_at  INTEGER,
  keep_until   INTEGER,
  decided_at   INTEGER
);
CREATE UNIQUE INDEX holds_open ON holds(target_type, target_id) WHERE state = 'open';
CREATE INDEX holds_target ON holds(target_type, target_id);
CREATE INDEX holds_person ON holds(person_id);
CREATE TABLE hold_items (
  hold_id TEXT NOT NULL,
  key     TEXT PRIMARY KEY,                   -- in the bucket of its own
  kind    TEXT NOT NULL,                      -- text | audio | preview | cover | avatar | banner
  type    TEXT NOT NULL,
  sha256  TEXT NOT NULL,                      -- of what is inside, before it was locked
  bytes   INTEGER NOT NULL,
  lock    TEXT NOT NULL                       -- which of the owner's keys opens it
);
CREATE INDEX hold_items_hold ON hold_items(hold_id);
-- Only ever added to: nothing in the server changes or deletes a line.
CREATE TABLE hold_log (
  at      INTEGER NOT NULL,
  hold_id TEXT NOT NULL,
  by_id   TEXT NOT NULL,                      -- 'deivox' for what happens by itself
  did     TEXT NOT NULL                       -- held | copied | opened | looked | reported | kept | released | ended
);
CREATE INDEX hold_log_hold ON hold_log(hold_id, at);
CREATE TRIGGER hold_log_stays BEFORE UPDATE ON hold_log BEGIN SELECT RAISE(ABORT, 'the log stays'); END;
CREATE TRIGGER hold_log_whole BEFORE DELETE ON hold_log BEGIN SELECT RAISE(ABORT, 'the log stays'); END;
