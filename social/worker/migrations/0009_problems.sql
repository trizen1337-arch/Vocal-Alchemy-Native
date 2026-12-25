-- What testers need: a way to say that something went wrong, and to hear of a
-- newer version.

CREATE TABLE problems (
  id         TEXT PRIMARY KEY,          -- made by the app, so sending it twice is once
  user_id    TEXT,                      -- nobody, when they weren't signed in
  source     TEXT NOT NULL,             -- who sent it, for the limit: an account, or an address scrambled anew every day
  kind       TEXT NOT NULL,             -- crash | told
  what       TEXT NOT NULL DEFAULT '',  -- in their own words
  details    TEXT NOT NULL DEFAULT '',  -- what the app noted; they saw it before it was sent
  app        TEXT NOT NULL DEFAULT '',  -- "0.1.0-alpha.23 (23)"
  phone      TEXT NOT NULL DEFAULT '',  -- "samsung SM-S911U, Android 16"
  created_at INTEGER NOT NULL,
  done_at    INTEGER
);
CREATE INDEX problems_open ON problems(created_at) WHERE done_at IS NULL;
CREATE INDEX problems_source ON problems(source, created_at);

-- The versions people were told of; the highest code is the newest.
CREATE TABLE releases (
  code       INTEGER PRIMARY KEY,       -- Android's versionCode
  name       TEXT NOT NULL,
  notes      TEXT NOT NULL DEFAULT '',
  url        TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
