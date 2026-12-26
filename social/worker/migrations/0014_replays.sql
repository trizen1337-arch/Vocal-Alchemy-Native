-- Listens beyond the first of the day, and an artist's own. They raise the
-- number people see, and like boosted plays they stay out of charts and Hot,
-- so nobody plays their own song to the top.
CREATE TABLE replays (
  track_id TEXT NOT NULL,
  user_id  TEXT NOT NULL,
  day      TEXT NOT NULL,
  n        INTEGER NOT NULL DEFAULT 1,
  last_at  INTEGER NOT NULL,
  PRIMARY KEY (track_id, user_id, day)
);
CREATE TRIGGER replays_in AFTER INSERT ON replays BEGIN
  UPDATE tracks SET plays_n = plays_n + NEW.n, boost_plays_n = boost_plays_n + NEW.n WHERE id = NEW.track_id;
END;
CREATE TRIGGER replays_more AFTER UPDATE OF n ON replays BEGIN
  UPDATE tracks SET plays_n = plays_n + NEW.n - OLD.n, boost_plays_n = boost_plays_n + NEW.n - OLD.n WHERE id = NEW.track_id;
END;
CREATE TRIGGER replays_out AFTER DELETE ON replays BEGIN
  UPDATE tracks SET plays_n = plays_n - OLD.n, boost_plays_n = boost_plays_n - OLD.n WHERE id = OLD.track_id;
END;
