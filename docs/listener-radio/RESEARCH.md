# What brings listeners back: the research, and what was made of it

The owner sent a paper, "Neuroscience-Driven Music Ecosystem Integration" (Dec 31), and asked to use what we can of it to
keep people coming back. Its main sources were looked up again. What we could read ourselves is marked **read**, what we
only saw quoted is marked **quoted**.

## What holds up

| Finding | Source | How sure |
| --- | --- | --- |
| Drums with a medium amount of syncopation make people want to move most; none and very much do less | Witek and others 2014, 66 people, 50 drum loops. **read** | Good for drum loops. The scale of the study also weighs which drum it is, so our number can't be put next to theirs |
| Pleasure comes from the mix of knowing what comes and being surprised | Cheung and others 2019, chords of 745 songs. **quoted** | About chords inside a song, not about which song follows |
| Listeners who hear more varied music stay; those who hear one kind leave more often | Anderson and others 2020, Spotify. **read** | Strong link, but a link: it doesn't prove that variety is the cause |
| What an algorithm picks is less varied than what people pick for themselves | the same, and a field trial with podcasts (Holtz and others 2020): more plays, less variety for each person. **read** | The trial is a real experiment, with podcasts |
| A new song grows on people for about a dozen hearings and wears out after | Sguerra and others 2022, 125,000 listeners. **read** | Good. New releases on one service |
| People enter a kind of music they don't know through its typical songs | Deezer 2025. **read** | Fair. It also favours known artists, which we don't want to copy |

## What was made of it

| Idea | Where |
| --- | --- |
| Something known after a surprise. Seat `A` after each bridge or wild card: a song they like or have played | `dmie.js` choose, `RULES.music.yours` |
| A new song may come back, one that was played 12 times has a rest | `RULES.music.worn` |
| The energy goes in steps. A leap costs a song its place between two others, but never bars it | `RULES.music.jump` |
| A date to come back to: **Your week**, 24 songs, new on Monday and the same all week, so a song is heard more than once | `listening.js` mixOf |
| New songs by artists they follow or like | `listening.js` newFrom |
| One note on Mondays that the new week is there. Off until somebody switches it on | `listening.js` tellMix |
| Variety stays in every line: seats for the unheard, for a neighbouring style and for a wild card | `dmie.js`, tested in `music-fair.test.js` |
| How much the drums of a made beat push against the beat, as a fact of the song | `contracts.js` syncopation, grooveOf |

Taking a finding about chords or drums and using it for the order of songs is our own step. No study we read tested that.
It is cheap to check later: how many come back to Listen in the week after, with and without it, counted for everybody
together and not for each person.

## What was left out, and why

* **Heart rate and other body signals.** The paper itself finds watches too unreliable for this, and it is health data.
* **Sudden loudness as a trick for chills, or loosening the drums by chance.** Both change somebody's song. That is for
  the artist, and random looseness makes a groove worse.
* **Essentia, madmom, CLAP, splitting songs into parts.** New libraries with licences or models that don't fit, and a
  bill for every song. What we need is measured on the phone or in the browser already.
* **MIDI 2.0, Ableton Link, tools inside the studio.** Studio work, which others are doing on their own branches.
* **Streaks, countdowns, "you'll miss out" notes, playing on by itself past the end of a list if they switched that off.**
  They bring people back by pressure. Nothing here does that.

## Sources

* https://pmc.ncbi.nlm.nih.gov/articles/PMC3989225/
* https://www.cs.utoronto.ca/~ashton/pubs/alg-effects-spotify-www2020.pdf
* https://arxiv.org/abs/2003.08203
* https://ar5iv.labs.arxiv.org/html/2210.16226
* https://arxiv.org/html/2212.00592v1
* https://arxiv.org/html/2505.03568v1
