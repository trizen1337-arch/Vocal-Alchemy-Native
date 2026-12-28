# Deivox on Google Play's beta

Everything here is ready and switched off. Nothing has been sent to Google. Rules were read on Google's own pages on
December 26, 2026; the ones that change often have their date.

## Pulling the trigger

GitHub, Actions, **Google Play beta**, Run workflow:

1. Pick the branch with the version people should get.
2. What to do: **Send it to Google Play**. Which test: **internal** first, on your own phone.
3. The first time, tick the store page too.
4. Type `SEND DEIVOX` and the version number, for example `SEND DEIVOX 26`, and press the green button.

About half an hour later it is at Google. When it works on your phone, do the same with **closed**. That one doesn't
upload again, it moves the same version on.

**The very first time a press in Play Console is left.** Google lets a program leave only a draft for an app that was
never out. The run says so and names the place. After that, step 4 is the last one.

Left as it comes up, the form only builds, checks and signs. It sends nothing unless the right choice is made and the
words fit that version. It also refuses when someone other than the owner starts it, when one of the app's checks failed
on that commit, or when they haven't finished. Production isn't among the choices. The trial (`play-trial.yml`) has no
keys at all and talks to a stand-in on its own machine.

## Where it stands: December 27, 2026, evening

Compared with `claude/barvis-quiet` at 5ce5f12, **Deivox 0.1.0-beta.2** (version 28), which people have since that day.
This part goes before anything older below that says something else.

| | On the app's branch | Here | So |
|---|---|---|---|
| App ID | `com.deivox` | `com.deivox` | Settled by the owner on December 27, and the same everywhere now |
| Signing key | RSA, 4096 bits, made that day, in both copies | an upload key of its own | **Never make another app key.** See below |
| Release button | none | `play-beta.yml` | Take it from here, and put it on `main` too |
| Store page, forms, tester invite | none | `play/` | Take them from here |
| Buying | Google Play in one copy, Stripe's page in the other | built with `-PvaPlay=true`, and stops at the copy with Stripe's page | Nothing to do |
| Version | 28 | 25 | The app's branch |

Merging this branch into it collides in two files, `social/worker/src/index.js` and `pages.js`, where both added pages.
Keep both sides. The job `songs` in `play-trial.yml` can go then: the app's branch has `tools/move_check.sh`.

**In already:** the five studio fixes from the stress test; updates only through Play, and Google's own billing, in the
copy for Play; a signing key that Google takes. **Not in yet:** 18 and over (it still says 13), the contact address,
`/delete-account`, `/child-safety`, the house rules as part of the tick, the line about the microphone on `/privacy`, the
heading “From your BandLab presets”, and shrinking.

### The key, and why there may never be a second one

Beta 1 and beta 2 are signed with the RSA key in `tools/keys` on the app's branch, locked with the signing secret. Someone
who has them goes on to Google's copy in place only if Google signs with **that same key**. So in Play Console, before the
first release goes out: App signing, “Provide a copy of your app signing key”, not the one Google makes. How it is made,
locked and handed over is in `docs/google-play.md` on the app's branch, and that file goes before this one.

**A separate upload key is needed too.** With the app's own key handed over, Google refuses to save the page without one:
“For security reasons, the upload key must be different to the deployment key” (seen in Play Console on December 28, 2026).
So step 5 on that page isn't optional here: register the certificate of the upload key from step 3 below.

**What happened on December 28 isn't written down yet.** ChatGPT did the setup, and beta 2 is out for internal testing.
Its session compared beta 3 with beta 2's certificate, which is the app's own (`C1:85:F7…`). If Google took beta 2 with
that signature, the app's own key is the registered upload key, Google signs with one it made itself, and bundles go up as
the release run makes them. Play Console says which it is: Test and release, App integrity, App signing, “Upload key
certificate”. If that starts with `C1:85:F7`, skip the next paragraph and step 3.

Otherwise every bundle that goes to Google is signed with the **upload key**, never with the app's key. That holds for
the first one, sent by hand, too: the release run on the app's branch signs its Google Play bundle with the app's key, so
that bundle has to be signed again with the upload key first. `play-beta.yml` stays on `play/sign.sh` with
`DEIVOX_PLAY_UPLOAD_KEY`. Copies handed out outside Google Play keep the app's key.

