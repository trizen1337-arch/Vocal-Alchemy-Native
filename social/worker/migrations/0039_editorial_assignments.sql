CREATE TABLE editorial_assignments (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,
  key TEXT NOT NULL,
  enabled INTEGER NOT NULL CHECK (enabled IN (0, 1)),
  PRIMARY KEY (user_id, kind, key),
  CHECK (
    (kind = 'permission' AND key IN ('reviewer', 'judge', 'curator')) OR
    (kind = 'title' AND key IN ('founding_reviewer', 'founding_judge', 'founding_curator'))
  )
);
