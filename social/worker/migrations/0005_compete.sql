-- The second half of the social side: pictures, activity, battles, a beat
-- library, wider charts, career steps, playlists and bigger crews. Also
-- counters kept beside the things they count, so showing a list of songs
-- doesn't read every like and play behind it (D1's free plan counts rows).

-- Pictures: avatars, banners and covers, in R2 under img/. The id is random
-- and is also the address (/i/<id>), so a changed picture gets a new one.
CREATE TABLE images (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  kind       TEXT NOT NULL,            -- avatar | banner | cover | beat | crew | contest | playlist
  type       TEXT NOT NULL,
  bytes      INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX images_user ON images(user_id);

-- Profiles.
ALTER TABLE users ADD COLUMN avatar TEXT;
ALTER TABLE users ADD COLUMN banner TEXT;
ALTER TABLE users ADD COLUMN city TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN links TEXT NOT NULL DEFAULT '[]';
ALTER TABLE users ADD COLUMN verified INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN crowns INTEGER NOT NULL DEFAULT 0;     -- battles, contests and weekly charts
ALTER TABLE users ADD COLUMN props INTEGER NOT NULL DEFAULT 0;      -- feedback artists marked as helpful
ALTER TABLE users ADD COLUMN pinned_track TEXT;
ALTER TABLE users ADD COLUMN judge_for TEXT;                        -- the song that gets a listen for each one judged
ALTER TABLE users ADD COLUMN invited_by TEXT;
ALTER TABLE users ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN followers_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN following_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN notices_seen_at INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN last_active INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN hide_online INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN dm_from TEXT NOT NULL DEFAULT 'requests';  -- requests | connected
CREATE INDEX users_active ON users(last_active);
UPDATE users SET
  followers_n = (SELECT COUNT(*) FROM follows WHERE followee_id = users.id),
  following_n = (SELECT COUNT(*) FROM follows WHERE follower_id = users.id);

-- Songs: cover, words, credits, and their counters. A photo post is a row here
-- too, with a cover and no sound, so likes, comments and reports just work.
ALTER TABLE tracks ADD COLUMN kind TEXT NOT NULL DEFAULT 'song';     -- song | photo
ALTER TABLE tracks ADD COLUMN cover TEXT;
ALTER TABLE tracks ADD COLUMN lyrics TEXT NOT NULL DEFAULT '';
ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT '';
ALTER TABLE tracks ADD COLUMN explicit INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN peaks TEXT NOT NULL DEFAULT '';        -- the waveform, one character a bar
ALTER TABLE tracks ADD COLUMN beat_id TEXT;
ALTER TABLE tracks ADD COLUMN beat_credit TEXT NOT NULL DEFAULT '';  -- for a beat that isn't on Deivox
ALTER TABLE tracks ADD COLUMN battle_only INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN want_contest TEXT;                     -- entered when it goes live
ALTER TABLE tracks ADD COLUMN featured_at INTEGER;
ALTER TABLE tracks ADD COLUMN shared INTEGER NOT NULL DEFAULT 0;     -- the artist made a public link
ALTER TABLE tracks ADD COLUMN pinned_comment TEXT;
ALTER TABLE tracks ADD COLUMN likes_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN comments_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN plays_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN reacts TEXT NOT NULL DEFAULT '{}';     -- how many of each reaction, {"fire":3}
ALTER TABLE tracks ADD COLUMN boost_plays_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tracks ADD COLUMN rate_sw REAL NOT NULL DEFAULT 0;       -- sum of score x weight
ALTER TABLE tracks ADD COLUMN rate_w REAL NOT NULL DEFAULT 0;        -- sum of weights
UPDATE tracks SET
  likes_n = (SELECT COUNT(*) FROM likes WHERE track_id = tracks.id),
  comments_n = (SELECT COUNT(*) FROM comments WHERE track_id = tracks.id AND status = 'live' AND anonymous = 0),
  plays_n = (SELECT COUNT(*) FROM plays WHERE track_id = tracks.id),
  boost_plays_n = (SELECT COUNT(*) FROM plays WHERE track_id = tracks.id AND source = 'boost'),
  rate_sw = COALESCE((SELECT SUM(score * weight) FROM judgments WHERE track_id = tracks.id AND calibration = 0), 0),
  rate_w = COALESCE((SELECT SUM(weight) FROM judgments WHERE track_id = tracks.id AND calibration = 0), 0);
CREATE INDEX tracks_beat ON tracks(beat_id) WHERE beat_id IS NOT NULL;
CREATE INDEX tracks_contest ON tracks(contest_id) WHERE contest_id IS NOT NULL;
CREATE INDEX tracks_featured ON tracks(featured_at) WHERE featured_at IS NOT NULL;
CREATE INDEX likes_track ON likes(track_id, created_at);
CREATE INDEX likes_at ON likes(created_at);

-- #hashtags from the description.
CREATE TABLE track_tags (
  tag        TEXT NOT NULL,             -- lower case, without the #
  track_id   TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (tag, track_id)
);
CREATE INDEX track_tags_track ON track_tags(track_id);
CREATE INDEX track_tags_at ON track_tags(created_at);

-- Who else is on a song.
CREATE TABLE track_feats (
  track_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (track_id, user_id)
);
CREATE INDEX track_feats_user ON track_feats(user_id, created_at);

-- One-tap reactions, one of each kind per person per song.
CREATE TABLE reactions (
  track_id   TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  kind       TEXT NOT NULL,            -- see REACTIONS in rules.js
  created_at INTEGER NOT NULL,
  PRIMARY KEY (track_id, user_id, kind)
);

-- Comments: replies, likes, and the artist's "this helped" on judges' words.
ALTER TABLE comments ADD COLUMN parent_id TEXT;
ALTER TABLE comments ADD COLUMN likes_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE comments ADD COLUMN helpful INTEGER NOT NULL DEFAULT 0;  -- a judge's words: 1 = helped, -1 = generic, 0 = not said
CREATE INDEX comments_user ON comments(user_id, created_at);
CREATE TABLE comment_likes (
  comment_id TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (comment_id, user_id)
);

-- Judging in three parts. The score stays: it is their average.
ALTER TABLE judgments ADD COLUMN bars INTEGER;
ALTER TABLE judgments ADD COLUMN delivery INTEGER;
ALTER TABLE judgments ADD COLUMN impression INTEGER;
CREATE INDEX judgments_artist ON judgments(artist_id, created_at);

-- Activity: what happened to you. A later like on the same song replaces the
-- earlier line (same key) instead of adding one.
CREATE TABLE notices (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  key        TEXT NOT NULL,
  kind       TEXT NOT NULL,
  actor_id   TEXT,
  track_id   TEXT,
  ref        TEXT,                     -- a battle, crew, contest, beat, collab or playlist
  body       TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  UNIQUE (user_id, key)
);
CREATE INDEX notices_user ON notices(user_id, created_at);

-- Crowns are counted in users.crowns; this is where each came from.
CREATE TABLE crown_ledger (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  delta      INTEGER NOT NULL,
  reason     TEXT NOT NULL,            -- battle | contest | chart | beatday | clash
  ref        TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  UNIQUE (user_id, reason, ref)        -- the same win never pays twice
);
CREATE INDEX crown_ledger_user ON crown_ledger(user_id, created_at);

-- The beat library.
CREATE TABLE beats (
  id          TEXT PRIMARY KEY,
  user_id     TEXT NOT NULL,
  title       TEXT NOT NULL,
  about       TEXT NOT NULL DEFAULT '',
  genre       TEXT NOT NULL DEFAULT '',
  bpm         REAL,
  music_key   TEXT NOT NULL DEFAULT '',
  duration_ms INTEGER NOT NULL,
  cover       TEXT,
  peaks       TEXT NOT NULL DEFAULT '',
  audio_key   TEXT,
  bytes       INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'uploading', -- uploading | live | hidden | removed
  uses_n      INTEGER NOT NULL DEFAULT 0,        -- songs posted on it
  saves_n     INTEGER NOT NULL DEFAULT 0,
  taken_n     INTEGER NOT NULL DEFAULT 0,        -- times opened in a studio
  created_at  INTEGER NOT NULL,
  live_at     INTEGER
);
CREATE INDEX beats_live ON beats(status, live_at);
CREATE INDEX beats_user ON beats(user_id, created_at);
CREATE TABLE beat_saves (
  user_id    TEXT NOT NULL,
  beat_id    TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, beat_id)
);
-- One beat a day that everyone can go in on.
CREATE TABLE beat_days (
  day        TEXT PRIMARY KEY,
  beat_id    TEXT NOT NULL,
  settled_at INTEGER
);
CREATE TABLE beat_takes (                -- one counted studio use per person per beat
  beat_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (beat_id, user_id)
);

