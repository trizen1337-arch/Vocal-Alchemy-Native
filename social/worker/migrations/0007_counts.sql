-- The numbers people see are kept beside what they count, and from here on the
-- database keeps them itself: whatever adds or removes a like, a play or a
-- member moves its number in the same step. No request can forget one, stop
-- halfway between the two, or cross another.

CREATE TRIGGER plays_in AFTER INSERT ON plays BEGIN
  UPDATE tracks SET plays_n = plays_n + 1, boost_plays_n = boost_plays_n + (NEW.source IN ('boost', 'link')) WHERE id = NEW.track_id;
END;
CREATE TRIGGER plays_out AFTER DELETE ON plays BEGIN
  UPDATE tracks SET plays_n = plays_n - 1, boost_plays_n = boost_plays_n - (OLD.source IN ('boost', 'link')) WHERE id = OLD.track_id;
END;

CREATE TRIGGER likes_in AFTER INSERT ON likes BEGIN
  UPDATE tracks SET likes_n = likes_n + 1 WHERE id = NEW.track_id;
END;
CREATE TRIGGER likes_out AFTER DELETE ON likes BEGIN
  UPDATE tracks SET likes_n = likes_n - 1 WHERE id = OLD.track_id;
END;

CREATE TRIGGER reactions_in AFTER INSERT ON reactions BEGIN
  UPDATE tracks SET reacts = json_set(reacts, '$.' || NEW.kind, COALESCE(json_extract(reacts, '$.' || NEW.kind), 0) + 1) WHERE id = NEW.track_id;
END;
CREATE TRIGGER reactions_out AFTER DELETE ON reactions BEGIN
  UPDATE tracks SET reacts = json_set(reacts, '$.' || OLD.kind, COALESCE(json_extract(reacts, '$.' || OLD.kind), 0) - 1) WHERE id = OLD.track_id;
END;

-- A comment's track_id is a song's or a battle's. What a judge says is for the artist alone and not counted.
CREATE TRIGGER comments_in AFTER INSERT ON comments WHEN NEW.status = 'live' AND NEW.anonymous = 0 BEGIN
  UPDATE tracks SET comments_n = comments_n + 1 WHERE id = NEW.track_id;
  UPDATE battles SET comments_n = comments_n + 1 WHERE id = NEW.track_id;
END;
CREATE TRIGGER comments_out AFTER DELETE ON comments WHEN OLD.status = 'live' AND OLD.anonymous = 0 BEGIN
  UPDATE tracks SET comments_n = comments_n - 1 WHERE id = OLD.track_id;
  UPDATE battles SET comments_n = comments_n - 1 WHERE id = OLD.track_id;
END;
CREATE TRIGGER comments_turn AFTER UPDATE OF status ON comments WHEN NEW.anonymous = 0 AND (OLD.status = 'live') != (NEW.status = 'live') BEGIN
  UPDATE tracks SET comments_n = comments_n + (CASE WHEN NEW.status = 'live' THEN 1 ELSE -1 END) WHERE id = NEW.track_id;
  UPDATE battles SET comments_n = comments_n + (CASE WHEN NEW.status = 'live' THEN 1 ELSE -1 END) WHERE id = NEW.track_id;
END;

CREATE TRIGGER comment_likes_in AFTER INSERT ON comment_likes BEGIN
  UPDATE comments SET likes_n = likes_n + 1 WHERE id = NEW.comment_id;
END;
CREATE TRIGGER comment_likes_out AFTER DELETE ON comment_likes BEGIN
  UPDATE comments SET likes_n = likes_n - 1 WHERE id = OLD.comment_id;
END;

CREATE TRIGGER follows_in AFTER INSERT ON follows BEGIN
  UPDATE users SET followers_n = followers_n + 1 WHERE id = NEW.followee_id;
  UPDATE users SET following_n = following_n + 1 WHERE id = NEW.follower_id;
END;
CREATE TRIGGER follows_out AFTER DELETE ON follows BEGIN
  UPDATE users SET followers_n = followers_n - 1 WHERE id = OLD.followee_id;
  UPDATE users SET following_n = following_n - 1 WHERE id = OLD.follower_id;
END;

CREATE TRIGGER beat_used_first AFTER INSERT ON tracks WHEN NEW.status = 'live' AND NEW.beat_id IS NOT NULL BEGIN
  UPDATE beats SET uses_n = uses_n + 1 WHERE id = NEW.beat_id;
END;
CREATE TRIGGER beat_used AFTER UPDATE OF status, beat_id ON tracks WHEN OLD.beat_id IS NOT NEW.beat_id OR (OLD.status = 'live') != (NEW.status = 'live') BEGIN
  UPDATE beats SET uses_n = uses_n - 1 WHERE id = OLD.beat_id AND OLD.status = 'live';
  UPDATE beats SET uses_n = uses_n + 1 WHERE id = NEW.beat_id AND NEW.status = 'live';
