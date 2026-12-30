-- Keep private conflict-of-interest evidence if a credit or project link is removed.
CREATE TABLE editorial_collaborators (
  track_id TEXT NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (track_id, user_id)
);
CREATE INDEX editorial_collaborators_user ON editorial_collaborators(user_id);

CREATE TRIGGER editorial_remember_credit BEFORE DELETE ON track_feats BEGIN
  INSERT OR IGNORE INTO editorial_collaborators (track_id, user_id)
  VALUES (OLD.track_id, OLD.user_id);
END;

CREATE TRIGGER editorial_remember_project BEFORE UPDATE OF collab_id ON tracks
WHEN OLD.collab_id IS NOT NULL AND NEW.collab_id IS NOT OLD.collab_id BEGIN
  INSERT OR IGNORE INTO editorial_collaborators (track_id, user_id)
  SELECT OLD.id, owner_id FROM collabs WHERE id = OLD.collab_id
  UNION SELECT OLD.id, partner_id FROM collabs WHERE id = OLD.collab_id
  UNION SELECT OLD.id, host_id FROM shared_songs WHERE id = OLD.collab_id
  UNION SELECT OLD.id, user_id FROM shared_people WHERE song_id = OLD.collab_id AND did = 1;
END;

-- Spotlight listens count toward totals, with the same chart exclusion as other promoted placements.
CREATE TRIGGER spotlight_play_in AFTER INSERT ON plays WHEN NEW.source = 'spotlight' BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n + 1 WHERE id = NEW.track_id;
END;

CREATE TRIGGER spotlight_play_out AFTER DELETE ON plays WHEN OLD.source = 'spotlight' BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n - 1 WHERE id = OLD.track_id;
END;
