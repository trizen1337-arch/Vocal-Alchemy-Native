-- Songs and beats that come in a piece at a time (src/pieces.js). Each piece is also a row in files, so its space counts.
CREATE TABLE pieces (
  of_id      TEXT NOT NULL,      -- the song or beat
  part       TEXT NOT NULL,      -- audio | preview
  at         INTEGER NOT NULL,   -- where in the file it starts
  bytes      INTEGER NOT NULL,
  size       INTEGER NOT NULL,   -- of the whole file
  key        TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (of_id, part, at)
);
CREATE INDEX pieces_age ON pieces(created_at);
-- A day's limit counts what went up, not what was tried.
CREATE INDEX tracks_posted ON tracks(user_id, live_at);
CREATE INDEX beats_posted ON beats(user_id, live_at);
