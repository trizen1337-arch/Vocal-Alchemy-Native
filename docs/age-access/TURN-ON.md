# Letting 16 and 17 in: what it takes

January 1, 2027. Branch `claude/beta7-ages`, from `release/beta7` c6219e5f. **All of it is off.** This is a reading of the law, mostly through a tool that summarises pages.
It is no legal advice and no promise.

## The shortest way

1. Join this branch into the next build. No migration, nothing to set up.
2. Put up its server and website, then hand out its apps.
3. Do the phone test below against the test server with `YOUNG_ACCOUNTS = "16_17"` there.
4. **With the owner's yes to exactly this:** set `YOUNG_ACCOUNTS = "16_17"` on the Worker `deivox-social`. That one line lets them in. Removing it closes new ones and keeps those who are in to what is theirs.
5. Google Play only, before step 4 reaches that copy: the answers below.

Without step 4 nothing changes for anybody, except one line on `/privacy` that names the age group Deivox already keeps.

## What is new on this branch

| | |
| --- | --- |
| The Google Play copy | asked everybody "Are you 18 or older?" before anything opened, and again at signing in. Now it asks the server first (at most 2.5 seconds). Where younger people may join it doesn't ask, and joining goes by the date of birth. Otherwise, or without a line on a first start, it asks as before |
| Accounts from before birthdays | in the Google Play copy their owner is asked once, instead of everybody at the door (`askAdult` in `/v1/me`) |
| Where | `placeOpen` in `ages.js`. By the state Cloudflare sees, when somebody under 18 joins or makes the code for a parent. A place that can't be told counts as closed. Adults are never asked. `YOUNG_PLACES` replaces the list |
| Google sign-up | says to join with a handle and a password under 18. Deivox keeps no email address of theirs |
| `/rules`, `/privacy`, `/terms` | say who may be here by the setting, with the date |

## Where it opens, and why not elsewhere

Open: the United States without the ten below. Closed: every other country, none of whose laws were read.

| State | Law | Why it's left out |
| --- | --- | --- |
| Mississippi | HB 1126 | no exception for small apps. An age that is checked, and a parent's yes by a listed way. In force |
| Tennessee | Public Chapter 899 | no exception for small apps. Age checked at every new account, a parent's yes, and time limits a parent can set. In force |
| Nebraska | LB 383 | no exception for small apps. The age and consent parts are stopped by a court; letting a parent see posts and set time limits isn't |
| Utah | SB 194, app store law | stopped by a court on appeal; the store part from May 2027 |
| Texas | SB 2420 | the app has to use the store's age and consent answers. Needs Google's library |
| California | AB 1043 | the same, from January 1, 2027 |
| Alabama | 2026 app store law | the same, from January 1, 2027 |
| Louisiana | HB 570, Act 456 | the store part from July 2027; the other struck down and on appeal |
| Vermont | Act 63 | from January 1, 2027, no exception for small apps found. Our setup likely meets most of it. It also wants published explanations that aren't written |
| Colorado | SB 24-041 | reaches every size. A written assessment may be needed, and there is none |

Read and not in the way of 16 and 17: Florida HB 3 (14 and 15), Georgia SB 351, Ohio, Virginia SB 854 and South Carolina H 4591 (all under 16), Idaho HB 542 and Indiana HEA 1408 (a billion
dollars), Maryland, Nebraska LB 504 and South Carolina H 3431 (25 million dollars or 50,000 people), New York SAFE for Kids (small apps, from January 25), Illinois HB 5511 (from 2028; **no
exception for small apps**, so look again in 2027), Arkansas (stopped by a court). **Watch 50,000 people a year**: three states' laws begin there.

Cloudflare's state is a good guess and no proof. Somebody near a border or on a VPN can be seen elsewhere.

**Two of these reach adults-only sign-up too.** Mississippi and Tennessee want the age of everybody who opens an account checked, and a typed birthday most likely isn't that. Deivox has that
gap today, with or without this. So has California's rule on asking the store.

## Google Play, for the owner to enter

Only when the copy there is to let 16 and 17 in. Words to start from, to be held against the exact build.

- **Target audience:** 16 to 17, and 18 and over. Not younger. "Appeals to children": no.
- **Content rating:** answer again: people can hear what others post, some of it with explicit words; under 18 no one can write to another; nothing to buy under 18.
- **Data safety:** as today, and the age group: collected, not shared, needed for how the app works. Of people under 18 no email address, no messages, no pictures.
- **App access for reviewers:** unchanged. The reviewer's account is an adult's.

## Phone test

About fifteen minutes, on the test server, with two phones or a phone and the website. Use made-up names, and an account that can be deleted.

1. Open the app. The Google Play copy shouldn't ask about 18.
2. Join with a date of birth that makes you 16. It should say to ask a parent, and show **Make a code**.
3. On the other device, as an adult: **Settings**, then **Someone young you look after**. Enter the code and say yes.
4. As the owner: **Me**, **The team**, **Young people**. Open the account.
5. Back on the first phone tap **Look again**. You should see Songs, Studio and Me, and no chats, comments, search or shop.
6. Play a song to its end. Nothing should play after it.
7. As the adult, switch on **May post songs**. Post one from the studio and hear it on the other phone.
8. As the adult, take the yes back. The song goes, and the young account waits again.
9. Turn off the internet, close the app and open it. The studio should work.
10. Delete the young account.

## Still missing

- Google's own age answer. The library is in the code and in no copy that is handed out (`HANDOFF.md`).
- Proof that the adult is the parent. The code shows that an adult account said yes, and the owner looks at each one. How the owner makes sure is the owner's way to choose.
- Nobody moves up at 18 by themselves: the owner's age review does it.
- The 48-hour duty to take intimate pictures down, also for people without an account (`docs/family-pages/HANDOFF.md`).
