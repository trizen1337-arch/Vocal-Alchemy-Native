-- Titles: which somebody has, and which of them they wear (src/titling.js). Nothing is given while TITLES is off.
CREATE TABLE user_titles (
  user_id   TEXT NOT NULL,
  title_id  TEXT NOT NULL,             -- src/titles.js
  ref       TEXT NOT NULL DEFAULT '',  -- of what is given again: the year ("2026") or the week ("2026-W52")
  by_id     TEXT,                      -- the admin who gave it; nobody, when it was earned
  earned_at INTEGER NOT NULL,
  seen_at   INTEGER,                   -- when its congratulations were shown
  PRIMARY KEY (user_id, title_id, ref)
) WITHOUT ROWID;
CREATE INDEX user_titles_new ON user_titles(user_id) WHERE seen_at IS NULL;

ALTER TABLE users ADD COLUMN worn TEXT NOT NULL DEFAULT '';          -- up to three, the first one on the picture: "buzzing,song_year:2026"
ALTER TABLE users ADD COLUMN titles_at INTEGER NOT NULL DEFAULT 0;   -- when they were last counted
CREATE INDEX users_titles_at ON users(titles_at, last_active);
CREATE INDEX users_invited_by ON users(invited_by) WHERE invited_by IS NOT NULL;
