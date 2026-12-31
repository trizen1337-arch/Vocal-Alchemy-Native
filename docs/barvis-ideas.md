# Barvis: what to try next

Off unless the server has `BARVIS_IDEAS=true`. With it off nothing he says, asks or keeps changes. No migration, and nothing new in the app or on the website. It works beside `BARVIS_LEADS`, and the ideas on the sound need that one on as well.

## Why

Without typed lyrics Barvis suggested nothing, because he can't be sure which words he heard right. Most songs have none, so most reviews said what works and left "Worth a look" empty.

## How (`listener/ideas.js`)

1. **What a line is worth.** Sense counts for more than each word (Trizen, Dec 31). *Clear* is a line that comes back at another place in the song (every word, at least ten seconds away, so that a recognizer going in circles doesn't count), or one the recognizer was sure of (`avg_logprob` of -0.4 or more, every word a known one). On stored songs with typed lyrics 80 of 100 words were right in lines that come back, against 69 in the others; in an earlier test 74 were right above that certainty and 42 below. *Broken* is a line with fewer than three words, with more than four odd words in ten, or heard below -0.9. All others *make sense* until shown otherwise. The certainty is in what the recognizer returns already; with the switch on it is kept as a fourth item of each stretch in `barvis_notes.heard`.
2. **One thing to try on the words.** The same single question to the model now asks for a change to make and where, not for something to compare. Of a line that isn't clear the model first has to say what it is trying to say. If it can't, the line isn't used. If it can, the artist reads "What I took from it: ..." with the note, and an idea about it says that a word may be wrong. A line that isn't clear and shares most of its words with another is taken for that one misheard, and nothing is made of the difference. The model brings two ideas; its best goes first, an idea that would end in two places is cut down to one, and nothing is cut after the last line. An idea quotes only what was heard, starts with something to do, and says nothing of how the song sounds. No idea makes more of a line about suicide or wanting to die. With fewer than three lines that aren't broken he does what he did before.
3. **One thing to try on the sound.** For what the sound map shows (a drop, a lift, a hook at the same level) there is one idea each, written here. No model.

Both stand under "Worth a look", after at most two faults that were found, with "That's on purpose" beside them as for anything else there.

## Cost

No extra question to the model and no second listen. The answer is a few words longer.

## Checked

Server tests; the question as it stands now on nine songs without typed lyrics, and an earlier wording on two with; and the ideas on the sound on what was measured in thirteen songs, eight of them sung. Then on nine others picked at random, where only four of nine ideas were good ones: a rule that put anything but "repeat it" first had passed over the model's better ones. It is gone, and on the same answers all nine hold up. That, and the rules on misheard lines, an end in two places and the last line, were settled on answers already given, not on new songs. Not run: a real phone, the live server.
