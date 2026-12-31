-- How often the sound map of a new song comes out, counted by day, with why not and from which app. No song and nobody
-- is named in it. A new table and nothing else: a Worker from before this runs on it as it did.
CREATE TABLE sound_maps (
  day INTEGER NOT NULL,
  state TEXT NOT NULL,            -- worked, failed or missing
  why TEXT NOT NULL DEFAULT '',   -- a word (listener/map.js)
  app TEXT NOT NULL DEFAULT '',
  platform TEXT NOT NULL DEFAULT '',
  n INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, state, why, app, platform)
) WITHOUT ROWID;
