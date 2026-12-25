-- Paying on the website, judge sessions with a promise, and Deivox Radio.

-- What someone set out to buy. A line is made before they go to pay; only the
-- payment company's signed word turns it into "paid".
CREATE TABLE orders (
  id          TEXT PRIMARY KEY,
  user_id     TEXT NOT NULL,
  item        TEXT NOT NULL,            -- member | credits_200 ...
  cents       INTEGER NOT NULL,
  credits     INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'open', -- open | paid | refunded
  test        INTEGER NOT NULL DEFAULT 0,
  checkout    TEXT,                     -- the payment company's numbers for it
  payment     TEXT,
  created_at  INTEGER NOT NULL,
  paid_at     INTEGER,
  refunded_at INTEGER
);
CREATE INDEX orders_user ON orders(user_id, created_at);
CREATE INDEX orders_payment ON orders(payment) WHERE payment IS NOT NULL;

-- A membership that renews by itself.
CREATE TABLE subscriptions (
  id         TEXT PRIMARY KEY,          -- the payment company's
  user_id    TEXT NOT NULL,
  customer   TEXT NOT NULL,
  status     TEXT NOT NULL,             -- on | ending | ended
  paid_until INTEGER NOT NULL DEFAULT 0,
  test       INTEGER NOT NULL DEFAULT 0, -- from trying it out; the real keys know nothing of it
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX subscriptions_user ON subscriptions(user_id);
CREATE INDEX subscriptions_customer ON subscriptions(customer);

-- What was already acted on: an order paid, a month paid, money that went
-- back. The payment company tells of things more than once.
CREATE TABLE pay_events (
  id TEXT PRIMARY KEY,
  at INTEGER NOT NULL
);

-- So many judges by then, or credits back for the ones that are missing.
CREATE TABLE hearings (
  id         TEXT PRIMARY KEY,
  user_id    TEXT NOT NULL,
  track_id   TEXT NOT NULL,
  wants      INTEGER NOT NULL,
  got        INTEGER NOT NULL DEFAULT 0,
  each       INTEGER NOT NULL,          -- credits paid for each judge
  status     TEXT NOT NULL DEFAULT 'open', -- open | full | short
  created_at INTEGER NOT NULL,
  due_at     INTEGER NOT NULL,
  settled_at INTEGER
);
CREATE UNIQUE INDEX hearings_open ON hearings(track_id) WHERE status = 'open';
CREATE INDEX hearings_user ON hearings(user_id, created_at);
CREATE TRIGGER hearing_heard AFTER INSERT ON judgments WHEN NEW.calibration = 0 BEGIN
  UPDATE hearings SET got = got + 1 WHERE track_id = NEW.track_id AND status = 'open' AND got < wants;
END;

-- What the team picked for the radio.
CREATE TABLE radio (
  track_id TEXT PRIMARY KEY,
  added_by TEXT NOT NULL,
  note     TEXT NOT NULL DEFAULT '',
  added_at INTEGER NOT NULL
);

-- Radio plays are plays, but the team's taste is no reason to climb a chart.
-- Beside the triggers that are there, so counting never stops for a moment.
CREATE TRIGGER plays_radio_in AFTER INSERT ON plays WHEN NEW.source = 'radio' BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n + 1 WHERE id = NEW.track_id;
END;
CREATE TRIGGER plays_radio_out AFTER DELETE ON plays WHEN OLD.source = 'radio' BEGIN
  UPDATE tracks SET boost_plays_n = boost_plays_n - 1 WHERE id = OLD.track_id;
END;
