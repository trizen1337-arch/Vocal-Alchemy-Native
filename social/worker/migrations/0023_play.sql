-- Buying in the app from Google Play. An order is an order wherever it was
-- paid; what Google calls it stands beside it.
ALTER TABLE orders ADD COLUMN via TEXT NOT NULL DEFAULT 'card';            -- card | play
ALTER TABLE subscriptions ADD COLUMN via TEXT NOT NULL DEFAULT 'card';
ALTER TABLE subscriptions ADD COLUMN checked_at INTEGER NOT NULL DEFAULT 0; -- when Google was last asked about it
CREATE INDEX subscriptions_play ON subscriptions(checked_at) WHERE via = 'play' AND status != 'ended';

-- Every purchase a phone has told of, by Google's own name for it. [finished]:
-- Google knows that it was handed over. What isn't finished in three days,
-- Google pays back.
CREATE TABLE play_purchases (
  token      TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  order_id   TEXT NOT NULL,
  product    TEXT NOT NULL,
  finished   INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE INDEX play_unfinished ON play_purchases(created_at) WHERE finished = 0;