END;
CREATE TRIGGER beat_saves_in AFTER INSERT ON beat_saves BEGIN
  UPDATE beats SET saves_n = saves_n + 1 WHERE id = NEW.beat_id;
END;
CREATE TRIGGER beat_saves_out AFTER DELETE ON beat_saves BEGIN
  UPDATE beats SET saves_n = saves_n - 1 WHERE id = OLD.beat_id;
END;
CREATE TRIGGER beat_takes_in AFTER INSERT ON beat_takes BEGIN
  UPDATE beats SET taken_n = taken_n + 1 WHERE id = NEW.beat_id;
END;

CREATE TRIGGER battle_votes_in AFTER INSERT ON battle_votes BEGIN
  UPDATE battles SET votes_n = votes_n + 1 WHERE id = NEW.battle_id;
END;

CREATE TRIGGER crew_members_in AFTER INSERT ON crew_members BEGIN
  UPDATE crews SET members_n = members_n + 1 WHERE id = NEW.crew_id;
END;
CREATE TRIGGER crew_members_out AFTER DELETE ON crew_members BEGIN
  UPDATE crews SET members_n = members_n - 1 WHERE id = OLD.crew_id;
END;
CREATE TRIGGER room_members_in AFTER INSERT ON room_members BEGIN
  UPDATE rooms SET members_n = members_n + 1 WHERE id = NEW.room_id;
END;
CREATE TRIGGER room_members_out AFTER DELETE ON room_members BEGIN
  UPDATE rooms SET members_n = members_n - 1 WHERE id = OLD.room_id;
END;
CREATE TRIGGER room_message_likes_in AFTER INSERT ON room_message_likes BEGIN
  UPDATE room_messages SET likes_n = likes_n + 1 WHERE id = NEW.message_id;
END;
CREATE TRIGGER room_message_likes_out AFTER DELETE ON room_message_likes BEGIN
  UPDATE room_messages SET likes_n = likes_n - 1 WHERE id = OLD.message_id;
END;

CREATE TRIGGER playlist_tracks_in AFTER INSERT ON playlist_tracks BEGIN
  UPDATE playlists SET songs_n = songs_n + 1 WHERE id = NEW.playlist_id;
END;
CREATE TRIGGER playlist_tracks_out AFTER DELETE ON playlist_tracks BEGIN
  UPDATE playlists SET songs_n = songs_n - 1 WHERE id = OLD.playlist_id;
END;

-- Once over everything there is, for what went wrong before.
UPDATE tracks SET
  plays_n = (SELECT COUNT(*) FROM plays WHERE track_id = tracks.id),
  boost_plays_n = (SELECT COUNT(*) FROM plays WHERE track_id = tracks.id AND source IN ('boost', 'link')),
  likes_n = (SELECT COUNT(*) FROM likes WHERE track_id = tracks.id),
  comments_n = (SELECT COUNT(*) FROM comments WHERE track_id = tracks.id AND status = 'live' AND anonymous = 0),
  reacts = COALESCE((SELECT json_group_object(kind, n) FROM (SELECT kind, COUNT(*) n FROM reactions WHERE track_id = tracks.id GROUP BY kind)), '{}');
UPDATE battles SET
  votes_n = (SELECT COUNT(*) FROM battle_votes WHERE battle_id = battles.id),
  comments_n = (SELECT COUNT(*) FROM comments WHERE track_id = battles.id AND status = 'live' AND anonymous = 0);
UPDATE comments SET likes_n = (SELECT COUNT(*) FROM comment_likes WHERE comment_id = comments.id);
UPDATE users SET
  followers_n = (SELECT COUNT(*) FROM follows WHERE followee_id = users.id),
  following_n = (SELECT COUNT(*) FROM follows WHERE follower_id = users.id);
UPDATE beats SET
  uses_n = (SELECT COUNT(*) FROM tracks WHERE beat_id = beats.id AND status = 'live'),
  saves_n = (SELECT COUNT(*) FROM beat_saves WHERE beat_id = beats.id),
  taken_n = (SELECT COUNT(*) FROM beat_takes WHERE beat_id = beats.id);
UPDATE crews SET members_n = (SELECT COUNT(*) FROM crew_members WHERE crew_id = crews.id);
UPDATE rooms SET members_n = (SELECT COUNT(*) FROM room_members WHERE room_id = rooms.id);
UPDATE room_messages SET likes_n = (SELECT COUNT(*) FROM room_message_likes WHERE message_id = room_messages.id);
UPDATE playlists SET songs_n = (SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = playlists.id);
