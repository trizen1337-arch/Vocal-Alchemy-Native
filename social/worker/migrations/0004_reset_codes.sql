-- Reset codes: an admin makes a one-time code for someone who forgot their
-- password and passes it on; the code sets a new password once.
ALTER TABLE password_claims ADD COLUMN code_hash TEXT;
