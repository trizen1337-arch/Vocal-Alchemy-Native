# What other parts of Deivox can build on

Version 1 (`CONTRACT` in `social/worker/src/music/contracts.js`). Fields may be added. One that is here keeps its meaning,
and a change of meaning gets a new version. Everything needs a signed in account, like the rest of the server.

## The beat maker hands in a note

`PUT /v1/beats/:id/music` with `{made: {...}}`, by the beat's owner. In the app: `BeatEngine.note(made)` (`BeatNote.kt`).

```json
{"v": 1, "recipe": "deivox-beat 2;style=Trap;base=...", "engine": 1, "bpm": 142, "key": "F# minor", "meter": "4/4",
 "crowd": 35, "sections": [{"name": "Hook", "bar": 8, "bars": 8}], "sounds": ["Slide 808", "Rhodes"],
 "prints": {"Drums": "123", "Bass": "456", "Melody": "789", "Chords": "12"}, "clear": true,
 "drums": {"kick": ["x..x..x...x....."], "snare": ["....x.......x..."]}}
```

* The server reads style, blend, mood, energy, complexity out of the **recipe** itself. A note can't claim words that
  aren't in it. A recipe the beat maker couldn't have written is refused (`bad_made`).
* `sounds` become instruments where the list has a word for them. Others are left out.
* `crowd` is how much stands where a voice would. It is kept as `room`, 0 to 1.
* `prints` tell beats apart. Three of four parts in common count as twins, and the beat's page says how many it has.
* `clear` is whether every sound in it has a licence that allows selling, as far as the beat maker's own list knows.
* **Not proof.** The note comes from somebody's phone, and somebody who tries can write one by hand. It is good for finding
  and labelling. Before a beat is sold on the word of `clear`, a store has to make the beat again from its recipe and look.
* `drums`, optional: up to 16 bars of kick and snare. They give `groove`, how much they push against the beat.
* `{made: null}` takes it back.

**Who sends it:** "Share as a beat" in the beat maker, on Android and the website, once the beat is up
(`BeatRoom.noteOf`, `Uploads.put`, `uploads.js`). A note the server refuses, or a server without the route, never keeps a
beat from going up. A beat that was opened as a song first, changed and exported from the studio goes up without a note,
because the note would no longer be true of it. Nor does the maker of before (`deivox-beat 1`) write one.

## What there is to read

`GET /v1/beats/:id/music` and `GET /v1/tracks/:id/music`:

| Field | What | For |
| --- | --- | --- |
| `words` | `{facet, term, name, sources: [{source, sure, version, at}]}` | search, pages |
| `numbers` | bpm, key, meter, energy, groove, room and what was measured, with sources | beat library |
| `notes` | up to a few true sentences about it | Barvis, Academy |
| `made` | `{by, clear, twins, recipe?}`, or null for a beat somebody made by hand. The recipe only for its owner | "Made with the beat maker" |
| `pocket` | `{bpm, sure, from, key, meter, beats, syllables: [from, to], room, parts}`, or null while nobody knows the tempo | writing on a beat |
| `unknown` | the lists nobody has said anything about | asking for them |

* **Beats that go together:** `GET /v1/beats/match?track=` or `?like=`, or neither for "like what I make". `room=1` leaves
  out beats with little space for a voice.
* **Writing:** `pocket.syllables` is the same sum as `Writer.kt`. `parts` are the sections with their bars.
* **An artist:** `GET /v1/users/:handle/music`: what their songs share, and artists who sound related, each with why.
* **Learning a style:** `GET /v1/explore?facet=&term=`: what a word is part of, what is in it, what is next to it, songs, and
  its station. `GET /v1/music/words` is the whole list with other names.
* **A station from anywhere:** `/station/<key>` on the website, `Route.StationPage(key)` in the app. Keys are in
  [ARCHITECTURE.md](ARCHITECTURE.md#stations).

## Inside the server

`profiles(env, ids)`, `likeness(a, b)`, `choose(pool, how)`, `reason(pick, pool)`, `observe(profile)`, `pocketOf(profile)`.
A catalogue of beats made by the hundred needs `music_facts` rows with source `generated` and nothing else: `putMade`
writes them. The index `music_facts_word` finds beats by a word, and `prints` finds copies before they are put up.

## Adding to it

* **A word:** one line in `taxonomy.js`, then `TAXONOMY` goes up by one. Profiles are made again by themselves.
* **A number:** its name in `NUMBERS` (`profile.js`), and in `COUNTED` (`dmie.js`) if it should count for likeness.
* **A source:** it needs a migration, because the table only takes the six that are there.
