# Social

The side of Deivox where songs are heard, judged and battled. Features and flow follow Rap Fame, which is
what the owner asked for; the look is Deivox's own, and nothing of Rap Fame's recorder was used.

## Shape

- **Backend:** `social/worker/`, one Cloudflare Worker with D1 and R2. Its README has the rules, the storage
  and account safety, and the steps for putting a version live.
- **App:** `app/src/main/kotlin/org/paw/app/social/`. The bottom bar is Feed, Studio, a big +, Discover and
  your own page. Studio is the song list, and songs still open full screen.
- **Offline:** the studio needs no account and no connection. The social screens say when they can't reach the
  server. Only the social code goes online.

## Discover and blind reviews

- **Featured artists** rotates the team’s picks hourly. Choose a public song in the team tools, turn on **Feature artist**, and write a short introduction. It runs for seven days. A second pick for the artist replaces the first. Turning the switch off removes it. The artist and credited collaborators cannot pick their own song.
- **First listens** prioritizes songs released in the last 30 days with fewer than ten distinct organic listeners. Songs the viewer has already heard are skipped here.
- **Emerging artists** requires fewer than 500 followers, at least three distinct organic listeners and a positive score. Each listener contributes two points for finishing at least 90%, two for coming back on a different day and one for liking the song. Divide the total by the number of listeners plus five to temper very small samples. Promoted, shared-link and radio plays, self-plays and credited collaborators are excluded. Completion is a client report checked against elapsed server time. Repeated plays on the same day cannot add points.
- A performer appears at most once across the three sections. Automated picks refresh every two minutes. The server checks visibility and blocks on each request. These are playable queues. Placement cannot ensure that a person listens.
- **Listen** (from Discover) has stations, a week of one's own, what was played and liked, and a way to look around by sound and feel. How songs are chosen and what is kept about a listener: [listener-radio/ARCHITECTURE.md](listener-radio/ARCHITECTURE.md).
- The blind queue prioritizes the first ten free reviews during the first 72 hours, subject to eligible judges. Session and bonus assignments count as feedback alone. They have zero rating weight, cannot break contest ties and add no judge or track chart points. The artist can still read the feedback. A contest entry needs a qualifying review to place.

Weekly and all-time song charts use organic plays. Radio, shared links, crew pushes, member and free pushes, and paid boosts remain in public play totals. The migration adjusts the all-time play count used for ranking where a push or crew source was recorded. Previously awarded prizes stay in place.

The new Worker requires D1 migration `0019_discovery.sql`. Existing reviews and open assignments retain their old scoring status because they lack reliable purchase attribution. Existing clients keep working, but only a client with completion support reports finishes. Test against the local demo town before releasing.

## A posted song and the work on it

The artist can link a song that is out to a project they host (`tracks.collab_id`, migration `0027_track_collab.sql`). It starts from a copy of a studio song, or an open project is picked. The link opens the project's lobby and nothing more: recordings, lyrics and the mix need membership, which the host gives.

Who sees the button: the host always; whoever is in it or was asked; anybody signed in while the project is open to all and has something in it. Not somebody taken off it, nor either side of a block. It goes by itself when the project is posted or called off.

The app and the website both hide everything about it as long as the server doesn't say `canLinkProject`, and an older app ignores `collabId`, so either can go first. The database step has to come before the server.

## Which file does what

| File | What it does |
| --- | --- |
| `SocialSession.kt` | Who is signed in, which screens are open, what plays, what is on its way up. One for the whole app |
| `SocialApi.kt`, `SocialModels.kt` | Talking to the server, and what comes back |
| `SocialPlayer.kt`, `PlaybackService.kt` | Streaming a song, and keeping it going with the app put away |
| `PulseJob.kt` | News as phone notifications, looked for about every 15 minutes |
| `OpusExport.kt` | A finished mix to Opus (128 kbps, with a 30-second preview at 96) and the shape of its sound |
| `Uploads.kt`, `UploadService.kt` | Everything on its way up: kept on disk in `files/outbox`, sent one after the other, picked up where it was |
| `Drafts.kt` | What is written on a form, kept as long as its screen is open |
| `Tagging.kt` | Who is on a song: the field with its list of people, and the question they get |
| `Listens.kt` | Listens on their way to the server, kept until it has them |
| `Problems.kt`, `HelpScreens.kt` | Problem reports, kept until the server has them; credits and licenses; newer versions |
| `SongNote.kt` | `deivox.json` in a song's folder: the beat it is on and the battle or contest it is for |
| `PasswordKey.kt` | Makes the key that is sent in place of a password |
| `Pictures.kt`, `PictureTools.kt` | Fetching and keeping pictures; picking and cutting one |
| `SocialShell.kt` | The frame: tabs, mini player, uploads, sheets |
| `Look.kt`, `Glyphs.kt`, `Cards.kt`, `Actions.kt` | What the screens are made of. Icons are Lucide's |
| `FeedScreens.kt` … `TeamScreens.kt` | The screens |

`MainActivity` hands the session a `StudioDoor`, the only way from here into the studio: open a new song on a
beat, open one on its lyrics, list the exported mixes. The studio knows nothing of the rest.

## Who is on a song

