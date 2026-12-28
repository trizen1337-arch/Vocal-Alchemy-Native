-- What Barvis has taken of Cloudflare's free AI share on a day (ai.js). He stops
-- before it is used up, so that nothing is ever billed.
CREATE TABLE ai_days (
  day    TEXT PRIMARY KEY,
  hears  REAL NOT NULL DEFAULT 0,
  writes REAL NOT NULL DEFAULT 0
);
