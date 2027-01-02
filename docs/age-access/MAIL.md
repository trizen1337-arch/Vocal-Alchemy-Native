# Sending Deivox's mail with Cloudflare

**Beta 8 decision update (Jan 2):** founder approves 13–17 enrollment for eligible jurisdictions, conditional on passing safety, sender, moderation and Play gates. See [final candidate handoff](../beta8-release/FINAL-CANDIDATE.md). The historical steps below describe prior setup, not current activation authority.

Chosen by the owner on Jan 1, 2027. That was the choice of a way, not a yes to change DNS or switch anything on. The owner bought `deivox.win` at Cloudflare the same day. At 13:10 UTC they said yes to steps 2 and 3, the records and the test server. Step 4, live, isn't done and has no yes.

The account's sending limits allowed any recipient on Jan 1, which fits the paid plan.

**What stays as it is:** the website and the server keep their `workers.dev` addresses. `SITE_URL`, `GOOGLE_REDIRECT_URI`, routes and custom domains are not touched. `deivox.win` is only what stands after the @.

## 1. The address (done)

`deivox.win`, bought at Cloudflare in the account Deivox runs in, so its DNS is there. It renews by itself. **The owner has to confirm Cloudflare's email within 14 days**, by Jan 15, or the address can be suspended.

## 2. Let it send (done Jan 1, 13:11 UTC)

Added, ready, and Email preview is off (read back). What was done:

Use `mail.deivox.win`, not `deivox.win` itself. Mailboxes at `deivox.win` stay possible later.

1. Previewed on Jan 1 (`POST /zones/{zone}/email/sending/subdomains/preview` with `{"name":"mail.deivox.win"}`, which adds nothing): six records, and the address had none to clash with.

   | Record | Where | For |
   | --- | --- | --- |
   | MX, three | `cf-bounce.mail.deivox.win` | mail that comes back |
   | TXT (SPF) | `cf-bounce.mail.deivox.win` | who may send |
   | TXT (DKIM) | `cf-bounce._domainkey.mail.deivox.win` | the signature |
   | TXT (DMARC) | `_dmarc.mail.deivox.win`, `p=reject` | what fails is refused |

2. `POST /zones/{zone}/email/sending/subdomains` with the same body adds it. In the dashboard: Compute > Email Service > Email Sending > Onboard Domain.
3. `GET .../subdomains/{id}/dns/status` until it is ready.
4. **Before the first mail, switch off Email preview:** `PATCH .../subdomains/{id}` with `{"preview_enabled": false}`, then `GET` it and look. New addresses have it on, and it keeps every mail whole for about seven days. Ours hold sign-up codes and the links that decide for a parent.

Cloudflare still keeps the recipient, the subject and the outcome, for 31 days by its metrics page. `/privacy` says so once mail is on.

## 3. The test server first

**Up since Jan 1, 13:50 UTC.** Since 23:35 UTC server version a066838b and website 9f19a159 (`claude/deivox-staging-site`, both built from eb9bb553, with the new teen look and the lessons), database at `0051`. Before that it ran Beta 8: to go back, deploy server version 0a965754 and set `SITE` of `deivox-staging` to b701ec57. Migrations stay, Beta 8 doesn't mind them. The copying schedule is off again (checked at 23:40 UTC). A schedule that was just switched on took eleven minutes to start.

How it was set up:

In `social/worker/wrangler.staging.toml`:

```toml
# under [vars]
MAIL_FROM = "hello@mail.deivox.win"
YOUNG_ACCOUNTS = "13_15,16_17"

[[send_email]]
name = "MAIL"
allowed_sender_addresses = ["hello@mail.deivox.win"]
```

1. Apply `0050` and `0051` to `deivox-social-staging`, which was at `0049` on Jan 1, then put up this server and website there, with `--config wrangler.staging.toml` and `--config wrangler.staging.jsonc`.
2. `/v1/enrollment` should say `email`, and `/privacy` should name the mail.
3. The test server has `OPEN_SIGNUPS = "false"`. Use an invite code, or open it for the test.
4. Join by email with an address you can open. Then do the phone test in `TURN-ON.md`.
5. Look where the mail lands, in Gmail and in one other service. The sender is at `deivox.win`, a new address with a less usual ending, and the link goes to `workers.dev`. A spam filter may not like either. If it lands in spam, moving the website to `deivox.win` is the likely cure. That is a change of its own, with Google's sign-in address in it.
6. Only write to real mailboxes. Mail to made-up ones counts against the account.

## 4. Live (needs its own yes)

The same two parts in `wrangler.toml`, without `YOUNG_ACCOUNTS`. **The moment `MAIL` is there, "Continue with email" shows for grown-ups.** Teens stay out until `YOUNG_ACCOUNTS` is set, which needs a yes of its own.

To switch it off: take `MAIL_FROM` away and put the server up again. The email button goes, no new teens come in, and those who joined by email can still sign in with their password.

## When a mail doesn't go out

People read "The mail didn't go out. Try again in a while". The log has Cloudflare's code and never the address.

| Code | Means |
| --- | --- |
| `E_SENDER_DOMAIN_NOT_AVAILABLE`, `E_EMAIL_SENDING_NOT_READY` | step 2 isn't finished |
| `E_SENDER_NOT_VERIFIED` | `MAIL_FROM` isn't in `allowed_sender_addresses` |
| `E_RECIPIENT_PLAN_RESTRICTED` | the account isn't on Workers Paid |
| `E_RECIPIENT_SUPPRESSED` | mail to them came back before, or they reported it |
| `E_DAILY_LIMIT_EXCEEDED` | 200 mails a day on Jan 1, 2027 (`GET /accounts/{account}/email/sending/limits`), for the test and live servers together. Enough for a start, not for a rush. Ask for more under Manage account > Settings > Limits |

Read on Jan 1, 2027 in Cloudflare's Email Service docs (limits, send bindings, Workers API, logs, metrics) and its API description.
