-- How much of an order's price went back so far, in cents: a part of the money
-- takes a matching part of what it bought.
ALTER TABLE orders ADD COLUMN back_cents INTEGER NOT NULL DEFAULT 0;
UPDATE orders SET back_cents = cents WHERE status = 'refunded';
