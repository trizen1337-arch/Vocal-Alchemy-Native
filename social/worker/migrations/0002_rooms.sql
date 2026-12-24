-- Chat rooms: public rooms anyone signed in can join, private rooms by
-- invitation, and one room per crew. Direct messages stay in `messages`.
CREATE TABLE rooms (
  id         TEXT PRIMARY KEY,
  kind       TEXT NOT NULL,              -- public | private | crew
  name       TEXT NOT NULL,
  topic      TEXT NOT NULL DEFAULT '',
  owner_id   TEXT NOT NULL,
  crew_id    TEXT,                       -- for kind = crew
  status     TEXT NOT NULL DEFAULT 'live', -- live | removed
  created_at INTEGER NOT NULL,
  last_at    INTEGER NOT NULL
);
CREATE INDEX rooms_kind ON rooms(kind, status, last_at);
CREATE UNIQUE INDEX rooms_crew ON rooms(crew_id) WHERE crew_id IS NOT NULL;

CREATE TABLE room_members (
  room_id      TEXT NOT NULL,
  user_id      TEXT NOT NULL,
  role         TEXT NOT NULL DEFAULT 'member', -- owner | mod | member
  joined_at    INTEGER NOT NULL,
  last_read_at INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (room_id, user_id)
);
CREATE INDEX room_members_user ON room_members(user_id);

CREATE TABLE room_messages (
  id         TEXT PRIMARY KEY,
  room_id    TEXT NOT NULL,
  user_id    TEXT NOT NULL,
  body       TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'live', -- live | hidden | removed
  created_at INTEGER NOT NULL
);
CREATE INDEX room_messages_room ON room_messages(room_id, created_at);
CREATE INDEX room_messages_user ON room_messages(user_id, created_at);
