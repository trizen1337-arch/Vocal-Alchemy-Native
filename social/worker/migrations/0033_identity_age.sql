ALTER TABLE users ADD COLUMN age_band TEXT NOT NULL DEFAULT 'unknown'
  CHECK (age_band IN ('unknown', 'under_13', '13_15', '16_17', 'adult'));
ALTER TABLE users ADD COLUMN age_hold INTEGER NOT NULL DEFAULT 0 CHECK (age_hold IN (0, 1));
ALTER TABLE users ADD COLUMN age_source TEXT;
ALTER TABLE users ADD COLUMN age_recorded_at INTEGER;
ALTER TABLE users ADD COLUMN google_subject TEXT;
CREATE UNIQUE INDEX users_google_subject ON users(google_subject) WHERE google_subject IS NOT NULL;

CREATE TABLE google_flows (
  state TEXT PRIMARY KEY,
  verifier_hash TEXT NOT NULL,
  pkce TEXT NOT NULL,
  nonce TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  link_session TEXT,
  claimed INTEGER NOT NULL DEFAULT 0,
  subject TEXT
);
CREATE INDEX google_flows_expiry ON google_flows(expires_at);

-- Written by server-side platform adapters only. Keep one coarse observation
-- per provider without retaining a device identifier or a signed payload.
CREATE TABLE account_age_signals (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  provider TEXT NOT NULL,
  band TEXT NOT NULL CHECK (band IN ('under_13', '13_15', '16_17', 'adult')),
  observed_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, provider)
);
