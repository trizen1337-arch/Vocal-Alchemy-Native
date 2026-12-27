-- Classify the reason a judge received a song at assignment time. Existing
-- reviews have no reliable attribution and keep their historical score.
ALTER TABLE assignments ADD COLUMN purpose TEXT NOT NULL DEFAULT 'organic';
ALTER TABLE assignments ADD COLUMN hearing_id TEXT;
ALTER TABLE judgments ADD COLUMN feedback_only INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN feedback_n INTEGER NOT NULL DEFAULT 0;
CREATE TRIGGER feedback_in AFTER INSERT ON judgments WHEN NEW.feedback_only = 1 BEGIN
  UPDATE tracks SET feedback_n = feedback_n + 1 WHERE id = NEW.track_id;
END;
CREATE TRIGGER feedback_out AFTER DELETE ON judgments WHEN OLD.feedback_only = 1 BEGIN
  UPDATE tracks SET feedback_n = feedback_n - 1 WHERE id = OLD.track_id;
END;

-- A natural review assigned before a purchase cannot consume a paid slot.
DROP TRIGGER hearing_heard;
CREATE TRIGGER hearing_heard AFTER INSERT ON judgments WHEN NEW.feedback_only = 1 BEGIN
  UPDATE hearings SET got = got + 1
    WHERE id = (SELECT hearing_id FROM assignments WHERE id = NEW.assignment_id)
      AND track_id = NEW.track_id AND status = 'open' AND got < wants AND due_at > NEW.created_at;
END;

ALTER TABLE plays ADD COLUMN finished INTEGER NOT NULL DEFAULT 0;
ALTER TABLE plays ADD COLUMN received_at INTEGER;
CREATE INDEX discovery_plays ON plays(track_id, source, user_id, day);
CREATE INDEX extra_reviews_by_judge ON judgments(judge_id) WHERE feedback_only = 1;

-- Member and crew placements share their source labels with free pushes.
-- Keep all such plays in public totals, outside chart and Hot play counts.
CREATE TRIGGER promoted_play_in AFTER INSERT ON plays WHEN NEW.source IN ('push', 'crew') BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n + 1 WHERE id = NEW.track_id;
END;
CREATE TRIGGER promoted_play_out AFTER DELETE ON plays WHEN OLD.source IN ('push', 'crew') BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n - 1 WHERE id = OLD.track_id;
END;
UPDATE tracks SET boost_plays_n = boost_plays_n + (
  SELECT COUNT(*) FROM plays p WHERE p.track_id = tracks.id AND p.source IN ('push', 'crew')
) WHERE id IN (SELECT track_id FROM plays WHERE source IN ('push', 'crew'));

CREATE INDEX discovery_songs ON tracks(live_at, user_id) WHERE status = 'live' AND kind = 'song';
CREATE TABLE artist_spotlights (
  artist_id TEXT PRIMARY KEY,
  track_id TEXT NOT NULL UNIQUE,
  note TEXT NOT NULL,
  added_by TEXT NOT NULL,
  starts_at INTEGER NOT NULL,
  ends_at INTEGER NOT NULL
);
