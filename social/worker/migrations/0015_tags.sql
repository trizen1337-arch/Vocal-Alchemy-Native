-- Putting somebody on a song: they are asked, and only a yes puts it on their
-- page (track_feats, as before). Whoever is on a song already stays on it.
CREATE TABLE feat_asks (
  track_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,           -- who is asked
  by_id      TEXT NOT NULL,           -- whose song it is
  status     TEXT NOT NULL DEFAULT 'asked', -- asked | no
  created_at INTEGER NOT NULL,
  PRIMARY KEY (track_id, user_id)
);
CREATE INDEX feat_asks_user ON feat_asks(user_id, status, created_at);
CREATE INDEX feat_asks_by ON feat_asks(by_id, status, created_at);
-- Names of people on a song who aren't on Deivox, as a JSON list.
ALTER TABLE tracks ADD COLUMN guests TEXT NOT NULL DEFAULT '';
