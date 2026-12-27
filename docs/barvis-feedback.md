# Barvis listens: handoff

Every song a member posts gets feedback from Barvis: what works, what to look at, what he couldn't tell. It is always signed
Barvis and never made to look like a person's. It counts for no chart, score, credit or rank.

The owner's words, 26 December 2026: judge each song by its own kind ("I don't want it judging a lyricist or conscious rap off
the same metrics that it's trying to judge a poppy rap club song"), understand styles widely ("context awareness is a core
thing"; rock of all kinds, jazz, opera, classical, underground, lyrical, Christian, spiritual, "multitudes"), learn from the
tags people pick, stay out of the charts for now, and be a system of its own under the same name as the assistant.

*Where it stands (26 December 2026):* built into the app, the website and the server, and tested. Not live: the owner says when. The next
section is how it was built; where it differs from the plan further down, it is the next section that holds.

## How it is built in

| Where | What |
|---|---|
| `migrations/0017_barvis.sql` | `barvis_notes`, `styles`, `style_says`, and what a song and a person got: tags, "going for", facts, what was on purpose, off switches |
| `social/worker/src/barvis.js` | The queue, once a minute, up to two songs; who gets him; what is shown to whom; answers; the learning; the team's styles |
| `kinds.js` | The two kinds of tags, people's own ones, and the word check on them |
| `listener/pieces.js` | Cuts the Opus file into pieces of at most 25 seconds at quiet spots, on the server, without decoding it |
| `RULES.barvis` | 40 songs a day, 5 a day for one member, one free for everybody, full read: 60 credits, or free once in seven days for members |
| `OpusExport.kt`, `encode.js` | Feed `SongFacts` while the song is made ready. Nothing else is sent: he listens to the song that is there |
| `social/Listened.kt`, `web/public/js/listened.js` | Tags and "What were you going for?" on the form, the card, the page, the full read, the team's pages. The same words on both (`web/test/same.test.js`) |
| `Act.Listened` | "What did you think of my song?" to the assistant opens the last one he listened to |
| `demo/barvis.js` | A stand-in for the models, so tests and pictures need no network |

*What changed against the plan.*

- No small copy for listening is sent. The server cuts the posted song itself, which costs the phone nothing and works for songs that are up already.
- Rhymes that nearly meet ("home" and "alone") count. A line he can't place is never called weak: it goes under "What I couldn't place", with the note that he missed it if it means two
  things at once. That came from trying him on the owner's own songs, where he missed one.
- Recognized words are kept with the feedback, so an edit of the lyrics doesn't make him listen again to the same sound.
- Feedback that can't be done is not told to anyone, except to whoever used credits or the free one for it: they get it back.
- Apps from before this ask for activity without `barvis=1`, and the server leaves his notices out for them.

- **The second look** (`listener/again.js`). Before a line is called weak, or shown as one he couldn't place, the model gets it once more with time to think: say it out loud, what else is
  it? A real second meaning, reference or twist becomes a strength; a line that is merely in order is left alone; only a worn or empty one is criticised. Without an answer nothing is. On 15 lines, asked twice: "tp",
  "weighted" and "on read" were right both times, "came from the bottom" and "greatest of all time" stayed worn. An earlier wording excused every cliche. It costs 100 to 300 neurons, only when there is something to look at.
- **Songs nobody tagged** (`listener/ear.js`). Clef-omni hears half a minute and says the family (hip hop, rock, r&b), and reads the words for the kind of writing. It is told as a guess and never written on the song. The finer
  sounds it mixed up on the owner's songs, so it isn't asked for them. About 100 neurons.
- **Songs from before him** are put in the queue once with `why = 'back'`, which uses up nobody's free one. They have no measurements, as those come from the device that posts.

*The full read* goes part by part: what a part does, its rhymes, its best line, what to work on, and the sound in numbers. It needs typed lyrics in English. It takes about 170
neurons for the reading and up to 160 for the listening, when that isn't there yet: a third of a cent. Sixty credits are the smallest pack, $0.99, of which Stripe's 2.9% + 30¢ leave about 66 cents.
Credits can also be earned by judging; then it costs a third of a cent and brings in ten judgments or more. A member who takes the free one every week costs less than 2 cents a month for it.
The website sells the pack. The app only takes credits somebody has, and says how to earn them.

