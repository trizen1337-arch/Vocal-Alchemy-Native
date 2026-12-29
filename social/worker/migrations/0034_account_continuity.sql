-- Email is a private alternate identifier for the existing user row.
ALTER TABLE users ADD COLUMN verified_email TEXT;
ALTER TABLE users ADD COLUMN email_password_hash TEXT;
CREATE UNIQUE INDEX users_verified_email ON users(verified_email) WHERE verified_email IS NOT NULL;
ALTER TABLE google_flows ADD COLUMN verified_email TEXT;
