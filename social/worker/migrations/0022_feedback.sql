-- Sending somebody else's song to Hot, membership as a gift, and a review by a
-- person of the team.

-- 1: other people can't send this artist's songs to Hot.
ALTER TABLE users ADD COLUMN no_sends INTEGER NOT NULL DEFAULT 0;

-- A month bought for somebody else: who for, and whether they hear from whom.
ALTER TABLE orders ADD COLUMN for_user TEXT;
ALTER TABLE orders ADD COLUMN quiet INTEGER NOT NULL DEFAULT 0;
CREATE INDEX orders_for ON orders(for_user) WHERE for_user IS NOT NULL;

-- waiting: in the queue. taken: somebody of the team is on it. done, late (the
-- credits went back), called_off (by the artist, before anybody had it) and
-- gone (the song isn't up any more, credits back).
CREATE TABLE team_reviews (
  id TEXT PRIMARY KEY,
  track_id TEXT NOT NULL,
  user_id TEXT NOT NULL,
  cost INTEGER NOT NULL,
  status TEXT NOT NULL DEFAULT 'waiting' CHECK (status IN ('waiting', 'taken', 'done', 'late', 'called_off', 'gone')),
  created_at INTEGER NOT NULL,
  due_at INTEGER NOT NULL,
  by_id TEXT,
  taken_at INTEGER,
  heard_ms INTEGER NOT NULL DEFAULT 0,
  ping_at INTEGER,
  kind TEXT NOT NULL DEFAULT '',
  said TEXT NOT NULL DEFAULT '',        -- the review itself, as JSON
  done_at INTEGER,
  helped INTEGER NOT NULL DEFAULT 0,    -- 1 it did, -1 it didn't
  shortlist INTEGER NOT NULL DEFAULT 0  -- 1 put up for featuring, -1 looked at and passed
);
CREATE UNIQUE INDEX team_reviews_open ON team_reviews(track_id) WHERE status IN ('waiting', 'taken');
CREATE INDEX team_reviews_queue ON team_reviews(status, due_at);
CREATE INDEX team_reviews_track ON team_reviews(track_id, status);
CREATE INDEX team_reviews_by ON team_reviews(by_id, done_at);
CREATE INDEX team_reviews_user ON team_reviews(user_id, created_at);
