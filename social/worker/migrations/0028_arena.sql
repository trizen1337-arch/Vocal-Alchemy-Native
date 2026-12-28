CREATE TABLE battle_promos (
  battle_id TEXT NOT NULL, receipt TEXT PRIMARY KEY, paid_by TEXT NOT NULL, request TEXT NOT NULL, pushes INTEGER NOT NULL,
  credits INTEGER NOT NULL, created_at INTEGER NOT NULL, UNIQUE(paid_by,request)
);
CREATE INDEX promo_battle ON battle_promos(battle_id);
CREATE TABLE playlist_pitches (
  artist TEXT PRIMARY KEY, track_id TEXT NOT NULL, sent_at INTEGER NOT NULL
);
CREATE TABLE league_entries (
  week INTEGER NOT NULL, mode TEXT NOT NULL, artist TEXT NOT NULL, rounds INTEGER NOT NULL,
  seed TEXT NOT NULL, PRIMARY KEY(week,mode,artist)
);
CREATE TABLE league_draws (week INTEGER PRIMARY KEY, token TEXT NOT NULL);
CREATE TABLE league_matches (
  id TEXT PRIMARY KEY, week INTEGER NOT NULL, mode TEXT NOT NULL, rounds INTEGER NOT NULL,
  a TEXT NOT NULL, b TEXT NOT NULL, beat TEXT
);
CREATE INDEX league_season ON league_matches(week,mode);
CREATE TABLE league_verses (
  matchup TEXT NOT NULL, round INTEGER NOT NULL, artist TEXT NOT NULL, track TEXT UNIQUE NOT NULL,
  PRIMARY KEY(matchup,round,artist)
);
CREATE TABLE battle_spotlights (week INTEGER PRIMARY KEY, battle TEXT NOT NULL, editor TEXT NOT NULL);
