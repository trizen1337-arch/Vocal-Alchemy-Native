-- Pictures the team takes off something, and finding what a picture is on.
-- (0029 is chat reactions, on codex/chat-emoji. The two don't touch each other.)
--
-- A picture that was taken off keeps its file for a while, so it can be put
-- back: taken_from says where it was, as "user:<id>:avatar".
ALTER TABLE images ADD COLUMN taken_at INTEGER;
ALTER TABLE images ADD COLUMN taken_from TEXT;
CREATE INDEX images_taken ON images(taken_from, taken_at) WHERE taken_from IS NOT NULL;

-- GET /i/<id> looks up what shows the picture each time, so each place needs a way in from the picture.
CREATE INDEX users_avatar ON users(avatar) WHERE avatar IS NOT NULL;
CREATE INDEX users_banner ON users(banner) WHERE banner IS NOT NULL;
CREATE INDEX tracks_cover ON tracks(cover) WHERE cover IS NOT NULL;
CREATE INDEX beats_cover ON beats(cover) WHERE cover IS NOT NULL;
CREATE INDEX playlists_cover ON playlists(cover) WHERE cover IS NOT NULL;
CREATE INDEX crews_picture ON crews(picture) WHERE picture IS NOT NULL;
CREATE INDEX crews_banner ON crews(banner) WHERE banner IS NOT NULL;
CREATE INDEX rooms_picture ON rooms(picture) WHERE picture IS NOT NULL;
