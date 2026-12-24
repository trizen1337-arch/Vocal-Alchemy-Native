-- Passwords: people sign in with their handle and a password, as anywhere
-- else. Stored as PBKDF2-SHA256 with a salt per account; never in plain text.
ALTER TABLE users ADD COLUMN password_hash TEXT;

-- Failed sign-ins, so guessing a password is slow.
CREATE TABLE login_failures (
  handle TEXT NOT NULL COLLATE NOCASE,
  at     INTEGER NOT NULL
);
CREATE INDEX login_failures_handle ON login_failures(handle, at);

-- A one-time window, opened by the site's owner from Cloudflare, in which an
-- account that has no password yet can set one from the app.
CREATE TABLE password_claims (
  user_id    TEXT PRIMARY KEY,
  expires_at INTEGER NOT NULL
);
