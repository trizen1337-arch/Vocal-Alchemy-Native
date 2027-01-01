-- Joining by email (docs/joining.md). One code at a time for an address, which stands here only as it is scrambled with a key.
CREATE TABLE email_codes (
  hash       TEXT PRIMARY KEY,
  code_hash  TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  tries      INTEGER NOT NULL DEFAULT 0
);
