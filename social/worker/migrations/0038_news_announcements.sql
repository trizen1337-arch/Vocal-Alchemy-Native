ALTER TABLE news ADD COLUMN formatted_body TEXT;
ALTER TABLE news ADD COLUMN link TEXT NOT NULL DEFAULT '';
ALTER TABLE news ADD COLUMN release_code INTEGER;
-- Keep the key even on removed posts so redelivered releases stay withdrawn.
CREATE UNIQUE INDEX news_release_code ON news(release_code);
