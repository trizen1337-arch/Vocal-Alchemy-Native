-- started_at now records the first admission. Keep legacy timestamps and use a
-- separate, monotonically increasing generation to fence each processing claim.
ALTER TABLE barvis_notes ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE barvis_notes ADD COLUMN checkpoints TEXT NOT NULL DEFAULT '{}';
ALTER TABLE barvis_notes ADD COLUMN heard_for TEXT NOT NULL DEFAULT '';

-- Remember starts independently of reviews. Account deletion erases its review
-- rows and must not replenish the site's daily allowance.
ALTER TABLE ai_days ADD COLUMN review_starts INTEGER NOT NULL DEFAULT 0;

INSERT INTO ai_days (day, review_starts)
  SELECT date(started_at / 1000, 'unixepoch'), COUNT(*) FROM barvis_notes
    WHERE started_at IS NOT NULL GROUP BY 1
  ON CONFLICT (day) DO UPDATE SET review_starts = excluded.review_starts;

CREATE TRIGGER barvis_count_start AFTER UPDATE OF started_at ON barvis_notes
WHEN OLD.started_at IS NULL AND NEW.started_at IS NOT NULL
BEGIN
  INSERT INTO ai_days (day, review_starts) VALUES (date(NEW.started_at / 1000, 'unixepoch'), 1)
    ON CONFLICT (day) DO UPDATE SET review_starts = review_starts + 1;
END;
