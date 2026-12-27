-- When a song's low end hits and how hard, three letters a hit, so that its
-- cover can move with it. Measured where the song is posted.
ALTER TABLE tracks ADD COLUMN hits TEXT NOT NULL DEFAULT '';
