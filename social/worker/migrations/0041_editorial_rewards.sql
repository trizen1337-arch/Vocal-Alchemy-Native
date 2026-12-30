-- No active policies are seeded. Balances continue to follow credit_ledger.
CREATE TABLE editorial_reward_policy (
  kind TEXT PRIMARY KEY CHECK (kind IN ('review', 'judge')),
  enabled INTEGER NOT NULL CHECK (enabled IN (0, 1)),
  credits_per_award INTEGER NOT NULL CHECK (credits_per_award > 0),
  daily_user_cap INTEGER NOT NULL CHECK (daily_user_cap >= credits_per_award),
  daily_total_cap INTEGER NOT NULL CHECK (daily_total_cap >= daily_user_cap)
);

CREATE INDEX editorial_credit_day ON credit_ledger(reason, day)
  WHERE reason IN ('editorial_review', 'editorial_judge');