### Two Google accounts for programs

The app's branch has `PLAY_SERVICE_ACCOUNT`: a key file on the server, to look up purchases. The one here only sends
versions and has no key file. It is called `PLAY_RELEASE_ACCOUNT` since today, so that nobody mixes them up.

### Not settled: Google's billing library and the GPL

Deivox holds code from PAW, by somebody else, under the GPL. Google's billing library is closed. Whether a copy with both
may be given out isn't sure. Ways out: ask PAW's author for permission in writing, replace what is left of PAW, or send
Google a copy that sells nothing. It's a question for someone who knows the law, before the copy for Play goes to people.

## Which test

| | People | Google looks at it first | Counts toward going public |
|---|---|---|---|
| Internal | up to 100, by email address | may not | no |
| Closed: the beta | up to 2,000 a list, or a Google Group | yes | yes |
| Open | anyone | yes | needs production access first |

- **A personal developer account made after November 13, 2023** has to run a closed test with at least 12 testers who
  stay in for 14 days in a row before it may ask for production. Someone who leaves and comes back starts over. Open
  testing also opens only after that. Google's answer on production usually takes up to 7 days.
- **An organization's account, or an older personal one,** has no such count, and can use open testing right away.
- Which one it is stands in Play Console under Settings, Developer account, Account details.

Testers need an Android phone with Android 12 or newer and a Google account. An iPhone doesn't count.

## The name and the key

Play Console asks for the package name when the app is made. It can never be changed, deleted or used again.
**It is `com.deivox`, all in small letters: the owner's choice, December 27, 2026** (`com.deivox.app` the day before is
off the table). `play/play.properties` holds it, and beta 1 and beta 2 are built with it. If Play Console says it
is taken, stop and ask the owner for another one.

| | New name, `com.deivox` | Old name, `com.vocalalchemy.nativealpha` |
|---|---|---|
| People with an alpha | install a second app, fetch their songs with one button, remove the old one | have to remove the old app first, then fetch their songs the same way |
| Making the app in Play Console | the name registers itself | Google wants proof that today's key is yours |
| What the store's address says forever | Deivox | Vocal Alchemy, native alpha |

The old name would be worth it if people could simply update. They can't: the alphas' key is an elliptic curve key
(P-256), and Google takes only RSA keys of 2048 bits or more.

### What to tell people who have an alpha

Beta 1 and later update in place, if Google signs with the same key. This is for the alphas.

1. Install Deivox from Google Play. Don't remove the old one yet.
2. Open Studio. It says that songs from before are still on this phone. Tap **Bring them back**, then **Use this
   folder**, then **Allow**.
3. Look that your songs open. Then remove the old app. Its icon is the same; hold it and look at the version under App info.
4. Sign in to your account again.

The songs lie in Documents/VocalAlchemyAlpha and stay there when an app is removed. A song in the middle of a take
should be saved first. For something you can't lose, use “Share as a project file” before.

Don't go on recording in both apps: what is made in the old one after step 2 has to be fetched again.

## What only the owner can do

### 1. Google Play Console, without sending anything

- Settings, Developer account, Account details: personal or organization, and since when.
- **Create app**: name `Deivox: Studio & Song Battles`, package name from above, English (US), App, Free, your contact email.
  The boxes there are agreements with Google, yours to read and tick.
- **App content**: the forms. `play/forms.md` has a draft answer for each. Check them and send them in yourself.
- **Test and release, Testing, Closed testing, Testers**: make a list with your testers' Google addresses.

### 2. Google Cloud: let this one workflow in, with no key file

Open https://shell.cloud.google.com with the same Google account and paste this. Google asks you to accept its terms the
first time. It costs nothing and needs no card.

