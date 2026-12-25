-- Mods, and a record of what the team does.

-- Until when someone can listen but not post or write.
ALTER TABLE users ADD COLUMN muted_until INTEGER NOT NULL DEFAULT 0;

-- Whom it was about, and how the thing stood before, so it can be put back.
ALTER TABLE mod_actions ADD COLUMN person_id TEXT;
ALTER TABLE mod_actions ADD COLUMN was TEXT;
CREATE INDEX mod_actions_person ON mod_actions(person_id, created_at);
CREATE INDEX mod_actions_target ON mod_actions(target_type, target_id, created_at);
CREATE INDEX mod_actions_at ON mod_actions(created_at);
