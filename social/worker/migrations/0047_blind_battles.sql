-- A call to battle can be blind: nobody hears its verse until somebody has answered. Only a column that is off for
-- every battle there is, and two indexes. A Worker from before this runs on it as it did.
ALTER TABLE battles ADD COLUMN blind INTEGER NOT NULL DEFAULT 0;
CREATE INDEX battles_by_track ON battles(by_track);
CREATE INDEX battles_to_track ON battles(to_track);
