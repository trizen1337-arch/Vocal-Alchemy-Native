-- Songs made together (src/shared.js): one song of the studio on the server, one person in the studio at a time,
-- and words that wait for whoever is in there to save. A cypher is the other kind of collab and has its own tables.
CREATE TABLE shared_songs (
  id         TEXT PRIMARY KEY,
  host_id    TEXT NOT NULL,             -- who started it, and the only one who can publish it
  title      TEXT NOT NULL,
  status     TEXT NOT NULL,             -- open | posted | ended | removed
  anyone     INTEGER NOT NULL DEFAULT 0,-- 1: listed, and anybody may ask to join
  needs      TEXT NOT NULL DEFAULT '[]',-- what is still looked for: [{what, by}]
  version    INTEGER NOT NULL DEFAULT 0,
  bpm        REAL NOT NULL DEFAULT 0,
  ms         INTEGER NOT NULL DEFAULT 0,
  lyrics     TEXT NOT NULL DEFAULT '',  -- as the last version has them, for reading without the studio
  parts      TEXT NOT NULL DEFAULT '[]',-- its tracks: [{uid, name, by, from, to}]
  mix_key    TEXT,                      -- how it sounds so far
  mix_of     INTEGER NOT NULL DEFAULT 0,
  mix_ms     INTEGER NOT NULL DEFAULT 0,
  in_id      TEXT,                      -- who is in the studio with it
  in_token   TEXT,                      -- on which device
  in_since   INTEGER,
  in_seen    INTEGER,
  track_id   TEXT,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX shared_open ON shared_songs(status, anyone, updated_at);
CREATE INDEX shared_host ON shared_songs(host_id, updated_at);

CREATE TABLE shared_people (
  song_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  state      TEXT NOT NULL,             -- asked | wants | in | no | left | out
  what       TEXT NOT NULL DEFAULT '',  -- what they want to do on it
  did        INTEGER NOT NULL DEFAULT 0,-- something in the song is theirs
  seen       INTEGER NOT NULL DEFAULT 0,-- the version they had open last
  created_at INTEGER NOT NULL,
  PRIMARY KEY (song_id, user_id)
);
CREATE INDEX shared_people_user ON shared_people(user_id, state);

CREATE TABLE shared_versions (
  song_id     TEXT NOT NULL,
  n           INTEGER NOT NULL,
  user_id     TEXT NOT NULL,
  project_key TEXT NOT NULL,
  files       TEXT NOT NULL,            -- the recordings it needs, by name
  about       TEXT NOT NULL DEFAULT '', -- 'back': an older one brought back
  parts       TEXT NOT NULL DEFAULT '[]',
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (song_id, n)
);
CREATE TABLE shared_files (
  song_id    TEXT NOT NULL,
  name       TEXT NOT NULL,             -- the recording's own, which never means another sound
  user_id    TEXT NOT NULL,
  key        TEXT NOT NULL,
  bytes      INTEGER NOT NULL,
  frames     INTEGER NOT NULL,
  channels   INTEGER NOT NULL,
  gain       REAL NOT NULL,             -- it was turned up by this to be sent
  created_at INTEGER NOT NULL,
  PRIMARY KEY (song_id, name)
);
CREATE TABLE shared_words (
  id         TEXT PRIMARY KEY,
  song_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  heading    TEXT NOT NULL,
  body       TEXT NOT NULL,
  state      TEXT NOT NULL,             -- waiting | in
  version    INTEGER,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX shared_words_song ON shared_words(song_id, state, updated_at);

ALTER TABLE tracks ADD COLUMN shared_id TEXT;
