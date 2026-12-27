-- 1: Barvis doesn't bring this person up when others look for somebody to make a song with.
ALTER TABLE users ADD COLUMN no_fits INTEGER NOT NULL DEFAULT 0;
