-- Barvis listens (src/barvis.js): automatic feedback on a song, for its artist
-- and whoever is on it. It counts for no chart, score, credit or rank, so
-- nothing here touches any of those.

-- What kind of song it is, in the artist's own words: up to two of each, as JSON lists. [genre] stays, as the first of the sounds.
ALTER TABLE tracks ADD COLUMN sound_tags TEXT NOT NULL DEFAULT '';
ALTER TABLE tracks ADD COLUMN writing_tags TEXT NOT NULL DEFAULT '';
ALTER TABLE tracks ADD COLUMN going_for TEXT NOT NULL DEFAULT '';   -- "What were you going for?", for Barvis alone
ALTER TABLE tracks ADD COLUMN facts TEXT NOT NULL DEFAULT '';       -- what the device measured of the sound
ALTER TABLE tracks ADD COLUMN meant TEXT NOT NULL DEFAULT '';       -- what the artist said is on purpose, for when he listens again
ALTER TABLE tracks ADD COLUMN barvis_off INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN barvis_off INTEGER NOT NULL DEFAULT 0;

CREATE TABLE barvis_notes (
  id         TEXT PRIMARY KEY,
  track_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,                    -- whose song it is
  kind       TEXT NOT NULL,                    -- short | full
  why        TEXT NOT NULL,                    -- first | member | again | free | credits | back (posted before he came)
  state      TEXT NOT NULL DEFAULT 'waiting',  -- waiting | busy | done | failed | old | gone
  tries      INTEGER NOT NULL DEFAULT 0,
  cost       INTEGER NOT NULL DEFAULT 0,       -- credits paid for it
  result     TEXT NOT NULL DEFAULT '',
  heard      TEXT NOT NULL DEFAULT '',         -- the words he made out, so that listening again needn't start over
  says       TEXT NOT NULL DEFAULT '',         -- what the artist says to it: {useful, purpose: [points]}
  created_at INTEGER NOT NULL,
  due_at     INTEGER NOT NULL,                 -- not before then; for a busy one, when it is taken for lost
  started_at INTEGER,
  done_at    INTEGER
);
-- One at a time for each song and kind, whoever asks twice.
CREATE UNIQUE INDEX barvis_open ON barvis_notes(track_id, kind) WHERE state IN ('waiting', 'busy');
CREATE INDEX barvis_due ON barvis_notes(state, due_at);
CREATE INDEX barvis_user ON barvis_notes(user_id, created_at);
CREATE INDEX barvis_track ON barvis_notes(track_id, created_at);
CREATE INDEX barvis_started ON barvis_notes(started_at);

-- How the people who love a style take things. Asked once, then kept; the artists soften it and the team has the last word.
CREATE TABLE styles (
  key        TEXT PRIMARY KEY,
  name       TEXT NOT NULL,
  kind       TEXT NOT NULL,                    -- sound | writing
  answer     TEXT NOT NULL,
  by_model   TEXT NOT NULL,
  changed_by TEXT,                             -- 'artists', or who of the team
  updated_at INTEGER NOT NULL
);

-- To whom something was named as a mistake in a style, and whether they agree. Once for each artist, however many songs.
CREATE TABLE style_says (
  key        TEXT NOT NULL,
  trait      TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  says       TEXT NOT NULL,                    -- told | purpose | no
  created_at INTEGER NOT NULL,
  PRIMARY KEY (key, trait, user_id)
);
