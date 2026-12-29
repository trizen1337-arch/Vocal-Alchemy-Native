ALTER TABLE google_flows ADD COLUMN beta_email TEXT;
ALTER TABLE google_flows ADD COLUMN beta_requested INTEGER NOT NULL DEFAULT 0;

CREATE TABLE play_beta_pool (
  singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
  capacity INTEGER NOT NULL CHECK (capacity BETWEEN 1 AND 10000),
  external_seats INTEGER NOT NULL CHECK (external_seats >= 0),
  inventory_ready INTEGER NOT NULL CHECK (inventory_ready IN (0, 1))
);
INSERT INTO play_beta_pool VALUES (1, 100, 0, 0);

CREATE TABLE play_beta_entries (
  email TEXT PRIMARY KEY,
  user_id TEXT UNIQUE REFERENCES users(id) ON DELETE SET NULL,
  status TEXT NOT NULL CHECK(status IN ('pending', 'approved', 'enrolled', 'declined', 'withdrawn', 'waitlisted')),
  holds_seat INTEGER NOT NULL DEFAULT 0 CHECK(holds_seat IN (0, 1)),
  consent_at INTEGER,
  updated_at INTEGER NOT NULL
);
