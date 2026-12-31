# Listening on Deivox: how it is put together

Two layers under Radio and Listen. **DMTC** is what is known about a piece of music. **DMIE** is what is done with it.
Neither asks a model anything: all of it is stored words and sums. Code: `social/worker/src/music/`.

## DMTC: what is known, and who says so

**Words** (`taxonomy.js`). 536 in ten lists: sound 233, writing 60, feel 31, moment 19, voice 39, instruments 48,
production 19, rhythm 17, build 14, language 56. A word has a group it belongs to (UK drill is drill is hip hop), other
names it is found under, and neighbours in other groups (phonk and memphis rap). A song can have four sounds, and nothing
asks for "the" genre. Tags that artists wrote themselves stay as they wrote them.

**Sources** (`music_facts`). Each has rows of its own, with how sure it is, the version of what found it, and when.

| Source | Where it comes from | How sure |
| --- | --- | --- |
| artist | tags, "Say more about it", the tempo and key of their beat | 0.9, 0.85 from the beat |
| barvis | his reading of a song he listened to anyway | 0.55 |
| curator | an assigned curator or the team, never on work they are on | 0.97, or "it isn't so" |
| audience | at least 3 people who heard it, more yes than no | at most 0.7 |
| measured | from the numbers the phone or browser takes when a song is posted | as clear as the pulse is |
| generated | the note of the beat maker, worked out from the recipe | 1 |

**One small profile** (`music_profiles`, about half a kilobyte) is made of them. Words from several sources add up. For a
number one source wins: curator, generated, artist, audience, barvis, measured. A curator's "it isn't so" takes a word
out. **What nobody said is not in it.** It isn't guessed, and it counts neither for nor against a song. A change marks the
profile as stale (triggers), and the cleaning every few minutes makes it again, 25 at a time. That is also how songs from
before get theirs.

**History** (`music_history`) keeps what a list was before and after, for the artist and the team, 40 changes a song.

**Against tricks.** At most four sounds, so a song can't be everything. Eight changes a day. Common words count little and
rare ones more, so "hip hop" on everything wins nothing. Listeners only judge what they played, 60 words a day, and never
their own songs. A curator can take a word off.

## DMIE: likeness, a line, a reason

**Likeness** (`dmie.js`, `likeness`). Each list that both songs have is compared, a parent counts for part of its child,
and lists nobody filled in are left out of the sum instead of counting as different. Tempo folds (70 is close to 140),
keys fit by the circle of fifths. The less is known, the closer the result is pulled to "can't say".

**A line** (`choose`) is a row of seats, and every seat asks for something else:

| Seat | Asks for | Of ten, on your own station |
| --- | --- | --- |
| M | most like what the station is about | 4 |
| F | a song hardly anybody has heard, by somebody with few followers | 2 |
| A | one they like or have played, not more than 12 times lately | 2 |
| B | another family of music with something real in common | 1 |
| W | anything | 1 |

Dice are thrown on top of every seat, so no song is always first and none is shut out. Two songs by one artist are five
apart. A song heard in the last three days waits. A leap in energy costs a little. Skips push away what is like the skipped
song for that session only. With very few songs the rules give way one by one, because silence helps nobody.

**What is never read when choosing:** plays, likes and followers as a sign of quality, ratings, boosts, membership,
payments. The one count that is used marks who *hasn't* been heard. A test holds the same dice against changed numbers and
expects the same songs.

**A reason** (`reason`) is shown with a pick only if it is true of that pick: "Dark and 808s, like what you play", "Not many
have heard this one yet", "You like this one", "Something else for a change". A team pick says "Picked by the team".

## The listener

`listening`, one row for each person who changed something or was given suggestions. It holds their switches, what they
want more or less of, a taste of at most 48 words with weights, and this week's mix. The taste is made of plays and likes
that are stored anyway for the counts. **No new record of listening is kept.** Taste leaves out writing and language, which
can say things about a person. No device is recognised and nothing leaves the server.

* *Suggestions from your listening* off: taste and mix are deleted and not made again. Radio, stations and shelves go on.
* *Start over*: nothing from before that moment counts.
* *Clear what you played*: the list is empty and nothing in it counts as known.
* An account with an age hold: nothing personal and nothing marked explicit, whatever is stored. Accounts for minors stay
  off as before.

## Stations

`GET /v1/radio/station?key=`. Everybody's Radio (`/v1/radio`) is as it was: one line for all, with the team's picks marked.

| Key | What |
| --- | --- |
| `you`, `week` | from their own listening; the week stays the same until Monday |
| `new`, `mix` | first listeners; across the map |
| `sound:trap`, `mood:dark`, `moment:driving`, and every other list | by a word |
| `energy:calm`, `energy:steady`, `energy:high` | by energy |
| `artist:handle`, `song:id` | like an artist or a song |
| `list:id` | a playlist of the team's |
| `say:late night` | what somebody told Barvis: "play me a late night station". Words nobody knows give their own station |

A word gets a station once it has enough songs. Listening is free, without ads and without a limit on skips. Featured is
chosen by people and stays a place of its own: no station gives a Featured song a better seat.

Every song is checked again right before it is handed out: live, not removed, its artist not banned, no block either way,
not hidden, not explicit where that is off. Quiet pages (branch `claude/deivox-web-family-pages`) keep their songs in
tables of their own, and nothing here reads those.

## The screens

Website `web/public/js/listen.js`, `player.js`. Android `ListenScreens.kt`, `PlayQueue.kt`, `SocialSession.kt`. The same
screens and words on both. The Radio tab (`radio.js`, `RadioScreens.kt`) is where all of it starts: a dial with Deivox Radio
in front and the stations behind it, what is on, and under it the songs, stations and artists that fit. It is in the bar for
artists and listeners alike; `/listen` opens it too. Turning the dial while the radio plays tunes in to that station; while
it is quiet it only shows it. The player's bar stays at the bottom of every page and opens
the player with its queue. From a song there is a way to its artist, its beat, comments, and into the studio.

## Costs

No AI call anywhere in this, and no new service. The songs to choose from are held for ten minutes in the server's cache
and in memory, at most 1600, at most 12 by one artist. On our test machine a choice takes about 15 ms for 1600 songs, and about
29 ms more when a copy of the server has just started and reads them in. The $5 plan includes 30 million ms of computing
a month (Cloudflare's price page, read Dec 31, 2026). That is some 650,000 lines of songs even if every one needed both,
and more is $0.02 for each further million ms. A page of Listen reads a few hundred rows of the database, most of them by
index; 25 billion a month are included. See "Checks" in the [ledger](LEDGER.md).
