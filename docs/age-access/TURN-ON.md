# Letting 13 to 17 in: what it takes

**Beta 8 decision update (Jan 2):** founder approves 13–17 enrollment for eligible jurisdictions, conditional on passing safety, sender, moderation and Play gates. See [final candidate handoff](../beta8-release/FINAL-CANDIDATE.md). The historical steps below describe prior setup, not current activation authority.

January 1, 2027, second version. Branch `claude/teens-and-join`, from `release/beta8` 7312f237 (the work on `claude/beta7-ages` is in it). **All of it is off.** This is a reading of the law, mostly through a tool that summarises
pages. It is no legal advice and no promise.

The owner asked for it that day: teens from 13 on, a parent's email and that parent's yes, no comments, private messages or radio, explicit songs blocked, the public chat in a filtered
version, each other's music apart from the adults', and no person who checks songs first. None of that is a yes to switch it on.

## The shortest way

1. Join this branch into the next build. Apply `0050_young_mail_and_chat.sql` and `0051_join_by_email.sql` before its server goes up. The timer that tidies up names them every ten minutes, also while all is off, and
   without them it would fail and leave the rest undone.
2. Put up its server and website, then hand out its apps.
3. Set up the mail as `MAIL.md` says. The owner chose Cloudflare's. **Without a sender no account under 18 opens, whatever the settings say.**
4. Do the phone test below against the test server, with `YOUNG_ACCOUNTS = "13_15,16_17"` there.
5. **With the owner's yes to exactly this:** set `YOUNG_ACCOUNTS = "13_15,16_17"` on the Worker `deivox-social`. Removing it closes new ones and keeps those who are in to what is theirs.
6. Google Play only, before step 5 reaches that copy: the answers below.

The test server is a second Worker with its own database. The live one never sees test accounts.

## What somebody of 13 to 17 gets

| | |
| --- | --- |
| Joining | a handle, a password and a birthday, of which only the age group stays. Then a parent's email address |
| The parent's yes | a link in the mail, for 7 days. No account needed. On its page the parent says yes, switches posting and the chat on or off, takes the yes back, deletes the account, or says "I'm not their parent", and then that address is never written to again. `/parent` sends a new link to the address that said yes |
| Songs | others' under 18 first, newest first, the same for everybody. Under them the adults' songs that aren't marked explicit. A song whose title or artist has an explicit word is left out. It stops at its end |
| Posting | once the parent switched it on. The song has the status `young`, so that every list, chart, feed, radio, battle and count of the others leaves it out. Only others under 18 hear it. Nobody listens first. One report takes it down until a person looked; one person can do that to three songs a day, not after being told twice that nothing was wrong, and not to a song a person put back |
| The chat | once the parent switched it on. Only the open rooms the team made itself (`official`). Words only, filtered both ways. No profiles, pictures, links, likes, replies, calls by name or list of who is there, so no way into a private talk. They can report a line, hide a person and delete their own |
| Not there | comments, private messages, follows, radio, feeds made for one person, battles, contests, judging, crews, links, buying |

**What the filter can't do** (`youngWords.js`). It leaves out links, numbers, @names, other apps, questions about age, place and meeting, and explicit words, also spelled out with dots or digits. It
can't see what somebody is after: a slow approach, a code word, a new spelling, a hint. It can't hear songs. It can't tell that somebody who says they are 15 is 40, or the other way round. And it
leaves out harmless lines too. So somebody has to read reports, every day while this is on.

**Adults in those rooms** see what teens write as any other line. `/rules` tells them that somebody under 18 may be there. Nothing marks who.

## A parent's yes by email: what it is worth

It shows that somebody who reads that address said yes. It doesn't show that it's a parent, and the pages say so. A teen can give a second address of their own. The federal rule (COPPA) wants a
proven parent only under 13, and there are no accounts under 13. In the states that are open nothing was found that asks for proof at 13 to 17. Where a law lists ways to prove it, the state is closed.

## How the mail could go out, and what it costs

**Chosen on Jan 1: Cloudflare's own. The steps are in `MAIL.md`.** It isn't set up yet. All three send little: one mail for a teen, one for each new link, and one for somebody who joins by email (`docs/joining.md`).