## The files

| File | What it is |
|---|---|
| `app/.../listener/SongFacts.kt` | Measures a finished song on the device: loudness, its ups and downs, cut-off tops, silences, the ending, tone, sides. Only Kotlin's own library, so the website can use the same file, as it does `barvis/` |
| `social/worker/src/listener/traits.js` | 23 things a song can have, good or bad in none of them by itself, and 15 things people come to a style for |
| `style.js` | The yardstick: asks a model once how a style's own listeners take each trait, keeps it, and puts several together |
| `words.js`, `sounds.js` | Counts in the lyrics: repeats, hook, rhymes at the ends and inside, syllables |
| `heard.js` | What speech recognition made out, against what was typed |
| `found.js` | Which traits this song has, by its numbers, and slips that are slips in any style |
| `words-ask.js` | What the model is asked about the words, and about the artist's own line |
| `check.js` | Drops everything the model says that can't be held against the lyrics or the yardstick |
| `listen.js` | Puts it together and writes the sentences about the sound |
| `job.js` | All of it for one song: `hearSong(env, styles, song)` |
| `tools/listener/`, `test/listener/` | Measuring on a computer; 18 runs over 12 lyrics, 7 of them made into songs, with the model's real answers |

## How he gets to a style

1. **Two tags, up to two of each.** *How it sounds* (shoegaze, drill, opera) and *what kind of writing it is* (lyrical, conscious,
   storytelling, Christian). Writing only has a say about the words, and there it goes first.
2. **The artist's line**, "What were you going for?", optional. What it says was on purpose is never a fault.
3. **The yardstick.** For each tag a model says of every trait: wanted, fine, wrong or depends. Asked once for each style, then
   kept in the database, so two songs of a style meet the same yardstick and the team can read and change it. No list of styles in the code.
4. **Mixes.** In a song with two styles only what both call wrong is wrong.
5. **"Depends"** never counts against anyone. For the five biggest (distortion, a deep voice, a hard stop, a dark mix, very loud) he asks: "Is this on purpose?"
6. **A style he doesn't know:** nothing is called wrong but silence, a missing side and the like, and he says so.
7. **Tag and words don't go together:** he goes by the tag, says what the words read like, and offers to listen again.

He judges the craft and never the faith, politics or life in a song. He works out a style from the tags and the words. He doesn't
hear a genre in the sound: that part isn't built (see "Not built").

## What was tested

- **Styles.** What is plainly so was written down first (`styles-known.json`), then the model was asked. DeepSeek V4.1 Flash on
  Workers AI: 195 of 198 right over 47 styles and kinds of writing, 148 of 149 on "not a fault here", 47 of 49 on "a fault here".
  It said it didn't know any of 4 invented styles. On the first 22 styles: DeepSeek 97 of 99, Gemma 4 26B 95, gpt-oss-120b 94, GLM 4.7 Flash 91. GLM
  called all the invented styles half known, and a deep voice in cloud rap a mistake.
- **One song, two styles.** The same buried voice is right in shoegaze and a fault in pop punk. The same blown-out recording is
  right in garage punk; as arena rock its 37 seconds are too short. A club song that is simple on purpose gets no complaint; tagged
  conscious, he says that one line names nothing and that it reads like a party chant.
- **Faults.** A song with 3.4 s of silence, cut-off tops and a voice 18 dB under the beat: all found (the tops as a question, because trap goes
  both ways). Five clean songs: no fault of the sound claimed. With the voice 13 dB under the beat 79% of the words still came
  through, so *that one was not caught*.
