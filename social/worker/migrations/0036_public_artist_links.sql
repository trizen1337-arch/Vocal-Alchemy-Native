-- Existing profiles stay in their previous audience until the artist opts in.
ALTER TABLE users ADD COLUMN public_profile INTEGER NOT NULL DEFAULT 0 CHECK (public_profile IN (0, 1));