| | Costs | Takes |
| --- | --- | --- |
| The Gmail account Deivox already has | nothing; up to 500 people a day (a guide's figure) | two-step sign-in on that account and an app password, kept as a secret on the Worker. About forty lines that talk to Gmail, not written yet. The parents' addresses stand in that account's Sent folder until they are deleted there |
| Cloudflare's own | a web address of its own, about $10 to $15 a year. Nothing else, as long as the account is on Workers Paid ($5 a month), which notes of Dec 26 say it is: that plan has 3,000 mails a month in it, then $0.35 for 1,000 | none is on this Cloudflare account now. It fits `MAIL` as it is |
| A mail company's free plan | nothing at the start | a new account, and for most a web address of its own. They see the parents' addresses |

`MAIL` is Cloudflare's email binding or anything with the same `send()`, and `MAIL_FROM` is the sender's bare address. `/privacy` names Cloudflare as the one who carries the mail. Another way needs that text changed first.

## Where it opens, and why not elsewhere

**Corrected at 12:15 UTC: New York, Connecticut, Montana and Arkansas were missing.** The first was overlooked, the others weren't held to the same measure as the rest.

Open: the 36 other states and Washington, D.C., and for 13 to 15 four fewer (below). Closed: the fourteen here. Every other country is closed too, and none of their laws were read.

| State | Law | Why it's left out |
| --- | --- | --- |
| New York | Safe by Design Act, General Business Law 1539 and 1540 | from January 1, 2027, no exception for small apps. It reaches a platform with profiles, private messages and posts others can answer, used by somebody under 18 there. Before messages, full profiles, answering or tagging are offered **to anybody in New York, adults too**, their age has to be found out, and what they typed doesn't count. At least two ways to do it, one of them without a government ID |
| Mississippi | HB 1126 | no exception for small apps. An age that is checked, and a parent's yes by a listed way. In force |
| Tennessee | Public Chapter 899 | no exception for small apps. Age checked at every new account, a parent's yes, and time limits a parent can set. In force |
| Nebraska | LB 383 | no exception for small apps. The age and consent parts are stopped by a court; letting a parent see posts and set time limits isn't |
| Utah | SB 194, app store law | stopped by a court on appeal; the store part from May 2027 |
| Texas | SB 2420 | the app has to use the store's age and consent answers. Needs Google's library |
| California | AB 1043 | the same, from January 1, 2027 |
| Alabama | 2026 app store law | the same, from January 1, 2027 |
| Louisiana | HB 427, HB 570, Act 456 | HB 427 from January 1, 2027: tools for parents to manage settings and contacts, for every service where minors have accounts. The store part from July 2027. Act 456 struck down and on appeal |
| Vermont | Act 63 | from January 1, 2027, no exception for small apps found. Our setup likely meets most of it. It also wants published explanations that aren't written |
| Colorado, Montana, Connecticut | SB 24-041, SB 297, SB 3 and SB 1295 | Colorado and Montana reach every size, Connecticut may. A written assessment of the risk to minors may be needed, and there is none. Otherwise our setup likely fits: no ads, no feed made for them, nobody can write to them. **Writing that assessment is the likeliest way to open these three** |
| Arkansas | Acts 689, 900 and 901, HB 1717 | the first three stopped by courts, heard on appeal January 14, 2027. HB 1717, on the data of teenagers up to 16, is in force and wasn't read at its source |

**Closed to 13 to 15 as well, and open to 16 and 17:**

| State | Law | Why it's left out |
| --- | --- | --- |
| Florida | HB 3, s. 501.1736 | no account under 14, and a parent's yes at 14 and 15. It likely doesn't reach Deivox: it wants heavy use by children, feeds made for one person and addictive features, all together. Left out because a mistake is expensive there |
| Georgia | SB 351 | under 16 a parent's express yes, after an age check of everybody. In force since a court let it in December 2026. No size limit found. **Its text couldn't be read**, only reports |
| Virginia | SB 854 | under 16 an hour a day unless a parent changes it, and a real effort to find out ages. Stopped by a court for the members of one trade group, and Deivox isn't one |
| Ohio | Parental notification law (ORC 1349.09) | under 16 a parent's yes by a listed way. Stopped by a court and on appeal |

Read and not in the way: South Carolina H 4591 (under 16), Idaho HB 542 and Indiana HEA 1408 (a billion dollars), Maryland, Nebraska LB 504 and South Carolina H 3431 (25 million dollars
or 50,000 people), New York SAFE for Kids (small apps, from January 25), Illinois HB 5511 (from 2028; **no exception for small apps**, so look again in 2027), Minnesota chapter 111 (15 and
under, from July 2027, from 10,000 accounts on), Oregon HB 2008 (no ads aimed at, and no sale of data about, under 16: there is neither). **Watch 50,000 people a year**: three states' laws begin there.

**Posting at 13 to 15:** a voice is personal information under COPPA, which ends at 13. Nothing was found in the open states that wants a person to listen first, or more than a parent's yes.
**Teens in a room with adults:** no open state was found that forbids it. It is the part with the most risk for a teen, so the chat is the parent's switch and is off until then.

Cloudflare's state is a good guess and no proof. Somebody near a border or on a VPN can be seen elsewhere.

**Three of these reach adults-only sign-up too.** New York is above: with messages and full profiles Deivox likely falls under it as soon as somebody under 18 there uses it, and adults
are the ones it would have to check. Mississippi and Tennessee want the age of everybody who opens an account checked, and a typed birthday most likely isn't that. Deivox has that
gap today, with or without this. So has California's rule on asking the store.

Also from January 1, 2027, for adults' accounts, named here so that nobody thinks they were looked into: warning labels on feeds made for one person, autoplay and endless scrolling (California AB 56,
New York article 45-A; both before a court), California AB 2246 (design for children) and AB 1946 (reporting intimate pictures of minors), and rules for AI companions in New York, Washington,
Colorado, Connecticut and California. Barvis is a helper for songs and likely no companion, but nobody has held him against those texts. People under 18 don't reach him on the server.

