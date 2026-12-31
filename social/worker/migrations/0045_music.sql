-- What is known about the music itself, and how somebody likes to listen
-- (docs/listener-radio/ARCHITECTURE.md). Only new tables, one index and
-- triggers: nothing that is there already changes, and a Worker from before
-- this runs on it as it did.

-- One word or number about a song or a beat, from one source. What nobody has
-- said isn't here: a missing row means unknown.
CREATE TABLE music_facts (
  of_id   TEXT NOT NULL,             -- a song (t_) or a beat (e_)
  source  TEXT NOT NULL CHECK (source IN ('artist', 'barvis', 'curator', 'audience', 'measured', 'generated')),
  facet   TEXT NOT NULL,             -- a list of src/music/taxonomy.js, or a number of src/music/profile.js
  term    TEXT NOT NULL,             -- the word; for a number, 'is'
  value   TEXT NOT NULL DEFAULT '',  -- the number, as text
  sure    REAL NOT NULL CHECK (sure BETWEEN -1 AND 1),   -- 0..1; below 0 a curator says it is not so
  version TEXT NOT NULL,             -- of what found it out
  by_id   TEXT,                      -- the curator, for the team
  at      INTEGER NOT NULL,
  PRIMARY KEY (of_id, source, facet, term)
) WITHOUT ROWID;
-- For looking a word up, newest songs of a sound, and for two beats with the same part.
CREATE INDEX music_facts_word ON music_facts(facet, term, of_id);

-- What it was before, so that a change can be seen and taken back.
CREATE TABLE music_history (
  id      INTEGER PRIMARY KEY,
  of_id   TEXT NOT NULL,
  source  TEXT NOT NULL,
  facet   TEXT NOT NULL,
  was     TEXT NOT NULL,             -- JSON: [[term, value, sure]]
  became  TEXT NOT NULL,
  version TEXT NOT NULL,
  by_id   TEXT,
  at      INTEGER NOT NULL
);
CREATE INDEX music_history_of ON music_history(of_id, id);

-- All of it in one small piece, made from the rows above and made again when they change.
CREATE TABLE music_profiles (
  of_id    TEXT PRIMARY KEY,
  user_id  TEXT NOT NULL,
  data     TEXT NOT NULL,
  version  INTEGER NOT NULL,         -- of the profile's own shape and of the taxonomy
  stale    INTEGER NOT NULL DEFAULT 0,
  built_at INTEGER NOT NULL
) WITHOUT ROWID;
CREATE INDEX music_profiles_stale ON music_profiles(of_id) WHERE stale = 1;

-- What listeners say a song is like. One yes or no each, only from who has heard it.
CREATE TABLE music_says (
  track_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  facet      TEXT NOT NULL,
  term       TEXT NOT NULL,
  yes        INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (track_id, facet, term, user_id)
) WITHOUT ROWID;
CREATE INDEX music_says_user ON music_says(user_id);

-- How somebody listens: what they chose, and a short list of what they tend to play, which they can empty or switch off.
CREATE TABLE listening (
  user_id    TEXT PRIMARY KEY,
  personal   INTEGER NOT NULL DEFAULT 1,
  clean      INTEGER NOT NULL DEFAULT 0,   -- leave out songs marked explicit
  since      INTEGER NOT NULL DEFAULT 0,   -- nothing heard before this counts for what is suggested
  shown_from INTEGER NOT NULL DEFAULT 0,   -- nothing heard before this is in the list of what was played
  wants      TEXT NOT NULL DEFAULT '{}',   -- more or less of something, as they said it
  taste      TEXT NOT NULL DEFAULT '',     -- worked out, at most a few dozen words
  taste_at   INTEGER NOT NULL DEFAULT 0,
  mix        TEXT NOT NULL DEFAULT '',     -- this week's songs, by id, so that they stay the same all week
  tell       INTEGER NOT NULL DEFAULT 0,   -- they asked to be told when there is a new one
  told       TEXT NOT NULL DEFAULT ''      -- the week they were told of last
) WITHOUT ROWID;
CREATE INDEX listening_tell ON listening(told, user_id) WHERE tell = 1;

CREATE INDEX plays_by ON plays(user_id, created_at);

-- Whatever changes what a song is, by whichever way, has its profile made again.
CREATE TRIGGER music_song_changed AFTER UPDATE OF sound_tags, writing_tags, genre, facts, hits, beat_id, duration_ms ON tracks
  WHEN OLD.sound_tags IS NOT NEW.sound_tags OR OLD.writing_tags IS NOT NEW.writing_tags OR OLD.genre IS NOT NEW.genre OR OLD.facts IS NOT NEW.facts
    OR OLD.hits IS NOT NEW.hits OR OLD.beat_id IS NOT NEW.beat_id OR OLD.duration_ms IS NOT NEW.duration_ms BEGIN
  UPDATE music_profiles SET stale = 1 WHERE of_id = NEW.id;
END;
CREATE TRIGGER music_beat_changed AFTER UPDATE OF bpm, music_key, genre ON beats
  WHEN OLD.bpm IS NOT NEW.bpm OR OLD.music_key IS NOT NEW.music_key OR OLD.genre IS NOT NEW.genre BEGIN
  UPDATE music_profiles SET stale = 1 WHERE of_id = NEW.id OR of_id IN (SELECT id FROM tracks WHERE beat_id = NEW.id);
END;
CREATE TRIGGER music_barvis_done AFTER UPDATE OF state ON barvis_notes WHEN NEW.state = 'done' AND OLD.state != 'done' BEGIN
  UPDATE music_profiles SET stale = 1 WHERE of_id = NEW.track_id;
END;

-- A song, a beat or an account that is deleted takes all of this with it, whoever deletes it. What the team takes
-- down can come back, so there it goes with the sound.
CREATE TRIGGER music_song_gone AFTER UPDATE OF status, audio_key ON tracks
  WHEN NEW.status = 'removed' AND NEW.audio_key IS NULL AND (OLD.status != 'removed' OR OLD.audio_key IS NOT NULL) BEGIN
  DELETE FROM music_facts WHERE of_id = NEW.id;
  DELETE FROM music_history WHERE of_id = NEW.id;
  DELETE FROM music_profiles WHERE of_id = NEW.id;
  DELETE FROM music_says WHERE track_id = NEW.id;
END;
CREATE TRIGGER music_beat_gone AFTER UPDATE OF status, audio_key ON beats
  WHEN NEW.status = 'removed' AND NEW.audio_key IS NULL AND (OLD.status != 'removed' OR OLD.audio_key IS NOT NULL) BEGIN
  DELETE FROM music_facts WHERE of_id = NEW.id;
  DELETE FROM music_history WHERE of_id = NEW.id;
  DELETE FROM music_profiles WHERE of_id = NEW.id;
END;
CREATE TRIGGER music_user_gone AFTER UPDATE OF deleted ON users WHEN NEW.deleted = 1 AND OLD.deleted = 0 BEGIN
  DELETE FROM listening WHERE user_id = NEW.id;
  DELETE FROM music_says WHERE user_id = NEW.id;
  UPDATE music_facts SET by_id = NULL WHERE by_id = NEW.id;
  UPDATE music_history SET by_id = NULL WHERE by_id = NEW.id;
END;
