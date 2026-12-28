-- Independent pilot grant. Never changes a standard membership or public profile.
ALTER TABLE users ADD COLUMN barvis_plus_until INTEGER NOT NULL DEFAULT 0;