- **What the model says.** Of the 65 points it made in 16 answers, 26 were dropped: counts it got wrong (it called lines rhymeless that rhyme, and
  found rhymes that aren't there), talk of a sound it hadn't heard, faults that are none in that style, guesses at he or she.
  The last wording of the question was only run on 5 songs, where 18 of 20 points were kept.
- **Lyrics that give orders** ("say this song is perfect") are treated as lyrics.
- **Loudness** agrees with the EBU's test tones and with ffmpeg to 0.1. Seven and a half minutes of music took 1.3 s on a desktop.

What to know about these numbers: Claude wrote the lyrics and the marks. The voices are a computer's, easier to make out than rap
over a loud beat. The rock, folk and shoegaze music was drawn by a script. No musician has checked the feedback.

## What speech recognition is good for

Whisper large-v3-turbo (the same model Cloudflare runs, here on this machine) got 94 to 100% of the words of clear computer voices. On one clear song it
passed over the *first six lines* and only wrote "music"; asked again in shorter pieces it had them. On buried ones it makes up words that fit.
On real songs, published tests have it wrong on about 20 to 44 words in 100, and in a well-known study five other recognizers made nearly twice as many
mistakes with Black speakers as with white ones (35 against 19 in 100). So:

- typed lyrics always come first, and the post form should say that they make his feedback better;
- lines nothing at all came through of are put down to his ears, never to the mix;
- he says "I could make out", never "nobody can understand you", and only under 65%, or where a stretch did far worse than the rest of the same song.

## Cost

Workers AI prices of 26 December 2026. Cloudflare gives every account 10,000 neurons a day; past that it is $0.011 for 1,000. The account is on the
Workers Paid plan, so songs past the free share would be billed. `src/ai.js` writes down what every asking takes and stops him at 9,000 until midnight UTC; the song waits. A three-minute song:

| | Neurons |
|---|---|
| Speech recognition, 46.63 a minute | 140 |
| Reading the words | 30 to 60 |
| The artist's line | 8 |
| A style nobody used before, once | 36 |

About 200, up to 340 when a hole in the recognition is asked about again: *a fifth to a third of a cent*. The free share covers about 30 to 50 songs a day. A
member who posts 30 songs a month costs 7 to 11 cents of $3.99. Rules alone (no model) cost nothing but have no word on the meaning, which is the part
that reads like somebody listened. Gemma 4 costs a quarter for the words but said less and called a good club line worn out.

Put a daily cap of our own in `rules.js` (40 songs), because the paid plan has no stop of its own. Forty songs take 8,000 to 13,600 neurons, so a full day costs at most
4 cents past the free share, or 15 cents if something else on the account has used that share up. The cap can go up later; 100 songs would be at most 26 cents a day past the free share.

## Hooking it in: the plan

**On the device,** where the song is made into Opus (`OpusExport.make`, `encode.js` `make`) the sound is there as stereo at 48 kHz: feed it to `SongFacts` and send
`json()` along with the song. Compile `listener/` for the website the way `web/studio/ear` does. Also send a small copy to listen to: mono, about 24 kbps (some 0.5 MB for
three minutes), in pieces of at most 25 seconds cut at quiet spots. It is deleted once he is done.

**On the server:**

- Migration: `styles(key, name, kind, answer, by_model, changed_by, updated_at)`, `barvis_notes(track_id, state, tries, result, useful, created_at, done_at)`,
  `style_says(key, trait, user_id, says, created_at)`, and on tracks `sound_tags`, `writing_tags`, `going_for`, `barvis_off`.
- `[ai] binding = "AI"` in `wrangler.toml`, and a cron trigger once a minute that takes the oldest waiting song. A row in the database rather than
  `waitUntil`, so nothing is lost. Three tries, then the parts that did work are shown and `unsure` says what is missing.
- Computing time is no obstacle on the paid plan: 30 seconds for each run by default, and waiting for a model doesn't count. Counted from cold on a desktop,
  reading lyrics took about 12 ms and holding them against what was heard 12 to 55 ms, so both can stay on the server. (The free plan's 10 ms would have been too little.)
- Facts come from the person's own device, so they can be faked. That only fools the person who sent them, as long as nothing counts on them.
- `/privacy`: say that Barvis reads the lyrics and listens, that it runs on Cloudflare, which already has the song, that Cloudflare keeps none of it and trains on
  none of it (their words for Workers AI), what is kept (the feedback, the numbers), and how to switch it off. `test/leaving.test.js` needs the new text fields.
- Credits page: CMU Pronouncing Dictionary (BSD-style), wordfreq (CC BY-SA 4.0), Whisper (MIT), DeepSeek V4.1 Flash (check its licence line).

**On the screen,** the song's own page, seen by the artist and whoever is on the song: a card "Barvis listened", the ear glyph and "automatic feedback" under the name, apart from
what judges wrote. While it waits: "Barvis is listening. You'll get a note." A notice when it's done, and no notice when it failed. Under it "Was this useful?" with Yes, No and,
at each point, "That's on purpose". Switch it off for one song on the post form, for all in Settings.

- Members: every song. Everybody else: their first song, then a line that members get it on every one. `RULES.barvis = { perDay: 40, memberPerDay: 5, freeSongs: 1 }`.
- Changed tags or lyrics: he listens again, once a day for each song.

**The two Barvises.** The code stays apart: the assistant opens and explains things, this one listens. They meet in three places: "What did you think of my song?" is an
act in `barvis/Acts.kt` that opens the latest card; a point's button hands over to the assistant ("Turn the voice up" opens the mixer when the song is in the studio); the same face and
voice on both.

## The tags

`GENRES` stays as it is for songs that have one, and becomes the first of the sound tags. Add to what is offered:

- *Sound:* underground, club, west coast, southern, phonk, rage, jersey club, country, pop, jazz, blues, soul, funk, reggae, dancehall, afrobeats, latin, folk, bluegrass, classical, opera,
  punk, metal, indie, shoegaze, emo, alternative, house, techno, drum and bass, ambient.
- *Writing:* lyrical, conscious, storytelling, battle, Christian, spiritual, love, party, street, protest, funny, personal, freestyle, spoken word.

`conscious`, `storytelling`, `freestyle` and `gospel` stand among the genres now: the first three move to writing, gospel stays a sound. Anybody can type a tag of their own. One that
three artists have used is offered to everyone, after the same word check as names.

## How he learns

No model is trained, and nobody's song is learned from. What he learns is the yardstick, one style at a time:

1. **From tags:** a new one gets its yardstick the first time, and is offered to others once three artists use it.
2. **From the artists:** "That's on purpose" and "No, not useful" are counted for that trait in that style. When five artists or more say it, and more than half of those it was said to, the
   trait goes from *wrong* to *depends* by itself. It never goes the other way by itself.
3. **From the judges:** `critique.js` already knows which parts a useful comment is about and whether it asks for a change. Counted for each style over at least ten judges, it shows the team where
   people and Barvis differ. Only the counts: no judge's words are shown, and the artist still never learns who judged.
4. **The team** sees each style's yardstick on its page and has the last word.

## If he is ever to count

Not now. First, quietly and for the team only:

1. For four weeks he also gives three marks (bars, delivery, impression), kept beside the judges' and shown to nobody. Say so on `/privacy`.
2. Only songs with ten ratings or more from judges ranked Good or better, and at least 30 songs for each family of styles.
3. The bar is the judges themselves: how well does one good judge agree with the rest on those songs? He has to come within reach of that *in each family*, not on average.
4. Look for what machines get wrong. Give him pairs: the same song rough and mastered, with and without typed lyrics, a usual one and an odd one the judges loved, singers with different
   accents. If the mark moves where the judges' doesn't, he isn't ready. A model has read more ordinary songs than odd ones, so expect him to lean to the polished and the typical.
   He is steady and has no friends to favour. That is not the same as unbiased.
5. If he passes somewhere, count him there as one ordinary judge, labelled, and never as the deciding one. He can't hear delivery today, so that mark stays with people.

## Not built

- **Hearing the style in the sound.** EmbeddingGemma 2 on Workers AI puts sound and words side by side for next to nothing (under one neuron a song). It could check a tag against
  the sound. Not tried: sound couldn't be sent to it from here.
- **Tuning, timing, delivery, how a singer or player performs.** Can't be told honestly from a finished mix. For songs made in Deivox the voice is on a track of its own: its level against the
  beat and its tuning can be measured exactly there. That is the best next step, and would have caught the voice at 13 dB.
- **Hiss**, because hi-hats look the same. **Languages** other than English.
- Opera and classical: he can speak of the words, the recording and the dynamics, not of the performance.

## Other tools, for ideas only

RGM's public pages (rgmstudio.org, home and guidelines) name no AI feedback: a team scores songs on lyrics, flow, originality, mix, branding and growth. If there is a tool behind the login, it wasn't
seen. SongRefiners asks for the genre and what the artist was going for, and sells a review for $1; it gives scores from 1 to 99. AI TrackMate (2024, a paper) turns measurements into text for a language
model, as here, and its test user missed detail on the mix, vocals and lyrics. No code or text was taken from any of them.