-- Battles: one verse calls, another answers, everyone else votes.
CREATE TABLE battles (
  id          TEXT PRIMARY KEY,
  title       TEXT NOT NULL DEFAULT '',
  beat_id     TEXT,
  by_id       TEXT NOT NULL,
  by_track    TEXT NOT NULL,
  to_id       TEXT,                     -- who was called out, or whoever answered an open call
  to_track    TEXT,
  direct      INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'open', -- open | voting | done | expired | declined | cancelled | removed
  created_at  INTEGER NOT NULL,
  answer_by   INTEGER NOT NULL,
  answered_at INTEGER,
  voting_ends INTEGER,
  settled_at  INTEGER,
  winner_id   TEXT,                     -- null on a draw
  by_share    REAL,                     -- share of the weighted votes, 0..1, once settled
  votes_n     INTEGER NOT NULL DEFAULT 0,
  comments_n  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX battles_status ON battles(status, created_at);
CREATE INDEX battles_by ON battles(by_id, created_at);
CREATE INDEX battles_to ON battles(to_id, created_at);
CREATE INDEX battles_ends ON battles(status, voting_ends);
CREATE TABLE battle_votes (
  battle_id  TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  side       TEXT NOT NULL,             -- by | to
  weight     REAL NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (battle_id, user_id)
);
-- What a voter has heard of each side; checked against the clock like judging.
CREATE TABLE battle_ears (
  battle_id  TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  side       TEXT NOT NULL,
  started_at INTEGER NOT NULL,
  heard_ms   INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (battle_id, user_id, side)
);

-- Contests: a banner, and results that stay once it is over.
ALTER TABLE contests ADD COLUMN banner TEXT;
ALTER TABLE contests ADD COLUMN beat_title TEXT NOT NULL DEFAULT '';
ALTER TABLE contests ADD COLUMN bpm REAL;
ALTER TABLE contests ADD COLUMN status TEXT NOT NULL DEFAULT 'live'; -- live | removed
ALTER TABLE contests ADD COLUMN settled_at INTEGER;
CREATE TABLE contest_results (
  contest_id TEXT NOT NULL,
  place      INTEGER NOT NULL,
  user_id    TEXT NOT NULL,
  track_id   TEXT NOT NULL,
  rating     REAL NOT NULL,
  PRIMARY KEY (contest_id, place)
);

-- Crews: a face, words, names for the members, and people asking to join.
ALTER TABLE crew_members ADD COLUMN title TEXT NOT NULL DEFAULT '';
ALTER TABLE crews ADD COLUMN picture TEXT;
ALTER TABLE crews ADD COLUMN banner TEXT;
ALTER TABLE crews ADD COLUMN about TEXT NOT NULL DEFAULT '';
ALTER TABLE crews ADD COLUMN joining TEXT NOT NULL DEFAULT 'ask';   -- open | ask | code
ALTER TABLE crews ADD COLUMN hiring INTEGER NOT NULL DEFAULT 0;     -- looking for members
ALTER TABLE crews ADD COLUMN status TEXT NOT NULL DEFAULT 'live';   -- live | removed
ALTER TABLE crews ADD COLUMN members_n INTEGER NOT NULL DEFAULT 0;
UPDATE crews SET members_n = (SELECT COUNT(*) FROM crew_members WHERE crew_id = crews.id);
CREATE TABLE crew_requests (
  crew_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  note       TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  PRIMARY KEY (crew_id, user_id)
);

-- Playlists.
CREATE TABLE playlists (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  title      TEXT NOT NULL,
  about      TEXT NOT NULL DEFAULT '',
  cover      TEXT,
  official   INTEGER NOT NULL DEFAULT 0, -- the Deivox team's own
  open       INTEGER NOT NULL DEFAULT 1, -- 0 = only its owner sees it
  status     TEXT NOT NULL DEFAULT 'live',
  songs_n    INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX playlists_user ON playlists(user_id, updated_at);
CREATE INDEX playlists_official ON playlists(official, updated_at);
CREATE TABLE playlist_tracks (
  playlist_id TEXT NOT NULL,
  track_id    TEXT NOT NULL,
  position    INTEGER NOT NULL,
  added_at    INTEGER NOT NULL,
  PRIMARY KEY (playlist_id, track_id)
);
CREATE INDEX playlist_tracks_track ON playlist_tracks(track_id);

-- What the Deivox team has to say; the newest pinned one also shows over the feed.
CREATE TABLE news (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  title      TEXT NOT NULL,
  body       TEXT NOT NULL DEFAULT '',
  picture    TEXT,
  target     TEXT NOT NULL DEFAULT '',  -- contest:x_1 | battle:w_1 | track:t_1 | playlist:l_1 | beatday | clash
  pinned     INTEGER NOT NULL DEFAULT 0,
  status     TEXT NOT NULL DEFAULT 'live',
  created_at INTEGER NOT NULL
);
CREATE INDEX news_at ON news(status, created_at);

-- Career steps, and each week's four tasks (week:2026-W52), pay credits once;
-- checking in pays a little every day.
CREATE TABLE career_claims (
  user_id    TEXT NOT NULL,
  step       TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, step)
);
CREATE TABLE checkins (
  user_id TEXT NOT NULL,
  day     TEXT NOT NULL,
  streak  INTEGER NOT NULL,
  PRIMARY KEY (user_id, day)
);

-- A place in Hot paid for with credits earned by judging, beside the free
-- weekly push.
CREATE TABLE credit_pushes (
  id        TEXT PRIMARY KEY,
  user_id   TEXT NOT NULL,
  track_id  TEXT NOT NULL,
  starts_at INTEGER NOT NULL,
  ends_at   INTEGER NOT NULL
);
CREATE INDEX credit_pushes_live ON credit_pushes(ends_at);
CREATE INDEX credit_pushes_user ON credit_pushes(user_id, starts_at);

-- Chat: songs, beats and battles sent into a conversation, and a line per
-- conversation so the list doesn't read every message.
ALTER TABLE messages ADD COLUMN attach TEXT;       -- track:t_1 | beat:e_1 | battle:w_1 | playlist:l_1
ALTER TABLE messages ADD COLUMN liked INTEGER NOT NULL DEFAULT 0;   -- a heart from the one it went to
ALTER TABLE messages ADD COLUMN touched_at INTEGER NOT NULL DEFAULT 0;
UPDATE messages SET touched_at = created_at;
CREATE INDEX messages_touched ON messages(from_id, to_id, touched_at);
ALTER TABLE room_messages ADD COLUMN attach TEXT;
ALTER TABLE room_messages ADD COLUMN reply_to TEXT;
ALTER TABLE room_messages ADD COLUMN likes_n INTEGER NOT NULL DEFAULT 0;
-- When a line was written, liked or taken down: an open room asks only for
-- what was touched since it last looked.
ALTER TABLE room_messages ADD COLUMN touched_at INTEGER NOT NULL DEFAULT 0;
UPDATE room_messages SET touched_at = created_at;
CREATE INDEX room_messages_touched ON room_messages(room_id, touched_at);
CREATE TABLE room_message_likes (
  message_id TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (message_id, user_id)
);
ALTER TABLE rooms ADD COLUMN last_by TEXT;
ALTER TABLE rooms ADD COLUMN last_body TEXT NOT NULL DEFAULT '';
ALTER TABLE rooms ADD COLUMN members_n INTEGER NOT NULL DEFAULT 0;
ALTER TABLE rooms ADD COLUMN picture TEXT;
ALTER TABLE rooms ADD COLUMN official INTEGER NOT NULL DEFAULT 0;   -- the team's own rooms, first in the list
ALTER TABLE room_members ADD COLUMN muted INTEGER NOT NULL DEFAULT 0;
-- Everyone in a crew is in its room from now on, not from when they first open it.
INSERT OR IGNORE INTO room_members (room_id, user_id, role, joined_at, last_read_at)
  SELECT r.id, c.user_id, 'member', c.joined_at, c.joined_at FROM rooms r JOIN crew_members c ON c.crew_id = r.crew_id;
UPDATE rooms SET
  members_n = (SELECT COUNT(*) FROM room_members WHERE room_id = rooms.id),
  last_by = (SELECT user_id FROM room_messages WHERE room_id = rooms.id AND status = 'live' ORDER BY created_at DESC LIMIT 1),
  last_body = COALESCE((SELECT substr(body, 1, 120) FROM room_messages WHERE room_id = rooms.id AND status = 'live' ORDER BY created_at DESC LIMIT 1), '');
CREATE TABLE dm_threads (
  user_id   TEXT NOT NULL,
  other_id  TEXT NOT NULL,
  last_at   INTEGER NOT NULL,
  last_mine INTEGER NOT NULL,
  last_body TEXT NOT NULL,
  unread    INTEGER NOT NULL DEFAULT 0,
  request   INTEGER NOT NULL DEFAULT 0, -- 1 = from someone you aren't connected to, waiting for a yes; 2 = turned down
  muted     INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, other_id)
);
CREATE INDEX dm_threads_user ON dm_threads(user_id, last_at);
INSERT INTO dm_threads (user_id, other_id, last_at, last_mine, last_body, unread)
  SELECT me, other, at, mine, substr(body, 1, 120),
         (SELECT COUNT(*) FROM messages u WHERE u.to_id = me AND u.from_id = other AND u.read_at IS NULL AND u.status = 'live')
    FROM (
      SELECT me, other, at, mine, body, ROW_NUMBER() OVER (PARTITION BY me, other ORDER BY at DESC) n FROM (
        SELECT from_id me, to_id other, created_at at, 1 mine, body FROM messages WHERE status = 'live'
        UNION ALL
        SELECT to_id me, from_id other, created_at at, 0 mine, body FROM messages WHERE status = 'live'
      )
    ) WHERE n = 1;
CREATE INDEX messages_unread ON messages(to_id, from_id) WHERE read_at IS NULL;

-- Two rooms so the public list isn't empty on day one, run by the first admin.
INSERT INTO rooms (id, kind, name, topic, owner_id, status, created_at, last_at, members_n, official)
  SELECT 'm_public', 'public', 'Public chat', 'Talk about anything', id, 'live', created_at, created_at, 1, 1
    FROM users WHERE role = 'admin' ORDER BY created_at LIMIT 1;
INSERT INTO rooms (id, kind, name, topic, owner_id, status, created_at, last_at, members_n, official)
  SELECT 'm_collabs', 'public', 'Collabs', 'Find someone to make a song with', id, 'live', created_at, created_at, 1, 1
    FROM users WHERE role = 'admin' ORDER BY created_at LIMIT 1;
INSERT INTO room_members (room_id, user_id, role, joined_at, last_read_at)
  SELECT id, owner_id, 'owner', created_at, created_at FROM rooms WHERE id IN ('m_public', 'm_collabs');

-- Results that are the same for everyone, kept for a few minutes.
CREATE TABLE cache (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL,
  until INTEGER NOT NULL
);
