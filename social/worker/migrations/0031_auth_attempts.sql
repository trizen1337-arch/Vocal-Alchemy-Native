-- Keep the existing rolling-window table and allow each request to release
-- only its own reservations after success. Old rows expire as before.
ALTER TABLE login_failures ADD COLUMN attempt_id TEXT;
CREATE INDEX login_failures_attempt ON login_failures(attempt_id) WHERE attempt_id IS NOT NULL;