## Google Play, for the owner to enter

Only when the copy there is to let 13 to 17 in. Google's Families policy is about children; its page names 13 as the line in most places. Look at it once more before choosing. Words to start from, to be held against the exact build.

- **Target audience:** 13 to 15, 16 to 17, and 18 and over. Not younger. "Appeals to children": no.
- **Content rating:** answer again: people can hear what others post, some of it with explicit words; people under 18 can write in open rooms behind a filter if a parent allows it, and can't be written to privately; nothing to buy under 18.
- **Data safety:** as today, and the age group: collected, not shared, needed for how the app works. Of people under 18 no email address of theirs and no pictures; songs and room messages if a parent allows it. A parent's address is used to send the mail and not kept.
- **App access for reviewers:** unchanged. The reviewer's account is an adult's.

## Phone test

**The short one, about five minutes**, in the phone's own browser on the test website, with an invite code made there (it is invite-only):

1. Fill in a handle without spaces, a password twice, and a birthday that makes you 14 (typed, month first). While Join is grey, the line above it says what is missing. Then give a parent's address you can open.
2. Open the mail. Note whether it was in spam. On its page switch on both, then say yes.
3. Back on the first page tap **Look again**. There should be Feed, Studio, the big +, Chat and Me, looking as Deivox does for everybody, and no comments, private messages or search. **How it works** opens the lessons: staying safe and reporting first.
4. Tap **Chat**. "Before you chat" comes once. Write "add me on snap". The house rules come up once: accept them and send it again. It should be refused. Then "anyone need a hook?" should go through.

The same way is walked by a machine with an emulated phone: `web/test/young-live.js`, started by `[staging-young]` in a commit's message.

The full one, in the app. About fifteen minutes, on the test server, once a sender is set up there. One phone, and a mailbox you can open. Use made-up names and delete the account at the end.

1. Open the app. The Google Play copy shouldn't ask about 18.
2. Tap **Create a username-based account** and join with a date of birth that makes you 14. It should ask for a parent's email address. Give one you can open.
3. Open the mail and its link, on another device if you can. Read the page as a parent would. Say yes with both switches off.
4. Back in the app tap **Look again**. You should see Feed, Studio, the big + and Me, and no chats, comments, search or shop.
5. Play a song to its end. Nothing should play after it.
6. On the parent's page switch on **May post songs**. Close the app, open it, and post a song from the studio. It should be at the top of New with "Under 18 too", and not in the feed of your own account.
7. Switch on **May use the chat**. Open the app again, then tap **Chat** and read what comes first. Write "add me on snap" and then "anyone need a hook?". Only the second should go through.
8. As yourself, write something with a swear word in that room. The teen's phone shouldn't show it. Write something harmless too: on the teen's phone tap it, **Report it**, pick why, and **Hide everything from** you. Your lines go, and the report is under Team.
9. On the parent's page take the yes back. The song and the lines go, and the young account waits again.
10. Turn off the internet, close the app and open it. The studio should work. Then delete the young account.

## Staying safe and reporting

Asked for by the owner on January 1, 2027. What is there, on the website and in the phone app:

- A shield at the top of their Feed, a row under Me, Account, and the strip over the chat all say what to do, with 911 in it, and lead to the lesson on reporting.
- "Before you chat" stands before the first look at the chat on a device.
- A tap on a message or the flag under a song: one more tap says what is wrong and sends it, in their words ("It asks who I am or where I live"). The team gets one of its own reasons with those words as the note. Then it says to tell a grown-up, and offers to hide whoever wrote it. "It is about hurting yourself" names 988.
- The lessons (`docs/lessons.md`) begin with these.

## Still missing

- **The mail**: a web address, then `MAIL.md`.
- **An app older than this one** still asks for a code for the parent, and is told to update. Teens can use the website in the meantime.
- Google's own age answer. The library is in the code and in no copy that is handed out (`HANDOFF.md`).
- Proof that it was the parent.
- Nobody moves up at 18 by themselves: the owner's age review does it. Their songs stay among the young ones.
- The 48-hour duty to take intimate pictures down, also for people without an account (`docs/family-pages/HANDOFF.md`). Under-18s can't send pictures.
- A way for a teen's appeal when the filter or a report was wrong, other than writing to us.
