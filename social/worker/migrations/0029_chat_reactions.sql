-- Hearts stay in their existing stores for old clients.
CREATE TABLE chat_reactions (
  scope TEXT NOT NULL CHECK(scope IN ('dm','room')),
  message_id TEXT NOT NULL,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  emoji TEXT NOT NULL,
  PRIMARY KEY(scope,message_id,emoji,user_id)
);
CREATE INDEX chat_reactors ON chat_reactions(user_id);
CREATE TRIGGER dm_reaction_cleanup AFTER DELETE ON messages BEGIN
  DELETE FROM chat_reactions WHERE scope='dm' AND message_id=OLD.id;
END;
CREATE TRIGGER room_reaction_cleanup AFTER DELETE ON room_messages BEGIN
  DELETE FROM chat_reactions WHERE scope='room' AND message_id=OLD.id;
END;
