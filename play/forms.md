# Drafts for the forms in Play Console

**Looked at again on December 27, 2026,** for version 0.1.0-beta.1: the copy for Google Play now sells credits, gifts and
membership through Google. Ages are 18 and over, the owner's word that day.

Drafts, written from what the code and the privacy page say on December 26, 2026. **They are the owner's to check, change
and send in.** Google holds the account to them. The wording of the questions in Play Console may differ a little.

## Privacy policy

`https://deivox.risingsunresell.workers.dev/privacy` (after the contact address is in)

## Sign-in details

Part of the app is behind a sign-in. The studio isn't.

- Handle and password: *the account made for reviewers. Type them into Play Console only.*
- Other instructions: “The recording studio (Studio tab) works without an account. Feed, judging, battles, crews and chat need
  one. Tap Feed, then “I have an account”, and sign in with the handle and password above. No code is sent and there is no second step.
  Report and Block are in the three dots next to every song, comment, message and person. Account deletion: Me, Settings, at the bottom.”

## Ads

No.

## Target audience

- Only **18 and over**, and tick “Restrict minor access”. The app's own tick and the house rules have to say 18 too.
- Could it appeal to children by accident? No.

## Content rating

Category: social networking or communication, if Google offers it, or else “all other app types”. Contact: your email.

| Question | Draft |
|---|---|
| Can people talk to each other or share what they make? | Yes: songs, pictures, comments, chat rooms, private messages |
| Can they report and block? | Yes, both |
| Is it moderated? | Yes: people report, several reports hide it, and a person decides |
| Violence, sex, drugs, or strong language made by us | No |
| Strong language or grown-up themes from users | Yes, it can be in lyrics |
| Does it show where someone is to others? | No |
| Can digital goods be bought in the app? | Yes: credits, gifts and a monthly membership, through Google Play |
| Gambling, or prizes worth money | No |

## Data safety

- Does the app collect any of these kinds of data? **Yes**
- Is all of it encrypted on the way? **Yes**
- Can people ask for it to be deleted? **Yes**: `https://deivox.risingsunresell.workers.dev/delete-account` (after it is live)
- Is any of it shared with other companies? **No**. Cloudflare stores it on Deivox's behalf, which Google doesn't count as sharing.

Someone who uses only the studio has nothing collected, so everything is **optional**.

| Kind | What it is in Deivox | What for |
|---|---|---|
| Name | the artist name | app functionality, account management |
| User IDs | the handle | app functionality, account management |
| Other personal info | motto, city and links someone writes on their page | app functionality |
| Approximate location | the state or country a listener's connection comes from, added to the artist's monthly total | app functionality, analytics |
| Other in-app messages | private messages, chat rooms | app functionality |
| Photos | the picture someone picks for a page, a song or a post | app functionality |
| Voice or sound recordings; music files | songs and beats someone posts. Speaking to Barvis goes to the phone's own speech service | app functionality |
| Files and docs | files shared while working on a song together | app functionality |
| App interactions | listens, likes, votes, ratings, follows, page visits | app functionality, analytics, fraud prevention |
| Other user-generated content | lyrics, comments | app functionality |
| Purchase history | what was bought and when, and whether someone is a member | app functionality, fraud prevention, account management |
| Crash logs, diagnostics | only what someone sends with “Report a problem” | app functionality |

Left out on purpose: email address, phone number, contacts, precise location and device IDs aren't collected. In
the copy for Google Play, Google takes the payment, so Deivox never sees a card.

**If Barvis's song feedback is in the version you send:** the song goes to a model that runs on Cloudflare, on Deivox's
behalf. That still isn't sharing, but `/privacy` has to say it, and a “Report this” belongs next to what it writes.

## Background services

For each: what it does, what happens if it stops, and a short video of someone starting it. Three screen recordings of
your own phone, 20 seconds each, unlisted on YouTube. Use a test account, with nobody else's messages in the picture.

| Kind | Case to pick | What it does | If it's interrupted | Film this |
|---|---|---|---|---|
| Microphone | Background audio access (voice recording) | Keeps recording a take when the screen goes off or another app comes up. Starts only when someone taps Record, and shows a notification | The take is cut off and lost | Open a song, tap the red button, sing, go to the home screen, come back, stop |
| Media playback | Media playback | Goes on playing a song from the feed with the screen off | The music stops | Tap play in the feed, go to the home screen, show the notification |
| Data sync | Upload or download | Finishes sending a song someone just posted | The song isn't posted, and has to be sent again | Post a song, go to the home screen, show the progress |

## Child safety standards

Asked when the category is Social, and good to have in any case.

- Address of the standards: `https://deivox.risingsunresell.workers.dev/child-safety` (after it is live)
- A way to tell you inside the app: yes, Report, and Settings, “Report a problem”
- That you act on it and follow the law: **a statement of yours**. Read the page first, and look up how to make a report to
  NCMEC, so that it is true on the day it's needed.
- Contact: a name and address that is read every day

## The rest

| Form | Draft |
|---|---|
| Category | Music & Audio |
| Tags | music making, recording |
| News app, health, financial features, government | No to each |
| Uses the advertising ID | No |
| Do Not Disturb access | Quiet while recording. Only when someone turns it on, and it's put back after the take |
| Things to sell | the list in `docs/google-play.md` on the app's branch, with a price for each |
| Contact email, website | your address; `https://deivox.risingsunresell.workers.dev` |

Trader status is about selling to people in Europe. That's yours to answer.