```bash
P=deivox-play-$RANDOM$RANDOM
gcloud projects create $P --name="Deivox Play" --set-as-default
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
gcloud iam service-accounts create deivox-play --display-name="Deivox to Google Play"
N=$(gcloud projects describe $P --format='value(projectNumber)')
gcloud iam workload-identity-pools create github --location=global --display-name="GitHub"
gcloud iam workload-identity-pools providers create-oidc deivox --location=global --workload-identity-pool=github \
  --issuer-uri="https://token.actions.githubusercontent.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_id == '1508859347' && assertion.environment == 'google-play'"
gcloud iam service-accounts add-iam-policy-binding deivox-play@$P.iam.gserviceaccount.com \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$N/locations/global/workloadIdentityPools/github/attribute.repository_id/1508859347" > /dev/null
echo; echo "PLAY_IDENTITY_PROVIDER = projects/$N/locations/global/workloadIdentityPools/github/providers/deivox"
echo "PLAY_RELEASE_ACCOUNT   = deivox-play@$P.iam.gserviceaccount.com"
```

The two last lines aren't secret. Then in Play Console, **Users and permissions, Invite new users**: the
`PLAY_RELEASE_ACCOUNT` address, for Deivox alone, with *View app information*, *Release apps to testing tracks* and
*Manage store presence*. Leave everything about production off. It can take a day until it works.

### 3. The upload key

If `~/deivox-key/key.p12` is there already, or an upload key is registered in Play Console, use that one and don't make
another. Otherwise, in Termux, once. It makes the key and puts it in one text file in Downloads.

```bash
mkdir -p ~/deivox-key && cd ~/deivox-key && umask 077 && if [ -e key.p12 ]; then echo "There is a key already"; else
head -c 24 /dev/urandom | base64 > pass
keytool -genkeypair -keystore key.p12 -storetype PKCS12 -storepass:file pass -alias deivox-upload \
  -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Deivox"
(cat pass; base64 key.p12) > ~/storage/downloads/deivox-upload-key.txt && echo "Made"; fi
```

Then GitHub, the repository, **Settings, Environments, New environment**, named `google-play`:

- **Add environment secret** `DEIVOX_PLAY_UPLOAD_KEY`: everything in that text file.
- **Add environment variable** `PLAY_IDENTITY_PROVIDER` and `PLAY_RELEASE_ACCOUNT`: the two lines from step 2.

Keep a copy of the file where you keep passwords, and delete it from Downloads. Never paste it into a chat.

### 4. The button

