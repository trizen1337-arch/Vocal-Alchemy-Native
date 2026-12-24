-- Two things before strangers are let in: a ledger of every stored file, so
-- the storage caps can't be passed, and safer accounts.

-- Every object in R2, written down before it is stored. kept = 0 while an
-- upload is under way; one that never finishes is swept up and its space
-- given back.
CREATE TABLE files (
  key        TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  kind       TEXT NOT NULL,            -- song | preview | beat | picture | collab | contest
  bytes      INTEGER NOT NULL,
  kept       INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE INDEX files_user ON files(user_id);
CREATE INDEX files_held ON files(created_at) WHERE kept = 0;
-- The same, added up: one row for the whole site ('*') and one per person. A
-- new file is let in by a statement that checks both and adds to both.
CREATE TABLE usage (
  who   TEXT PRIMARY KEY,
  bytes INTEGER NOT NULL DEFAULT 0
);
INSERT INTO files (key, user_id, kind, bytes, kept, created_at)
  SELECT audio_key, user_id, 'song', bytes, 1, created_at FROM tracks WHERE audio_key IS NOT NULL;
-- A preview's size wasn't written down before, so each counts as the most it could be.
INSERT INTO files (key, user_id, kind, bytes, kept, created_at)
  SELECT preview_key, user_id, 'preview', 2097152, 1, created_at FROM tracks WHERE preview_key IS NOT NULL;
INSERT INTO files (key, user_id, kind, bytes, kept, created_at)
  SELECT key, user_id, 'collab', bytes, 1, created_at FROM collab_files;
INSERT INTO usage (who, bytes) SELECT '*', COALESCE(SUM(bytes), 0) FROM files;
INSERT INTO usage (who, bytes) SELECT user_id, SUM(bytes) FROM files GROUP BY user_id;
-- What a moderator takes down leaves storage a month later.
ALTER TABLE tracks ADD COLUMN removed_at INTEGER;
ALTER TABLE beats ADD COLUMN removed_at INTEGER;

-- The owner's account: the first admin's. Nobody can ban, reset or demote it,
-- and only the owner makes other admins.
ALTER TABLE users ADD COLUMN owner INTEGER NOT NULL DEFAULT 0;
UPDATE users SET owner = 1 WHERE id = (SELECT id FROM users WHERE role = 'admin' ORDER BY created_at LIMIT 1);

-- Two-step sign-in with an authenticator app.
ALTER TABLE users ADD COLUMN totp_secret TEXT;
ALTER TABLE users ADD COLUMN totp_on INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN totp_step INTEGER NOT NULL DEFAULT 0;   -- the last code used; none works twice

-- Phones that are signed in, by name, and when each last gave the password.
ALTER TABLE sessions ADD COLUMN id TEXT;
ALTER TABLE sessions ADD COLUMN device TEXT NOT NULL DEFAULT '';
ALTER TABLE sessions ADD COLUMN confirmed_at INTEGER NOT NULL DEFAULT 0;
UPDATE sessions SET id = substr(token_hash, 1, 16);

-- A window that let anyone who knew the handle set a password is no longer a
-- thing: every reset needs its code.
DELETE FROM password_claims WHERE code_hash IS NULL;
