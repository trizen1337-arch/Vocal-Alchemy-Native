# Research for C-009 phase D: the licence and Google's shop, and California's age rule

Read on 2026-12-29 from the pages named, most of them through a fetch tool whose copies were up to nine days old. **Confirmed** is on the page. **Reading** is an interpretation that a court or the
rights holder could see differently. No legal advice. No code or licence was changed.

## 1. PAW's GPL and Google Play Billing

### Confirmed
- Deivox is GPL-3.0 and built on PAW (`README.md`, `LICENSE`). Everything up to `a260b6f` is PAW's: 14 commits, **all by one person** (Milo, GitHub `Dirt-m`). 57 of PAW's source files are still there under their old names.
- Two effects, De-Esser and Tube Warmth, come from TAP-plugins (Tom Szilagyi), GPL 2.0 or later, compiled into the engine (`app/src/main/cpp/CMakeLists.txt:30-32`). FluidSynth is LGPL 2.1 or later and isn't a hindrance here.
- The Play copy links `com.android.billingclient:billing:9.2.1` (`app/build.gradle.kts:150`). The app's own credits page names its licence: Android Software Development Kit License (`HelpScreens.kt:137`). That licence forbids copying, changing and passing on the SDK
  "except to the extent required by applicable third party licenses", and gives no source ([terms, 3.3 to 3.5](https://developer.android.com/studio/terms)).
- GPLv3 section 10: no "further restrictions" on those who receive the program. Section 12: who can't meet both the licence and another duty "may not convey it at all". Section 1 leaves out *System Libraries*; section 7 lets a rights holder add a permission ([GPLv3](https://www.gnu.org/licenses/gpl-3.0.html)).
- The FSF: a GPL program that links a library outside that exception needs a permission, and only the holders of the copyright can give it, **all of them** when the code has parts of others ([GPL FAQ, GPLIncompatibleLibs](https://www.gnu.org/licenses/gpl-faq#GPLIncompatibleLibs)).

### Reading
- The billing library isn't a System Library: it comes inside the app, not with Android. (The other view: it only serves to reach the Play Store, a part of the phone. The Play Store isn't an "essential component" of Android like its kernel, so this is weak.)
- So the Play copy that is with testers now most likely isn't covered by PAW's licence. The one harmed would be PAW's author, and TAP's. Under section 8 a breach that stops is healed after 60 days without a complaint.
- Deivox's own code can carry the permission by the owner's word alone. PAW's and TAP's can't.

### Ways out
| | What it takes | What it costs | Left over |
| --- | --- | --- | --- |
| **(a) A Play copy that sells nothing** | section 2 | nothing: buying there is shut today anyway, as no `PLAY_SERVICE_ACCOUNT` is set | none for billing |
| (b) PAW's author allows it in writing | one message to one person | nothing | TAP's two effects: also ask, or leave them out of that copy |
| (c) Replace what is left of PAW | weeks, and a clean way of working | a lot of usage | TAP as well |

**Suggested: (a) now, (b) alongside.** With (b) the shop can come back later without a rewrite. A permission as the FSF words it: "Additional permission under GNU GPL version 3 section 7: if you modify this Program, or any covered work, by linking or combining it with
the Google Play Billing Library (or a modified version of that library), containing parts covered by the terms of the Android Software Development Kit License, the licensors of this Program grant you additional permission to convey the resulting work."
Writing to PAW's author is the owner's to do or to approve.

Not looked into: other closed parts. `app/build.gradle.kts` has no other Google library today. **Google sign-in would bring the same question** if it uses `googleid` or `credentials-play-services-auth` in the app; signing in through the browser doesn't. For Codex to know before it is built in.

## 2. A Play copy without payments

### Confirmed
- Google allows it: "Google Play allows any app to be consumption-only, even if it is part of a paid service", and such an app may say that something can be bought elsewhere, without a direct link ([answer 10281818](https://support.google.com/googleplay/android-developer/answer/10281818)). Leading people from inside the app to another way
  of paying is limited ([Payments policy, section 4](https://support.google.com/googleplay/android-developer/answer/9858738)). In the US more is allowed through Google's programs for it; not needed here.
- The code is made for it. What is sold sits behind one interface, `Till` (`ShopScreen.kt:43`), and each copy brings its own `OurTill` from its own folder (`app/build.gradle.kts:110-112`).

### What it takes (about half a day; not built, since this phase is research only)
1. A third folder, `app/src/quiet/kotlin/.../OurTill.kt`: never open, no library. `-PvaPlay=true` uses it; `-PvaPlayShop=true` brings Google's back after (b) or (c).
2. Where the till is shut: no "Buy", "Be a member for ..." or packs (`MemberScreens.kt:87`, `ShopScreen.kt`, the shop's entries in `SocialSession.kt:308-312` and in Barvis's answers). Credits earned, and a membership bought on the website, go on working.
3. The links to `/terms` (`ShopScreen.kt:89`), and the "Buying on Deivox" link in the foot of `/rules` and `/privacy`, lead to a page about paying by card. In that copy they open a version without it (PR-022).
4. The release check turns round: the bundle has neither `com/android/billingclient` nor `vending.BILLING` (`native-alpha-validation.yml:120` asks for the opposite today).
5. Play Console: "contains in-app purchases" off, products left alone, Data safety without purchase history from the app.

What is lost: nobody can buy in the app from Google Play. They can on the website. Google's 15 to 30% isn't due either. **Suggested for the first public release.**

## 3. California's age rule from January 1, 2027

The Digital Age Assurance Act, Civil Code 1798.500 to 1798.504: AB 1043 (2025), changed by AB 1856, chapter 184 of 2026, approved and filed September 10, 2026
([chaptered text at LegiScan](https://legiscan.com/CA/text/AB1856/id/3458545); the state's own page couldn't be reached from here:
`leginfo.legislature.ca.gov`, bill 202520260AB1856. Compare before relying on a word of it).

### Confirmed in the text
| | |
| --- | --- |
| Who | A "developer" is "a person that owns an application" in a covered application store. No size below which it doesn't hold |
| What | "shall request a signal" from the system or the store when the app is **downloaded and launched** (1798.501(d)(1)(A)). Not at every sign-in (1798.504(h)) |
| The answer counts | Whoever gets a signal is taken to **know** the age range, wherever the person uses that app, website included ((d)(2)(A)). It is the main sign of age, unless there is clear and convincing information otherwise ((d)(3)) |
| Limits | Use it to obey the law, ask no more than needed, don't pass it on ((d)(4)). Don't ask for one the law doesn't call for ((e)). Don't prompt people to change their age |
| Age ranges | Under 13, 13 to 15, 16 and 17, 18 and over |
| Apps people have already | Updated since January 1, 2026 and downloaded before January 1, 2027, with no signal yet: ask **before July 1, 2027** (1798.502) |
| Penalties | Only the Attorney General sues: up to $2,500 per affected child when negligent, $7,500 when intentional. A good-faith effort protects from wrong signals (1798.503) |
| **Apps for adults only** | **No exception in the text** |
| Websites | The duty to ask is tied to apps in a store. The website isn't one, but a signal the app got counts there too |

### Google's side
- Play Age Signals gives age ranges for California "on a mandatory basis" from January 2027 ([regional protections, updated Dec 15](https://developer.android.com/distribute/age-appropriate-experiences/regional-protections)). Google says it is up to each developer to find out which laws apply.
- There are **two ways to ask** ([which to use, updated Dec 2026](https://developer.android.com/identity/age-signals/use-with-play)): `com.google.android.play:age-signals` for apps from Google Play, and since December 2, 2026 `androidx.credentials.agesignals`, 1.0.0-alpha01, for apps from
  anywhere else ([release notes](https://developer.android.com/jetpack/androidx/releases/credentials-agesignals)). California is covered by both from January 2027.
- The second one's main part is AndroidX, which is normally Apache 2.0 and fits the GPL. The part that gets the answer, `agesignals-provider-play-services`, reaches Google Play services. **Neither licence was read here**: the files are on a host this machine can't reach. Look into both `.pom` files before choosing.

### Reading
- **It most likely applies to Deivox**, although only adults may use it: the text has no exception, and the owner has an app in a store. The other view: the law is about children, so an adults-only app that turns minors away has nobody to protect. Nothing found says the state shares that view.
- **From the first launch after January 1** for new downloads; for the testers' copies, by July 1. Internal testers in California are few, and the penalty is counted per affected child. The risk today is small; for a public release it isn't.
- The copy handed out outside Google Play: Deivox's own page isn't a store of *third-party* developers' apps, so the duty to ask is doubtful there. The Jetpack way would cover it anyway.
- A closed library for the signal meets the same licence question as billing. The difference: here the law asks for it, and GPLv3 section 12 gives no way out of that. So the permission from PAW's author (1b) should name the age library too.

### What that means for the build (with Codex, who has sign-in and onboarding: PR-010)
1. Ask on first opening and at joining. Under 18: no account, nothing kept. 18 and over, or no answer: go on, with the person's own confirmation as today. An error never locks an adult out.
2. Keep "18 or over: yes, when, from where", never the range or a birthday. Leave it out of every log.
3. A signal under 18 for somebody who has an account closes the app and the website for them until they show otherwise. How they show it, and what happens to their songs, is the owner's to decide.
4. In Play Console: audience 18 and over, and "Restrict minor access" on. Useful, but nothing found says it takes the place of asking.

### Corrections to the earlier note (`age-check.md`, Dec 27)
Right: the date, the duty, the penalties, the good-faith protection. New since: an open Jetpack way exists, so "the one to use is closed" isn't the whole choice any more; the duty not to ask where no law calls for it; what is known in the app counts on the website; the date for copies people already have.

### Open, and who could answer it for free
- Whether an adults-only app has to ask: the California Attorney General's office takes questions from businesses and may publish guidance. None found.
- Whether the billing or age library is a System Library: the FSF's licensing team answers questions about free programs by mail (`licensing@fsf.org`).

## Other states, in one line each
Texas: Google verifies ages and gives signals for eligible people there; the same call would cover it. Alabama: expected in mid-2027. Utah and Louisiana weren't on the page read. Not researched further, as the assignment named California.
