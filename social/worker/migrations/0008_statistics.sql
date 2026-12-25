-- For the artist's own statistics page.

-- Who came by someone's page, once a day each. Only ever shown as a number.
CREATE TABLE visits (
  user_id    TEXT NOT NULL,             -- whose page
  visitor_id TEXT NOT NULL,
  day        TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, visitor_id, day)
);
CREATE INDEX visits_visitor ON visits(visitor_id);

-- How many listens an artist got from each state or country in a month. Whose
-- they were is not written down anywhere.
CREATE TABLE play_places (
  user_id TEXT NOT NULL,                -- the artist
  month   TEXT NOT NULL,                -- "2026-12" in UTC
  country TEXT NOT NULL,                -- "US"
  region  TEXT NOT NULL,                -- "Michigan", or nothing
  n       INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, month, country, region)
);
