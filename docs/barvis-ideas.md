# Barvis: what to try next

Off unless the server has `BARVIS_IDEAS=true`. With it off nothing he says, asks or keeps changes. No migration, and nothing new in the app or on the website. It works beside `BARVIS_LEADS`, and the ideas on the sound need that one on as well.

## Why

Without typed lyrics Barvis suggested nothing, because he can't be sure which words he heard right. Most songs have none, so most reviews said what works and left "Worth a look" empty.

## How (`listener/ideas.js`)

1. **Which lines he can trust.** A line that comes back at another place in the song (nine of ten words, at least ten seconds away, so that a recognizer going in circles doesn't count), or a stretch the recognizer was sure of (`avg_logprob` of -0.4 or more, with no word in the line that is no word). On stored songs with typed lyrics 80 of 100 words were right in lines that come back, against 69 in the others. In an earlier test 74 were right above that certainty and 42 below. The certainty is in what the recognizer returns already; with the switch on it is kept as a fourth item of each stretch in `barvis_notes.heard`.
2. **One thing to try on the words.** The same single question to the model now asks for a change to make and where, not for something to compare. An idea is shown only if it stands on lines he trusts, quotes only those, starts with something to do, and says nothing of how the song sounds. No idea makes more of a line about suicide or wanting to die. With fewer than three lines he trusts, he does what he did before.
3. **One thing to try on the sound.** For what the sound map shows (a drop, a lift, a hook at the same level) there is one idea each, written here. No model.

Both stand under "Worth a look", after at most two faults that were found, with "That's on purpose" beside them as for anything else there.

## Cost

No extra question to the model and no second listen. The answer is a few words longer.

## Checked

Server tests; the question itself on nine songs without typed lyrics and two with; and the ideas on the sound on what was measured in thirteen songs, eight of them sung. After the last try the model is asked for a spare idea, because one of the nine quoted a line he wasn't sure of and was left without; that change itself hasn't been tried with the model. Not run: a real phone, the live server.
