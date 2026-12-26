# Opening the shop

Membership for $3.99 a month and credits, sold on the website and paid on a page of Stripe's. Nothing is sold in the
Android app, and it has no prices and no link to where they are: that is what keeps Google Play's payment rules out of it.

## What only the owner can do

1. Turn on two-step sign-in (Me, Settings, Sign-in and safety). The shop opens
   without it (the owner's choice, December 25, 2026), but whoever gets into that account can give out credits and roles.
2. Stripe: make an account for Deivox alone, with Deivox's own email address (the owner's choice, December 25, 2026).
   Theatrum Mundi keeps the one it has. Set the public name and the statement text to Deivox. Test keys work right away;
   for real payments Stripe first wants to know who you are and which bank account to pay out to. Before each step below,
   look at the account's name in the top left corner: a browser may still be signed in to the game's.
   The game's own web shop is off since that day (`WEB_CHECKOUT_ENABLED`, on the game's Worker) and has nothing to do with
   Deivox's any more.
3. In Stripe, make a restricted key that may **write** Checkout Sessions, Subscriptions and Customer portal, and **read**
   Charges. Nothing more. This link has them ticked:
   https://dashboard.stripe.com/apikeys/create?name=Deivox&permissions%5B%5D=rak_checkout_session_write&permissions%5B%5D=rak_subscription_write&permissions%5B%5D=rak_customer_portal_write&permissions%5B%5D=rak_charge_read
4. In Stripe, Webhooks: add `https://deivox-social.risingsunresell.workers.dev/v1/stripe` with these events and the
   "snapshot" format:
   `checkout.session.completed`, `checkout.session.async_payment_succeeded`, `invoice.paid`,
   `customer.subscription.updated`, `customer.subscription.deleted`, `charge.refunded`, `charge.dispute.created`,
   `invoice.payment_failed`, `radar.early_fraud_warning.created`.
5. In Cloudflare: Workers, `deivox-social`, Settings, Variables and secrets. Add two **secrets**:
   - `STRIPE_KEY`: the restricted key
   - `STRIPE_WEBHOOK_SECRET`: what Stripe shows for that webhook, it starts with `whsec_`

   `SELLER_NAME` (Trizen Studios, on the terms page) and `SITE_URL` are there since December 25, 2026.
6. In Stripe's settings: turn on the customer portal, set what stands on people's card statements, and turn on receipts.

The keys go from Stripe to Cloudflare. They never belong in a chat, a file or this repository.

## Trying it first

With a **test** key (`rk_test_…` or `sk_test_…`) and the webhook secret of Stripe's test mode, the shop opens for the owner
alone, whatever `PAYMENTS_ENABLED` says. Stripe's test card 4242 4242 4242 4242 pays with no money. The money page in the
app (Me, the shield, Money) shows what is still missing.

`PAYMENTS_ENABLED` has been `true` on the live server since December 25, 2026. So the live key is the last step: as soon as
it is in, with the rest above done, the shop is open to everyone. Put the test key in first.

## What it does

- An order is written down before anyone pays. Only a message with Stripe's signature, not older than five minutes, gives
  anything out, and each order, month and refund counts once, however often Stripe tells of it.
- Renewing stops with one tap on the shop page. What is paid stays until it's over.
- A refund, or a payment the card's owner takes back, takes the credits that are still there, or that month. A part
  of the money takes a matching part.
- A member hears when their card fails, and the owner when a bank says that a card may be stolen.
- Stripe's Managed Payments, on by default in new accounts, is turned off for each payment.
- Deleting an account stops its membership at Stripe first. If Stripe can't be reached, nothing is deleted.
- Weeks of membership paid with credits come on top of paid months; neither eats the other.

## What it costs

Stripe takes 2.9% and 30 cents a payment, and 0.7% more on the monthly one. Of $3.99 about $3.55 arrives, of $1.99 about $1.63,
of $4.99 about $4.55, of $9.99 about $9.40. That's before taxes.

## Before the switch

- **Contests with prizes worth money.** Stripe doesn't take businesses that run contests or games of skill for money or
  things. While the shop runs on Stripe, let contests pay credits and crowns. For "a studio day" ask Stripe first.
- **Sales tax.** Some states tax digital goods. Stripe Tax can work it out for 0.5%, or their Managed Payments takes all
  of it over for 3.5%.
- **The terms.** `/terms` is written to be honest and easy to read, not by a lawyer. It promises refunds within 14 days
  for credits nobody spent and a month hardly used. Read it, and let someone who knows the law read it too.
- **Another shop on the same Stripe account.** That works: the two leave each other's payments, refunds and disputes
  alone, and `shop.test.js` holds Deivox to it. The webhook needs its own secret either way. A key saved in Cloudflare for
  another server can't be read back, so Deivox needs a key of its own too.
