# Samson C01U Pro test on a phone

**Status: begun.** The owner's first recordings on 29 December were clean; the results are in [the handoff](HANDOFF.md#first-physical-results).
On a Galaxy S23 Ultra, steps 1, 5 and 6 pass. Step 2 works once the timing is known. In step 3 the noise floor moved 7.4 dB between two runs, in a home with animals and other sounds. Step 4 and part 2 are open. This page builds on the A/B table in
[usb-audio-reliability.md](../usb-audio-reliability.md) and adds calibration, order and pass marks.

## About this microphone

From [Samson's manual](https://www.bhphotovideo.com/lit_files/601743.pdf) and
[the C01U manual](https://c3.zzounds.com/media/C01U_ownman_v4-b4ef4bd5cd734d343c48a9e6da05ba18.pdf), read on 30 December 2026:

- It is a mono microphone. The older C01U's manual gives 16-bit, 48 kHz. The Pro's manual names no format, so the report from step 3 is what counts.
- **It has no gain knob.** Its level is set by the computer it is plugged into, and Android shows no such control. "Reduce input gain at the interface" can't be followed here: move back instead.
- The light flashes red when the microphone itself clips. That is before Deivox and can't be repaired later.
- Its headphone jack can play the microphone directly. That switch is set by the computer too. With Deivox's **Hear yourself** on as well, you hear yourself twice.

## Before you start

1. Install the remediation diagnostic APK from the handoff. Unzip the artifact and verify the supplied SHA-256 before installing it. It is called **Deivox Studio Preview**, sits beside your normal Deivox and has its own songs, so nothing of yours is touched.
2. Write down: phone model, Android version, adapter or hub, powered or not, and where the headphones are plugged in.
3. Plug the Samson in, headphones in the Samson, turn **Hear yourself** off, close other audio apps, keep the screen on.

## Part 1: the short test

| # | Do | Pass | Result |
| --- | --- | --- | --- |
| 1 | Open the Studio tab, make a new song, and allow the microphone when asked. Tap the dial, the fourth icon at the top (**Song settings**), and scroll to Input. | The Samson is named and the vocal track uses input 1. The same calibration panel is available under **App settings → Audio** while a song is open. | |
| 2 | In the same panel scroll on, past Output and Take timing, and tap **Calibrate Input**, then **Measure quiet**, and stay silent. Wait for the quiet countdown and stay silent until **Measure performance** appears. Check that the live input meter responds, then tap **Measure performance**. Wait for **Sing or play now** and rap through the three-second measurement. | Channel 1 says "Signal: present". With the vocal track armed to input 1, channel 2 carries no cable advice. A missed performance gives retry instructions. | |
| 3 | Do step 2 three times without moving. Take a screenshot of each result. | In a steady room, look for noise-floor readings within about 3 dB. Report a larger change and note background sounds. Peaks can differ between takes. | |
| 4 | Do it once shouting close to the mic, until its light flashes red. | "Clipped samples" isn't 0, or headroom is under 3 dB, and it suggests moving back. The mic LED can show overload ahead of the stream even when the app’s sample count is zero. | |
| 5 | Right below that, tap **Start diagnostics**. Record 60 seconds: talk, pause, talk. Then **Stop diagnostics** and **Copy diagnostic report**, and paste it into a note. | No clicks, gaps or fuzz on playback. In the report `recordDroppedFrames` is 0. | |
| 6 | Record the same 60 seconds in BandLab, same distance, no effects. | Deivox is no worse than BandLab. | |

**Read the report with care.** `inputXrunsOnStream: null` means the route could not supply a trustworthy count. A measured zero only means the stream reported no xruns. Compare the source WAV duration and audible continuity as well.

## Part 2: the full test

| # | Do | Pass | Result |
| --- | --- | --- | --- |
| 7 | Step 5 again with diagnostics off. | Sounds the same, so measuring isn't what causes it. | |
| 8 | Step 5 over a beat, first with Hear yourself off, then on. | The take is clean both times. Note which one you hear a problem in. | |
| 9 | Headphones in the phone instead of the Samson, if it has a way. | Same as step 5. | |
| 10 | Record 10 minutes over a beat with a click at the start and the end. | The last word sits on the beat as the first did. Note any shift in ms. | |
| 11 | Record 2 minutes with the screen off. | The take is whole. | |
| 12 | Pull the mic out during a take, wait 5 seconds, plug it back in. | The first part is saved and the next take uses the Samson. | |
| 13 | Tap **Measure quiet** and pull the mic out. | It stops and asks you to reconnect the input, even if Android reopened the route before the screen updated. | |
| 14 | Refuse the microphone permission in Android's settings, then calibrate. | It tells you to allow it. It doesn't crash. | |
| 15 | Export a WAV with no effects and compare it with the take. | They sound the same. | |
| 16 | Steps 1 to 6 on the second phone that had the scratching. | As above. | |

## What to send back

The filled-in tables, the three calibration screenshots, the diagnostic report as text, and the first moment
something sounded wrong (step, minute and second, live or on playback). To share a take, use **Share as a project file** on the song.
