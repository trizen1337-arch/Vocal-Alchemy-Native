-- Barvis helps to write. How often somebody asked him on a day; what was
-- written is kept nowhere.
CREATE TABLE writer_days (
  day     TEXT NOT NULL,
  user_id TEXT NOT NULL,
  n       INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, user_id)
);

-- How deep a song is written, in three numbers and not a word of it: how many
-- vowels its rhymes carry, how much rhymes inside the bars, how long they are.
-- Barvis aims by the deepest songs of a style.
CREATE TABLE writer_depth (
  track_id  TEXT PRIMARY KEY,
  style     TEXT NOT NULL,
  rhyme     REAL NOT NULL,
  inside    REAL NOT NULL,
  syllables REAL NOT NULL
);
CREATE INDEX writer_depth_style ON writer_depth(style, rhyme);

-- What Barvis has taken of Cloudflare's free AI share on a day (ai.js). He stops
-- before it is used up, so that nothing is ever billed.
CREATE TABLE ai_days (
  day    TEXT PRIMARY KEY,
  hears  REAL NOT NULL DEFAULT 0,
  writes REAL NOT NULL DEFAULT 0
);
