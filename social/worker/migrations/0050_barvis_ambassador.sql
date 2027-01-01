-- A system principal has no credentials or membership in users. Never adopt an existing handle.
CREATE TABLE ambassador_identity (
  id TEXT PRIMARY KEY CHECK(id = 'system_barvis'),
  handle TEXT UNIQUE COLLATE NOCASE NOT NULL CHECK(handle = 'BARVIS')
);
-- Fail preflight on collision rather than taking a member's identity.
INSERT INTO ambassador_identity SELECT CASE WHEN EXISTS(SELECT 1 FROM users WHERE handle='BARVIS' OR id='system_barvis')
  THEN 'collision' ELSE 'system_barvis' END,'BARVIS';
ALTER TABLE tracks ADD COLUMN ambassador_first INTEGER;
CREATE UNIQUE INDEX ambassador_first_share ON tracks(user_id) WHERE ambassador_first=1;
CREATE TRIGGER reserve_barvis_insert BEFORE INSERT ON users WHEN lower(NEW.handle) = 'barvis'
BEGIN SELECT RAISE(ABORT, 'reserved handle'); END;
CREATE TRIGGER reserve_barvis_rename BEFORE UPDATE OF handle ON users WHEN lower(NEW.handle) = 'barvis'
BEGIN SELECT RAISE(ABORT, 'reserved handle'); END;

-- Never store DM text or a member's name. Deleted/withdrawn greetings retain their claim.
CREATE TABLE ambassador_events (
  member TEXT NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('welcome','first')),
  track TEXT, variant INTEGER NOT NULL DEFAULT 0, at INTEGER NOT NULL,
  seen INTEGER NOT NULL DEFAULT 0, muted INTEGER NOT NULL DEFAULT 0, withdrawn INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY(member,kind)
);
CREATE UNIQUE INDEX ambassador_track ON ambassador_events(track) WHERE track IS NOT NULL;
-- Previously published songs may already have lost a public link. Do not congratulate returning artists.
INSERT OR IGNORE INTO ambassador_events(member,kind,at,withdrawn)
SELECT user_id,'first',MIN(live_at),1 FROM tracks WHERE live_at IS NOT NULL AND kind='song'
  AND battle_only=0 AND is_calibration=0 GROUP BY user_id;
CREATE TRIGGER ambassador_erase AFTER UPDATE OF deleted ON users WHEN NEW.deleted=1
BEGIN DELETE FROM ambassador_events WHERE member=NEW.id; END;
