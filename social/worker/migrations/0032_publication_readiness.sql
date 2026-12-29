CREATE TABLE community_rules_acceptances (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  version TEXT NOT NULL,
  accepted_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, version)
);

ALTER TABLE users ADD COLUMN play_reviewer INTEGER NOT NULL DEFAULT 0;
