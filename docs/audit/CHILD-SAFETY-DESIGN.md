# Child safety: reports, evidence and filing (design, C-009 phase A7)

A design, not code. Nothing in here is built or live. It closes PR-003 once the owner has chosen (section 7) and it is built.
Read on 2026-12-29. A careful reading of the law, not legal advice.

## 1. What is required, and what isn't settled

From 18 U.S.C. 2258A, `uscode.house.gov`, text current through Public Law 119-162 (Dec 17, 2026):

| | Rule | Where |
| --- | --- | --- |
| Confirmed | With **actual knowledge** of apparent child sexual abuse material, enticement or child sex trafficking, a provider **shall** report to NCMEC's CyberTipline "as soon as reasonably possible" | (a)(1)(A)(i), (a)(2)(A) |
| Confirmed | It **may** report what looks planned or imminent | (a)(1)(A)(ii), (a)(2)(B) |
| Confirmed | What goes in is at the provider's own judgment: who, when (with time zone), where, the material, the whole conversation | (b) |
| Confirmed | A finished report counts as a request to keep its contents for **1 year** from the day it is sent; keeping longer is allowed | (h)(1), (h)(5) |
| Confirmed | Kept in a secure place, opened only as far as the law needs, in line with the newest NIST Cybersecurity Framework | (h)(3), (h)(6) |
| Confirmed | Material around it that gives context, and is reasonably at hand, is kept as well | (h)(2) |
| Confirmed | **No duty to search or scan** | (f) |
| Confirmed | Knowingly and willfully not reporting: a fine of up to $600,000 the first time for a provider this size | (e) |
| Not settled | When a report from a user becomes "actual knowledge". The careful reading: when a person on the team has looked and it apparently is that | |
| Not settled | What the framework asks of one person with a small server. Section 4 is a reasonable reading | |

Google's Child Safety Standards ask for published standards, a way to report inside the app, a named contact, acting on it, and
obeying the law; the owner certifies this in Play Console. NCMEC asks providers to write to `ESPteam@ncmec.org` to be registered
(NCMEC, REPORT Act guidelines). Until then the public form at `report.cybertip.org` takes a report.

## 2. What to do if it happens before this is built

This works with what is there, and pictures obey it since PR-002 was fixed on this branch:

1. An admin chooses **Hide**, not "Take it down for good". Hidden things keep their files with no end date; removed ones lose them after 30 days.
2. An admin **bans** the account. That signs it out everywhere, takes its pictures off, and somebody banned can't delete the account, so nothing goes.
3. The owner alone looks again, once. No screenshot, no download, no forwarding, not even to the team or to an AI.
4. The owner reports the same day at `report.cybertip.org`, and writes down the report's number and the time, nothing about the content.
   If a child is in danger now, first 911.
5. Nobody writes to the person about it.

It isn't enough for good: every mod can still open what is hidden, nothing ends after a year, and it hangs on nobody pressing the wrong button.

## 3. Reporting

- A reason of its own, `child_safety`, in the app and on the website, first in the list: **"Sexual, and about someone under 18"**. Reports with it also
  take messages, rooms and people, as today.
- It goes to the top of the queue, apart from the others, and tells the owner and the safety people (section 4) at once. Mods see that something is
  being looked after, not what.
- **The first report hides it** for songs, beats, comments, messages, playlists and single pictures. For a person: avatar and banner. Rooms, crews and accounts wait for a person,
  who has a notice within the minute.
- Against misuse: the first report hides only when it comes from an account at least 7 days old that has had fewer than two such reports
  found baseless. Otherwise the usual three. A baseless one is put back with one tap and counted.
- The person whose it is hears nothing beyond "hidden while the team looks". After a finding: nothing at all (`SAID` in `team.js` must leave these out).

## 4. Evidence

**Who.** The owner, and at most one other person the owner names (`role` `safety`, owner only, password typed again, two-step on). Not mods, not admins. Every opening is a
line in a log that can't be edited from the app.

