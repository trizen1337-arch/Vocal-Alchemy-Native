-- What a judge's words were worth, by rules (critique.js), and the rank that
-- comes out of it. The rank a judge had is kept with each rating: that is what
-- the artist sees, so a rank that moves later can't tell them who it was.
ALTER TABLE judgments ADD COLUMN words TEXT;           -- useful | thin | generic | insult | hate | pasted | off | unread | none; NULL from before
ALTER TABLE judgments ADD COLUMN points REAL;          -- -1 to 1
ALTER TABLE judgments ADD COLUMN mark REAL NOT NULL DEFAULT 0; -- the artist's word on it, + helpful, - not, as far as that artist's word counts
ALTER TABLE judgments ADD COLUMN ear TEXT;             -- the judge's rank by then
ALTER TABLE users ADD COLUMN judge_rank REAL NOT NULL DEFAULT 50; -- 0 to 100
