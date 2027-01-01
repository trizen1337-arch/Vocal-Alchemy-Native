-- A parent's yes by email, and the open rooms for 13 to 17 (docs/age-access/TURN-ON.md). Nothing writes here until YOUNG_ACCOUNTS is on.
-- In young_people, code_hash and code_until are now the link that was mailed. parent_id, checked_by and checked_at are no longer used.
ALTER TABLE young_people ADD COLUMN parent_hash TEXT;                                                   -- the parent's address, scrambled with a key; the address itself isn't kept
ALTER TABLE young_people ADD COLUMN may_chat INTEGER NOT NULL DEFAULT 0 CHECK (may_chat IN (0, 1));
-- Addresses whose owner said that they aren't a parent here. Scrambled the same way, and never written to again.
CREATE TABLE young_mail_no (
  hash TEXT PRIMARY KEY,
  at   INTEGER NOT NULL
);
