-- Cyphers (src/cyphers.js): one stretch of a beat, a verse from everyone, one song. The beat goes round, so every
-- verse is made over the same bars and their order is open until the host puts them together.
CREATE TABLE cyphers (
  id         TEXT PRIMARY KEY,
  host_id    TEXT NOT NULL,
  title      TEXT NOT NULL,
  status     TEXT NOT NULL,              -- draft (its own beat isn't here yet) | open | posted | ended | removed
  beat_id    TEXT,                       -- from the library, or
  beat_key   TEXT,                       -- a file of the host's own
  beat_title TEXT NOT NULL DEFAULT '',
  bpm        REAL NOT NULL,
  intro_bars INTEGER NOT NULL,           -- of the beat, before the stretch everyone raps on
  bars       INTEGER NOT NULL,           -- a verse each
  spots      INTEGER NOT NULL,
  anyone     INTEGER NOT NULL DEFAULT 1, -- 0: only who was asked
  track_id   TEXT,                       -- the song it became
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  closes_at  INTEGER NOT NULL
);
CREATE INDEX cyphers_open ON cyphers(status, anyone, created_at);
CREATE INDEX cyphers_host ON cyphers(host_id, updated_at);

CREATE TABLE cypher_spots (
  cypher_id  TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  state      TEXT NOT NULL,              -- asked | in | sent | no | left | out (the host's word)
  place      INTEGER NOT NULL DEFAULT 0, -- when it is their turn
  verse_key  TEXT,
  ms         INTEGER NOT NULL DEFAULT 0,
  note       TEXT NOT NULL DEFAULT '',   -- what the host would like of another take
  due_at     INTEGER,                    -- a spot without a verse is free again then; the host's isn't
  created_at INTEGER NOT NULL,
  sent_at    INTEGER,
  PRIMARY KEY (cypher_id, user_id)
);
CREATE INDEX cypher_spots_user ON cypher_spots(user_id, state);

ALTER TABLE tracks ADD COLUMN cypher_id TEXT;