**Where.** A second R2 bucket, `deivox-hold`, bound only to `deivox-social`, never to the website, not counted against anybody's space. What goes in is
locked first with a public key (RSA-OAEP over an AES-GCM key per item, both in WebCrypto). The private key is the owner's, off Cloudflare and off GitHub. So neither a stolen admin account
nor a stolen Cloudflare login opens it.

**What.** The file, its SHA-256, the text around it (for a message: the conversation between the two, 30 days back), the account's number, handle, sign-up time and the report. No password data, nobody's
unrelated content. Deivox has no plain internet address to give, and says so in the report.

```sql
-- next free number when it is built
CREATE TABLE holds (
  id TEXT PRIMARY KEY, opened_at INTEGER NOT NULL, opened_by TEXT NOT NULL,
  person_id TEXT NOT NULL,              -- a number only; the account may be gone
  target_type TEXT NOT NULL, target_id TEXT NOT NULL,
  state TEXT NOT NULL DEFAULT 'open',   -- open | reported | released
  report_no TEXT, reported_at INTEGER,  -- NCMEC's number
  keep_until INTEGER NOT NULL
);
CREATE TABLE hold_items (hold_id TEXT NOT NULL, key TEXT PRIMARY KEY, sha256 TEXT NOT NULL, bytes INTEGER NOT NULL, kind TEXT NOT NULL);
CREATE TABLE hold_log (at INTEGER NOT NULL, hold_id TEXT NOT NULL, by_id TEXT NOT NULL, did TEXT NOT NULL); -- opened, looked, reported, kept longer, released, deleted
```

**How long.**

| State | Kept | Then |
| --- | --- | --- |
| `open`: held, not decided | 14 days, a reminder every day from the second | the owner decides; it never ends by itself without a decision |
| `reported` | 1 year from the report, longer if police ask in writing | deleted by the sweep, with a line in the log |
| `released`: it wasn't that | the hold goes at once, the thing comes back | |

Copying into the hold comes first, then the public copy is deleted, so there is one copy, and the usual sweep, "take it down for good" and account deletion can go on as they are without reaching it.

**Rules for looking.** Pictures open blurred and grey, sound never plays by itself, nothing can be saved or shared from the screen, one item at a time.

## 5. Filing

1. A report comes in; it hides; the owner hears.
2. The owner looks, once. Apparently that, or not? In doubt, report: the law protects a report made in good faith far better than silence.
3. "Hold and report" makes the hold and shows a sheet with what NCMEC asks for, ready to copy: type of incident, times in UTC, handle and account number, what it is, the hashes.
4. The owner files it, by the form or, once registered, by NCMEC's own way in, and types the report's number in. **Filing is always done by a person.** Nothing is ever sent by itself.
5. The account is closed. A year later the hold ends.

A page for the owner, one side long, with these steps, the numbers and the contact, is part of building it.

## 6. What changes in the pages and in the tests

- `/privacy` and `/delete-account`: "If we had to report something to the authorities, we keep a copy of it for a year, as the law asks, also when the account is deleted. Only the owner can open it."
- `/child-safety` already promises that material is reported and kept. That stays true only with section 2 or this.
- Data safety form: no new kind of data; retention after deletion has to be named.

Tests that have to pass: the first report hides, the third misuse doesn't; a held item answers 404 to everyone, mods and admins included; the sweep, "take it down for good" and account deletion leave
the hold whole; it can't be read without the private key; it is gone the day after `keep_until`; the log has every opening; no notice reaches the person. The two PR-003 probes in `probes/wanted.test.mjs` turn green.

## 7. The owner decides

| | Suggested |
| --- | --- |
| Build it before opening to the public? | Yes. For the invited test, section 2 is enough |
| Does the first report hide? | Yes, with the check on misuse |
| Who besides the owner? | Nobody for now |
| Register with NCMEC now? | Yes; it is a mail from the owner to `ESPteam@ncmec.org` |
| Scan uploads against known hashes? | Not now: no duty, and it needs an agreement with NCMEC. Ask when registering |

Size: about two days for an agent, one migration, one bucket inside the plan that is paid for, one new screen in the app and on the website.
