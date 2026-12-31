-- Quiet pages: songs for people who have the link, and nobody else (docs/family-pages/HANDOFF.md).
-- In tables of their own, so that no feed, chart, search or profile can ever show one by mistake.
-- Nothing writes here until FAMILY_PAGES is on.
CREATE TABLE quiet_people (                  -- who may have such pages: the owner lets them in by hand
  user_id TEXT PRIMARY KEY,
  at      INTEGER NOT NULL
);
CREATE TABLE quiet_pages (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  name       TEXT NOT NULL,
  look       INTEGER NOT NULL DEFAULT 0,      -- which of the drawn covers
  key        TEXT UNIQUE,                     -- the secret part of the link; null: closed
  status     TEXT NOT NULL DEFAULT 'live',    -- live | hidden | removed
  created_at INTEGER NOT NULL
);
CREATE INDEX quiet_pages_user ON quiet_pages(user_id);
CREATE TABLE quiet_songs (
  id          TEXT PRIMARY KEY,
  page_id     TEXT NOT NULL,
  user_id     TEXT NOT NULL,
  title       TEXT NOT NULL,
  look        INTEGER NOT NULL DEFAULT 0,
  duration_ms INTEGER NOT NULL,
  peaks       TEXT NOT NULL DEFAULT '',
  beat        TEXT NOT NULL DEFAULT '',       -- the name of the library beat it is on
  audio_key   TEXT,
  bytes       INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'uploading', -- uploading | live | hidden | removed
  plays_n     INTEGER NOT NULL DEFAULT 0,     -- a plain count: nothing is kept about who listened
  agreed_at   INTEGER NOT NULL,               -- when the person posting said it is theirs to share
  created_at  INTEGER NOT NULL,
  live_at     INTEGER,
  removed_at  INTEGER
);
CREATE INDEX quiet_songs_page ON quiet_songs(page_id, live_at);
CREATE INDEX quiet_songs_user ON quiet_songs(user_id, created_at);
