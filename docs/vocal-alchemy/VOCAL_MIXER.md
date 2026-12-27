# Recording and mixing a verse

## Time a verse

1. Open **Lyrics → Edit**. Put each phrase on a separate line. Leave blank lines between sections.
2. Under **Time lines**, choose the first line, start playback and tap **Mark & next** as each line begins. Timing uses the audio position corrected for output and effect delay.
3. Each line runs to the next mark. The last defaults to a bar. Use **End here** for a rest or **Adjust** to move a boundary by 10 or 100 ms. **Read** follows marked lines during playback. Tap a timed line to jump back.

## Record and choose takes

1. Under **Record**, choose a vocal track and tap the line to sing. **+ Line** extends the selection. **4 bars** selects exactly four bars from the mark using the song tempo and meter. This can end partway through a line. **Loop** rehearses it. For lines shorter than a second, playback includes some surrounding audio. Only the marked section lands on the track.
2. Choose **Passes → Stop after 5 passes** and tap **Rec ×5**. A click leads in for at least one bar. The recorder stops at the end of the fifth pass. You can also choose one, two, three, four or eight passes. **Until I stop** keeps looping until you stop the transport. Each performance stays available separately.
3. Open **Takes**. Choose a line or work on all lines. Drag the range handles to narrow the edit to a few words. The start and end controls refine it in milliseconds. **Hear** plays a candidate with some audio on each side. **Hear current** plays the existing vocal for comparison.
4. **Keep** puts a reference to that section on top of the original clips. The timeline crossfades the joins. **Keep & next** advances to the next marked line. **Keep part** replaces only the portion an interrupted pass covers. Undo removes the edit. Closing without keeping leaves the song unchanged.

## Build a vocal stack

Under **Takes → Vocal stack**, select the lead first, then up to two different performances that cover the selection. One supporting take goes in the center. Two go left and right. The new tracks follow the lead’s group output. The longest selection for analysis is two minutes.

- **Level** uses each clip’s measured vocal level and peak. It targets −20 dB and limits amplification to about 9 dB.
- **Align** compares attacks in 5 ms steps. It can move each supporting performance by up to 65 ms. A weak or ambiguous match stays in place. This is a single shift per layer. The source files stay intact.
- **Wide** spreads two supporting tracks farther apart.
- **Quiet gaps** lowers sustained quiet passages by up to 9 dB with smooth ramps. The lead skips this step if the selection already contains volume automation.
- **Make room** adds a dynamic effect on eligible backing tracks across the whole song. It uses the existing vocal detection in the mixer.

**Remember** saves the switches on this device. **Apply** adds ordinary editable clips, automation and tracks. Play the result and use Undo once to remove the entire change.

## Group doubles and automate an echo

1. In **Mix**, choose **+ Bus**, name it in the track inspector and use **Group** on the doubles. Set one fader, pan and effects chain for the group. Solo the group to hear its inputs together.
2. Add a second bus and put a fully wet delay on it. Use **+ Send** from the lead to that bus. **Post-fader** follows the lead level and pan. **Pre-fader** taps the sound after inserts and before level and pan.
3. Open **Output & sends → Automate** for that send. Add a zero point before the last word, a raised point at the word, and a zero point after it. The effect tail continues after the send closes. Points hold their values beyond the first and last marks.
4. Use **Automate** on any source or bus for volume and pan. Tap to add, drag to move, or add at the playhead. **Beat** snaps the time grid. Volume multiplies the fader, pan offsets the balance and a send curve takes over its level. Clearing a curve restores the base setting.

Up to eight buses feed the master directly. Deleting a bus returns grouped tracks to the master and removes sends to that bus. Undo restores the connections. Wet stems include each direct output and shared bus once, before master processing. Dry stems keep each audible source separate with its clip edits.

## Isolated preview

Build with `./gradlew -PvaOfflinePreview=true :app:assembleDebug` for a separate **Deivox Studio Preview** install. This build disconnects the social API and uses its own `DeivoxStudioPreview` songs directory. Both the signed alpha and the usual preview retain their existing application IDs and storage. The social screens can be exercised separately with the local demo server and Android snapshot tests.

## Verification on a phone

- Use a disposable project. Record three passes with wired headphones, stop halfway through another pass, then compare, keep a word and undo it. Listen for timing and clicks at both ends.
- Repeat with Bluetooth and the phone speaker. Check the count-in, lyric following and behavior after an input disconnect. Compare the original files and reopen the song.
- Move a send point during playback, then cancel a drag. Check the old level returns. Solo and mute the source, the group and the delay separately.
- Export WAV and both stem options. Compare playback and the WAV with the same master settings. Sum the wet stems at unity with master processing disabled. Check the dry vocal remains separate.