"Collaborators", when a song is posted and when it is changed later, wherever it was made. Typing shows people on Deivox;
whoever isn't here goes on as a name, which can make room for them once they have joined. People are asked first
(`feat_asks`): the song page and Activity's Invites have "Put me on it" and "No". A yes puts it on their page and shows it as
a collab everywhere; a no is kept for 30 days. Whoever is on a song can take themselves off, and nobody on it, or asked
to be, judges it. At most ten people on a song, and 30 asked a day.

Somebody who judged the song before can still say yes (`unjudge` in `judge.js`). Their marks and words come off it and its
score is counted again from the others. The credit, their rank and the week's tasks stay theirs, and the song isn't served
to them again, also if they leave it. The artist isn't told, in no notice and no answer. What the artist can see is that
the song has one rating less, so whoever watches the number while the yes comes in could guess.

## What a judge's words are worth

Live since 26 December 2026, after the owner had seen what it gets wrong. A rating counts for the song whatever is written. The
credit is for words that help, sorted by rules (`critique.js`, English only, no language model):

- **pays**: names a part of the song and says what to change or keep, written for this song, and in line with the marks. Harsh
  is fine.
- **pays nothing**: empty, generic, about a part but saying nothing of it, or the opposite of the marks. The artist's
  "Helpful" still earns the judge a credit, which is the way back for whatever the rules miss.
- **lowers the rank**: insults with nothing in them, and the same words pasted on another song.

The rank (`ranks.js`) is 0 to 100 from the last 50 ratings: what the words were worth (55%), how close the marks come on the
hidden test songs (20%), and what artists say (25%). An artist who waves off all useful but tough feedback counts for less,
down to a fifth. Names from 0, 40, 60, 71 and 82: Shaky, Fair, Good, Sharp and Golden ear; New judge before ten ratings.
Artists see the rank a judge had when they wrote, never who, and it stands nowhere else, since in a small town a rank on a
page would be a name. Ranks and credits are all it touches: weights in the charts, muting and banning are as they were.

`test/comments/` has 496 made-up comments in five sets, sorted by hand first. The fifth had not been seen by the rules:
22 of 25 useful ones paid, 28 of 28 empty ones not, 4 of 10 insults caught (the others paid nothing but cost no rank).

## Featured in Hot

A song the team features stands in Hot right away for 24 hours, and comes back 36 hours after it first went in, then after
72, 108, 180, 288 hours, each gap the sum of the two before. It uses the slots that songs sent to Hot use, so it can't
crowd anybody out, and comes with no label that says it was bought (`featuredTurn` in `feeds.js`).

## A verse, from beat to battle

1. A battle, a contest or the beat library asks for a verse. `Goal` says what it is for.
2. "Record on it" fetches the beat, opens a new vocal song on it with the tempo set, and writes the note.
3. Exporting that song offers to send it where it was meant to go. A file or an older mix can be sent as well.
4. The mix is read, never changed. Opus and preview go up, then the song is published and the battle opened or
   answered. If the server says no at that last step, the song is taken back down. A lost connection is waited out,
   and every step can be asked for twice without happening twice.

## Numbers

The server's database keeps every count itself, by triggers (migration 0007), so code never adds or subtracts one.
A play is five seconds heard, once a day for each listener and song, never the artist's own. Boosted plays and
listens on shared pages are plays, but not for the charts. `test/counts.js` lists every count with the way to make
it afresh; a new count belongs in both places.

## Look

The studio's colours and lettering. Surfaces are told apart by lightness. Violet is for doing something, gold
for judging and what is won, cyan for on.

## Tests

- `SocialScreens.kt` draws about 55 screens and walks the flows against the real server code, started by
  `DemoTown.kt` with the demo town in it (needs Node 22). `SocialSnapshots.kt` does joining and recovery.
- `SocialOnPhoneTest.kt` does it on a running Android: encoding, uploading, streaming back, the next song in
  the background, a beat into the studio, pictures, notifications, links.
- `cd social/worker && npm test` checks the server's rules.
- A commit message with `[quick]` only compiles; `[quick] [look]` draws the social screens as well.

## Money

`Billing.kt` is the seam only. No Play Billing library, no products, and the server refuses purchases until
payments are switched on, which it won't do before there is a takedown contact and a secured owner account.

## Search

`social/worker/src/find.js` finds what somebody meant, not only what they typed. Names are brought to one shape: small letters, no accents, look-alike letters
(`Ɛ`, `£`, `$`, bold and gothic ones) as the letter they stand for, gaps and capitals as word breaks, "five hundred" as 500, "eight oh eight" as 808. Then they are compared as a
whole without the gaps, and word by word over the title, the artist, who else is on it, the hashtags and the genre. Slips cost by how likely they are: a
doubled letter or two swapped ones little, a neighbouring key or a wrong vowel a bit more. Where the spelling is far off, the sound decides (`fenix`, `Phoenix`).

Every hit has a score from 0 to 1. The name itself weighs most, a guess never stands above what was typed right, and next to a sure hit the far-fetched ones are left out.
Between equals, people you follow and what is known better come first. It is behind every search box: artists, songs, battles, beats, crews, playlists, chat
rooms, and @names. A line of a song's lyrics, typed as it is written, finds the song.

It reads up to 4,000 of each kind for a search and compares them in the server (about 10 ms for 3,000 names). When there are more than that, whatever has the typed
words in it still comes up; for the slips it would then want an index of its own.
