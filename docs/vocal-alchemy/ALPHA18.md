# Alpha 18: knobs that turn, and a new look

Branch `claude/alpha18-knobs`, on top of `claude/alpha17-mastering`. Not merged, not signed, not released. No new effects and no changed sound.

## Knobs

| Setting | Control |
| --- | --- |
| Almost everything on an effect | A turning knob with a coloured ring, up to four in a row |
| One-knob effects, Depth and Space of a preset, mastering intensity, tempo | One big dial with the number in it |
| Graphic EQ, Fine EQ | Faders. A drag up or down moves one, a drag sideways draws a curve |
| Two to five fixed choices | Buttons side by side |
| On and off | A switch |
| Pan | A knob, in the mixer and on the track |

- Dragging right or up turns a knob up. A full turn is 200 dp of travel, whatever its size. A big dial can also be turned by its rim.
- Double tap puts it back to where the effect starts. Settings that have a middle hold on to it for a moment, and the phone ticks there and at both ends.
- While a knob is turned its name and value stand at the top of the card, where the finger does not cover them.
- The ring of a knob with a middle (gain, pan, pitch) fills from the middle.
- A drag that starts on a knob turns it and does not scroll the card. One turn is one undo step.
- Screen readers can read and set every knob.

## Effects

The panel slides up under the timeline, so the track stays in sight and other tracks can be tapped while it is open. The handle makes it taller, smaller or closes it. In landscape it stands on the right.

From top to bottom: presets as chips, with the list of all of them behind the button in front; the chain as tiles in the order the sound runs through them; and the one that is open, with its switch, its knobs, its place in the order and Remove. The first tile, Rack, holds Depth and Space for the whole chain.

## Look

- Colours come from the Deivox logo: dark blue surfaces told apart by lightness and not by outlines, violet for actions, cyan for what is switched on, the track's own colour for its knobs.
- Lettering is Onest (SIL Open Font License, `third-party-licenses/onest-OFL-1.1.txt`), with figures of equal width so that values do not jump.
- Mixer: rounded strips in the track's colour, fader caps, a pan knob over each fader.
- Track tools: Track, Tune, Effects, and Pads or Keys. The open one has the track's colour, white means that something is on it.
- Song settings, input and output, tuning, mastering and the effect list use the same cards and switches.

## Fixed on the way

- Recording over an old take: the old take could be heard for a few milliseconds when recording stopped.

## Not checked

Nothing here has run on a phone. The screens were drawn and operated by tests at three sizes, upright and in landscape; how a knob feels under a thumb is still to be found out.
