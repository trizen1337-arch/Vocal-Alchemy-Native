-- What somebody came for: to listen, to make music, or both. Asked when they
-- join, changed in Settings, and seen by nobody else. Whoever is here already
-- makes music, so nothing changes for them.
ALTER TABLE users ADD COLUMN here_for TEXT NOT NULL DEFAULT 'make' CHECK (here_for IN ('listen', 'make', 'both'));