GitHub shows “Run workflow” only for a workflow that is on the default branch. That is `main`, which still holds PAW and
no workflows. `play-beta.yml` has to be put there once, next to the branch it builds (the app's chat does that).

## Every new version

- Raise `versionCode` in `app/build.gradle.kts`. Play never takes a number twice, and never a lower one.
- Write `play/notes/<versionCode>.txt`, 500 characters at most. Without one, testers read `play/notes/default.txt`.
- A new permission stops the build until `play/bundle.py` says what it is for, since the forms in Play Console change too.

## Where Deivox stands

Measured on Deivox 0.1.0-beta.2, on the bundle that the app's own release run made for Google Play. The same check that the
release button uses found nothing that would stop it.

| What | Rule | Deivox |
|---|---|---|
| Format | an app bundle | made by the workflow |
| Android version it is made for | 36, since August 31, 2026 | 36 |
| 64-bit | needed | arm64 only, fine |
| 16 KB memory pages | needed for native code | every library fits |
| Size | 200 MB to download | about 77 MB |
| Shrunk code | from February 15, 2027 an app with more than 10 MB of code has to be shrunk for at least a quarter; else fewer people may see it, or updates and installs may stop | about 30 MB, not shrunk: **to do** |

## What has to change first

In order. “Site” means the website and server, so that both stay the same.

| | Google's rule | Deivox today | What to do |
|---|---|---|---|
| 1 | The privacy policy and the reports need a contact | `TAKEDOWN_CONTACT` on the server is deivox.mod@gmail.com (seen December 28) | Done |
| 2 | Reviewers have to get in, any time, without a code sent to them | Joining takes an invite | An account for reviewers without two-step sign-in, and an invite code with enough uses for testers |
| 3 | An app from Play may not update itself any other way | The copy for Play no longer asks for newer versions (beta 1 and later) | Done |
| 4 | The app may not lead people to another way of paying for digital goods | The copy for Play sells through Google. But Barvis still says there that membership can be paid “with money on the website” (`HowTo.kt`), and the rules and privacy pages opened from the app link to “Buying on Deivox” | Barvis's line and the checkout wording are out since beta 3 (29). Left: the link to “Buying on Deivox” on the pages |
| 5 | Accounts can be deleted in the app and from a web page | In the app: yes. Web page: written on this branch, not live | Put `/delete-account` live |
| 6 | Social apps publish what they do against child abuse | Written on this branch as `/child-safety`, not live | Put it live, with the contact |
| 7 | People accept the rules before they post | “Joining means you keep to the house rules” stands under the button | Make it part of the tick, with a link |
| 8 | Data safety and the privacy policy have to say everything | “The microphone is on only while a song is open in the studio” isn't true any more: Barvis listens too, through the phone's own speech service, which may use the internet | Say so on `/privacy` |
| 9 | No other brand's name where it looks like theirs | The list of vocal presets has a heading “From your BandLab presets”, for everyone | Call it something of Deivox's own |
| 10 | Shrunk code by February 15, 2027 | See above | Turn on R8 and test on a phone |

**Fine as it is:** reporting and blocking for songs, comments, rooms, messages and people; hiding after several reports;
a team that looks; takedown requests; microphone asked for when it's needed; the three background services, each for
something a person started; no ads; GPL with a link to the source.

**No rule yet, but close:** the beat maker works from rules and chance, and Barvis picks from written answers. Google's
rule for made-up content is about chatbots, pictures and voices made by a model. If song feedback from Barvis gets
written by a language model, it needs a “Report this” next to it.

**Contests:** keep prizes to credits and crowns. Credits can be bought, and a prize with real value on top makes it
something Google treats like gambling.

### For the chat that owns the app

What is left there, in order. The owner gets the words to paste elsewhere.

1. Get the key of `com.deivox` to Google before the first release. Don't make a new one.
2. Merge `claude/play-beta`, keep the pages from both sides, and put `.github/workflows/play-beta.yml` on `main`, and
   nothing else there.
3. 18 and over instead of 13, in the app, on the website and on the server; the contact address as `TAKEDOWN_CONTACT`;
   `/delete-account` and `/child-safety`; the house rules as part of the join tick; on `/privacy`, that Barvis listens too;
   another heading for “From your BandLab presets”.
4. The question about Google's billing library and the GPL, before the copy for Play goes to people.
5. With every new version raise `versionCode` and write `play/notes/<versionCode>.txt`, 500 characters at most.

## Ages

**Settled on December 27, 2026: 18 and over for now.** The app still says 13. Google counts 13 to 15 as children in some countries. Deivox has private messages and rooms with strangers, and judges whose names are hidden. **18 and over for
the beta** is the least work, and can be widened later. If it stays at 13, `play/forms.md` says what changes.

**A law, not a Play rule:** California's Digital Age Assurance Act holds from January 1, 2027. As summed up in public
sources, an app has to ask the store for a person's age range when it is downloaded and opened. Google offers that through
its Play Age Signals library and says that each developer has to find out what applies to them. That library is Google's
own and closed, and Deivox is under the GPL, so whether the two may go together has to be settled too. Both are questions
for someone who knows the law. They don't stop a test on the owner's own phones.

## The trial

Run again on December 27 under `com.deivox`, with the same result. First on December 26, 2026, on GitHub's machines, with version 25. No secrets, and nothing sent to Google.

- **The bundle** builds under the Play name and passes every check in `play/bundle.py`: Android 36, 64-bit, 16 KB pages, not
  a debug build, only the ten permissions written down there.
- **Signing** works with a key made for that run alone. The real upload key doesn't exist yet.
- **Sending** works against a stand-in that behaves like Google in what matters here: an app that was never out takes only
  a draft, a number can't be used twice, and nothing changes before the last call. The real Google may still say
  something new the first time.
- **Not meaning it**: fourteen ways of filling in the form, eleven of which must send nothing, and don't.
- **Songs** made in the old app came across into the one with the new name, both installed on one Android 14 emulator. Not
  tried on a real phone.
- **Shrinking** brings the code from 27 to 4.4 MB and the download from about 45 to about 38 MB. It builds; the shrunk app has not been
  started yet.

To run it again: push to `claude/play-beta`. `[songs]`, `[shrunk]` and `[pictures]` in the commit message add the longer parts.
