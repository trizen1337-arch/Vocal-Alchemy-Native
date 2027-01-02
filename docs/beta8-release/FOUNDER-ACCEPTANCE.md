# Beta 8: your acceptance tests

For the build in [FOUNDER-BUILD-HANDOFF.md](FOUNDER-BUILD-HANDOFF.md), which has the exact commit, the files and how to install them. Write results in [FOUNDER-RESULTS.csv](FOUNDER-RESULTS.csv), one line for each try.

**Every test here is UNTESTED on a real device until you have done it.** A machine has checked some of it, and each test says what. That is never a pass for a phone, a microphone or an ear.

**Flags.** Unless a test says otherwise: lessons on, the four BARVIS community switches on, everything else off, as the handoff lists. Titles are on as well. Tests that need an account need the test server (the handoff says how to get in). All of parts 1 to 6, 9, 10 and 14, bar the few that name an account, work without it. In part 11, use throwaway songs: it moves and erases them.

**If you only have half an hour:** I-01, M-01, M-03, M-04, M-07, B-04, B-06, L-04, P-01, D-02.

**Stop and write it down** if something records by itself, a take is lost, another song changes, something is shared that you didn't share, or the headphones get painfully loud. Use made-up songs only.

**How to write it down:** PASS, FAIL, BLOCKED or UNTESTED. Add the device, the microphone, what you did and what happened. For microphone trouble also the copied diagnostic report. It holds no sound and no name.

More detail on single parts: [Barvis by voice](../barvis/DX-BV3-A06-DEVICE.md), [tutorials](../barvis/DX-BV3-T01-DEVICE-TESTS.md), [microphone](../smart-input/ANDROID-MIC-LIFECYCLE-TRIAL.md), [Samson against BandLab](../usb-audio-reliability.md), [VST3 and MIDI](../../desktop/vst3/README.md), [scratching](../scratch-deck.md), [BARVIS in the community](../barvis/V3-C.md). Where they name another build, this one counts.

## 1 · Install, and nothing of yours is touched

### I-01 · Android installs beside the real app

- **On:** Android
- **Needs:** None, signed out
- **Where:** Phone: Files → Deivox-Test-Android.apk
- **Do:** 1. Note how many songs the real Deivox shows. 2. Install the test app. 3. Open both.
- **Pass:** Two apps, "Deivox" and "Deivox Test". The real one shows the same songs and is still signed in.
- **Fail:** Android offers an update of the real app, or a song is missing.
- **Checked by machine:** Package name, label, signature and server address are read from the built file in the Android run
- **On a real device:** UNTESTED

### I-02 · Windows opens beside the real app

- **On:** Windows
- **Needs:** None, signed out
- **Where:** Deivox Test 0.1.0-beta.8.exe
- **Do:** 1. Open it. Windows may say it does not know the maker: the file is not signed. 2. Open the real Deivox too.
- **Pass:** Each has its own songs and its own sign-in.
- **Fail:** Songs of the real one show up in the test one, or the other way round.
- **Checked by machine:** The packed program starts and writes and reopens a project on Windows in GitHub
- **On a real device:** UNTESTED

### I-03 · The test website is the test website

- **On:** Website
- **Needs:** None, signed out
- **Where:** The test address in FOUNDER-BUILD-HANDOFF.md
- **Do:** 1. Open it on the phone and on the PC. 2. Look at the address.
- **Pass:** The address says deivox-founder. Nobody from the real Deivox is there.
- **Fail:** A real member or a real song shows up.
- **Checked by machine:** None before it is up
- **On a real device:** UNTESTED


## 2 · Microphones, the phone first

### M-01 · Phone microphone, a dry take

- **On:** Android
- **Needs:** None, signed out
- **Where:** Studio → + → Start empty → red button
- **Do:** 1. Turn Hear me off. 2. Record 60 seconds of speech with pauses. 3. Play it.
- **Pass:** No crackle, gap or change of speed. The first word is whole.
- **Fail:** Anything in the take that was not in the room.
- **Checked by machine:** Recording, timing and clean-sound checks of the engine; JVM and Compose tests, Android emulator session
- **On a real device:** UNTESTED

### M-02 · Samson C01U Pro is found by itself

- **On:** Android
- **Needs:** Samson and adapter
- **Where:** In a song: Setup → Audio I/O
- **Do:** 1. Plug in the Samson. 2. Open a new song. 3. Add a second voice track.
- **Pass:** Input says USB interface on both tracks, without choosing it twice.
- **Fail:** It stays on Phone microphone, or only the first track changes.
- **Checked by machine:** Simulated USB input in the engine checks
- **On a real device:** UNTESTED

### M-03 · Samson, a dry take

- **On:** Android
- **Needs:** Samson; Start diagnostics on
- **Where:** Setup → Audio I/O → Recording diagnostics → Start diagnostics, then the red button
- **Do:** 1. Hear me off, no beat. 2. Record 60 seconds. 3. Stop diagnostics → Copy diagnostic report, before leaving the song. 4. Play the take, then export it as WAV and play that.
- **Pass:** Clean in the take and in the WAV.
- **Fail:** Scratching in the take. Note the second it starts at and keep the report.
- **Checked by machine:** Simulated only. **The cause of the scratching on real phones was never proven**
- **On a real device:** UNTESTED

### M-04 · Samson over a beat

- **On:** Android
- **Needs:** Samson, wired headphones
- **Where:** + → Find a beat or Import, then the red button
- **Do:** 1. Record a clap on every beat for a minute from the start. 2. Again from the middle of the song. 3. Zoom in.
- **Pass:** Claps sit on the beat, as much at the end as at the start.
- **Fail:** Late, early or drifting takes.
- **Checked by machine:** Timing checks with a simulated clock
- **On a real device:** UNTESTED

### M-05 · Samson against BandLab

- **On:** Android
- **Needs:** Samson, BandLab
- **Where:** As M-03, same words, distance and headphones
- **Do:** 1. Record the same passage in both. 2. Compare at the same volume, effects off.
- **Pass:** Deivox is as clean as BandLab.
- **Fail:** Only Deivox scratches.
- **Checked by machine:** Cannot be checked by a machine
- **On a real device:** UNTESTED

### M-06 · The mic is only on when needed

- **On:** Android
- **Needs:** None, signed out
- **Where:** Any song with a beat
- **Do:** 1. Hear me off. 2. Play the beat. 3. Watch for the green microphone sign at the top of the screen. 4. Record, stop, wait ten seconds.
- **Pass:** No sign while it only plays. It shows for the take and goes away afterwards.
- **Fail:** The sign stays on.
- **Checked by machine:** Emulator session (microphone lifecycle)
- **On a real device:** UNTESTED

### M-07 · Unplugged during a take

- **On:** Android
- **Needs:** Samson
- **Where:** As M-03
- **Do:** 1. Record. 2. Pull the plug after ten seconds. 3. Plug it in again. 4. Record once more.
- **Pass:** The ten seconds are kept and play. You are told. The next take uses the Samson.
- **Fail:** The take is gone, or the phone mic goes on without a word.
- **Checked by machine:** Simulated disconnect
- **On a real device:** UNTESTED

### M-08 · Screen off and a call

- **On:** Android
- **Needs:** None, signed out
- **Where:** As M-01
- **Do:** 1. Record a minute, screen off for the middle part. 2. In another take, have somebody call.
- **Pass:** The first take is whole. The second is whole or ends with a message, and what was recorded is kept.
- **Fail:** A hole, or a lost take.
- **Checked by machine:** Emulator: recording with the app out of sight
- **On a real device:** UNTESTED

### M-09 · Ten minutes in one take

- **On:** Android
- **Needs:** Samson, charger
- **Where:** As M-04
- **Do:** 1. Record ten minutes over a beat. 2. Check the beat against the voice at the end.
- **Pass:** No drift and no gap. The phone is warm at most.
- **Fail:** Drift, a gap, or the app closes.
- **Checked by machine:** Two-minute and simulated runs only
- **On a real device:** UNTESTED

### M-10 · Permission refused, then given

- **On:** Android
- **Needs:** None, signed out
- **Where:** Fresh install, red button
- **Do:** 1. Refuse the microphone. 2. Try again. 3. Allow it in Android Settings → Apps → Deivox Test → Permissions.
- **Pass:** A plain message after the no. Recording works after the yes.
- **Fail:** A crash, or an empty take.
- **Checked by machine:** JVM and Compose tests, Android emulator session
- **On a real device:** UNTESTED

### M-11 · Microphone in the browser

- **On:** Website on Android and PC
- **Needs:** None, signed out
- **Where:** Test website → Studio → + → red button
- **Do:** 1. Allow the microphone. 2. Record 60 seconds with the built-in one, then with the Samson.
- **Pass:** Clean, and the chosen input is the one that is heard.
- **Fail:** Scratching, or the wrong input.
- **Checked by machine:** Website tour, Chromium and WebKit, simulated microphone
- **On a real device:** UNTESTED


## 3 · Hearing yourself, and where sound goes

### R-01 · Hear me, wired headphones

- **On:** Android
- **Needs:** Wired headphones
- **Where:** Track → Hear me
- **Do:** 1. Turn it on. 2. Speak. 3. Turn it off while the beat plays.
- **Pass:** You hear yourself once, soon enough to sing with. The beat goes on when it is turned off.
- **Fail:** An echo of yourself, a delay that throws you off, or the beat stops.
- **Checked by machine:** Monitoring checks of the engine
- **On a real device:** UNTESTED

### R-02 · Samson with headphones in the microphone

- **On:** Android
- **Needs:** Samson, headphones in it
- **Where:** Setup → Audio I/O
- **Do:** 1. Hear me off. 2. Then on.
- **Pass:** Off: once, from the microphone itself. On: may double, and turning it off ends that.
- **Fail:** Doubling with Hear me off.
- **Checked by machine:** None
- **On a real device:** UNTESTED

### R-03 · Bluetooth headphones

- **On:** Android
- **Needs:** Bluetooth headset
- **Where:** Setup → Audio I/O
- **Do:** 1. Play a beat. 2. Record four bars. 3. Use Test timing and record again.
- **Pass:** Deivox says that Bluetooth lags. The take can be lined up afterwards.
- **Fail:** No warning, sound in the wrong place, or a stuck route after switching off Bluetooth.
- **Checked by machine:** Routing checks with simulated devices
- **On a real device:** UNTESTED

### R-04 · Changing headphones while it plays

- **On:** Android
- **Needs:** Wired and Bluetooth
- **Where:** Any song
- **Do:** Plug in, unplug, connect and disconnect while it plays.
- **Pass:** Sound moves or pauses and comes back with a tap.
- **Fail:** Silence until the app is restarted.
- **Checked by machine:** Routing checks
- **On a real device:** UNTESTED

### R-05 · Windows sound devices

- **On:** Windows
- **Needs:** Two outputs, Samson
- **Where:** Setup → Audio I/O
- **Do:** 1. Play. 2. Change the output in Windows. 3. Record with the Samson.
- **Pass:** Sound follows, and the take is clean and in time.
- **Fail:** Silence, or the wrong microphone.
- **Checked by machine:** The program starts and opens its studio on Windows in GitHub, without sound devices
- **On a real device:** UNTESTED


## 4 · The songs are safe

### P-01 · A take survives the app being closed

- **On:** Android
- **Needs:** None, signed out
- **Where:** Any song
- **Do:** 1. Record. 2. Swipe the app away. 3. Open the song.
- **Pass:** The take is there and plays.
- **Fail:** It is gone or cut short.
- **Checked by machine:** Emulator: the app killed under a take; engine recovery checks
- **On a real device:** UNTESTED

### P-02 · Undo and redo

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** The arrows at the bottom of a song
- **Do:** 1. Record. 2. Move the clip. 3. Cut it. 4. Undo three times, redo three times.
- **Pass:** Each tap takes back exactly one step.
- **Fail:** A step is skipped, or sound and picture differ.
- **Checked by machine:** JVM and Compose tests, Android emulator session
- **On a real device:** UNTESTED

### P-03 · Retake asks first

- **On:** Android
- **Needs:** None, signed out
- **Where:** After a take: Retake
- **Do:** 1. Tap Retake. 2. Choose to keep it. 3. Tap it again and say yes.
- **Pass:** It asks "Record it again?". Keeping it changes nothing.
- **Fail:** A finished take goes without a question.
- **Checked by machine:** Compose tests
- **On a real device:** UNTESTED

### P-04 · Export

- **On:** Android, website, Windows
- **Needs:** None, signed out
- **Where:** The arrow at the top of a song
- **Do:** Export WAV and M4A and play them in another app.
- **Pass:** They sound like the song, from the first beat to the last.
- **Fail:** Cut start, silence, or another loudness.
- **Checked by machine:** Website tour, Chromium and WebKit, simulated microphone; export checks of the engine
- **On a real device:** UNTESTED

### P-05 · A project file to another device

- **On:** Android and Windows
- **Needs:** None, signed out
- **Where:** The arrow at the top → project file
- **Do:** 1. Save the project on the phone. 2. Open it on the PC. 3. Change it and bring it back.
- **Pass:** Tracks, takes and effects are all there.
- **Fail:** A missing take or effect.
- **Checked by machine:** Project round trip in the website tour
- **On a real device:** UNTESTED


## 5 · Barvis: help, voice and doing things

### B-01 · Typed help

- **On:** All
- **Needs:** None, signed out
- **Where:** In a song: three dots → Ask Barvis
- **Do:** Type: how do I tune my voice
- **Pass:** A clear answer, and the song stays as it is. The card leaves the play and record buttons in reach.
- **Fail:** The card covers the record button, or something changes by itself.
- **Checked by machine:** Barvis language tests, docked card in Compose and the website tour
- **On a real device:** UNTESTED

### B-02 · Why, and show me

- **On:** All
- **Needs:** None, signed out
- **Where:** After an answer in Ask Barvis
- **Do:** Use each button under the answer, then ask something else and come back.
- **Pass:** The explanation is still there and fits what you asked.
- **Fail:** A button does nothing, or the answer is for another question.
- **Checked by machine:** Barvis tests
- **On a real device:** UNTESTED

### B-03 · One change, one undo

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** Choose the Lead track → Ask Barvis
- **Do:** 1. Type: turn this track up. 2. Type: undo.
- **Pass:** Only Lead goes up by 3 dB, and comes back.
- **Fail:** Another track moves.
- **Checked by machine:** Barvis dispatch tests
- **On a real device:** UNTESTED

### B-04 · Spoken, and cancelled

- **On:** Android
- **Needs:** Microphone
- **Where:** Ask Barvis → its microphone
- **Do:** 1. Say: turn this track up. 2. Close it without confirming. 3. At once, record ten seconds.
- **Pass:** Nothing changed. The take has its first word.
- **Fail:** The fader moved, or the take starts late.
- **Checked by machine:** Emulator, without real speech
- **On a real device:** UNTESTED

### B-05 · Spoken: record

- **On:** Android
- **Needs:** Microphone
- **Where:** Ask Barvis → its microphone
- **Do:** 1. Say: record. 2. Wait. 3. Confirm.
- **Pass:** Nothing records before your tap. The command is not in the take.
- **Fail:** It records by itself.
- **Checked by machine:** Emulator, without real speech
- **On a real device:** UNTESTED

### B-06 · Spoken with the Samson plugged in

- **On:** Android
- **Needs:** Samson
- **Where:** As B-04, then M-03
- **Do:** Three times: speak to Barvis, then record with the Samson.
- **Pass:** Every take is clean and from the Samson.
- **Fail:** Scratching, or the phone microphone, after Barvis listened.
- **Checked by machine:** None
- **On a real device:** UNTESTED

### B-07 · When it cannot know

- **On:** All
- **Needs:** None, signed out
- **Where:** Two tracks, both named Bass
- **Do:** Type: mute bass
- **Pass:** It asks which one, or says it cannot tell. Nothing is muted.
- **Fail:** One of them is muted.
- **Checked by machine:** Barvis ambiguity tests
- **On a real device:** UNTESTED

### B-08 · Different kinds of voices

- **On:** Android
- **Needs:** Two or three people
- **Where:** Ask Barvis → its microphone
- **Do:** Each says: open the feed, make a beat, tune my voice, start the first recording guide.
- **Pass:** Most are understood. What is not gets a question, not a wrong action.
- **Fail:** A wrong action without a question. Write down what it heard.
- **Checked by machine:** Typed lines only
- **On a real device:** UNTESTED

### B-09 · VST questions where there is no VST

- **On:** Android, browser
- **Needs:** None, signed out
- **Where:** Ask Barvis
- **Do:** Type: can I use vst3
- **Pass:** It says that this is for the Windows app. No button that leads nowhere.
- **Fail:** It offers something that is not there.
- **Checked by machine:** Barvis capability tests
- **On a real device:** UNTESTED


## 6 · Lessons and the first recording

### L-01 · The lessons are easy to find

- **On:** All
- **Needs:** Lessons are on in this build
- **Where:** Studio with no songs; song → three dots → Lessons; Settings → Help
- **Do:** Open them from all three places.
- **Pass:** Twenty lessons in four groups. A finished one gets a tick.
- **Fail:** One of the ways is missing.
- **Checked by machine:** Lessons, off and on, in both browser engines and in Compose
- **On a real device:** UNTESTED

### L-02 · Pictures against the real screens

- **On:** All
- **Needs:** Lessons on
- **Where:** Lessons 2, 3, 4 and 7 to 20
- **Do:** Walk each one with the app beside it.
- **Pass:** What to tap is where the circle is. **Known: many pictures still show the top bar from before Barvis V3.**
- **Fail:** A step that cannot be done at all. Write down lesson and step.
- **Checked by machine:** None: pictures are older than this build
- **On a real device:** UNTESTED

### L-03 · Ask for a lesson in your own words

- **On:** All
- **Needs:** Lessons on
- **Where:** Ask Barvis
- **Do:** Type or say: open lesson 2. Then: show me how to make a beat. Then: how do I master my song
- **Pass:** The right lesson opens, or Barvis offers a short choice.
- **Fail:** The wrong lesson, or nothing.
- **Checked by machine:** Tutorial selection tests
- **On a real device:** UNTESTED

### L-04 · First recording, from start to end

- **On:** Android
- **Needs:** None, signed out
- **Where:** Ask Barvis → start the first recording guide
- **Do:** Follow all eight steps with the phone microphone.
- **Pass:** It waits for you at every step. Nothing is recorded until you tap Start recording. Your take is in the song at the end.
- **Fail:** It records, plays or deletes by itself, or a step never finishes.
- **Checked by machine:** Guide state tests on the JVM
- **On a real device:** UNTESTED

### L-05 · First recording in the browser and on Windows

- **On:** Website, Windows
- **Needs:** None, signed out
- **Where:** As L-04
- **Do:** As L-04.
- **Pass:** As L-04.
- **Fail:** As L-04.
- **Checked by machine:** Compiles and loads in the website tour
- **On a real device:** UNTESTED

### L-06 · Minimize, go on, leave

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** In the guide: Minimize, Resume, Exit guide
- **Do:** 1. Minimize at step 4. 2. Play the song, turn the phone. 3. Resume. 4. Exit.
- **Pass:** It goes on at step 4. Leaving keeps the song and the take.
- **Fail:** It starts again, hides the record button or loses the take.
- **Checked by machine:** Guide state tests
- **On a real device:** UNTESTED

### L-07 · Microphone refused in the guide

- **On:** Android
- **Needs:** None, signed out
- **Where:** In the guide, step 3
- **Do:** Refuse the microphone, then allow it in the phone settings and come back.
- **Pass:** The guide waits, then goes on.
- **Fail:** It moves on without a microphone.
- **Checked by machine:** Guide state tests
- **On a real device:** UNTESTED


## 7 · Joining, signing in, getting back in

### A-01 · Join with an invite code

- **On:** All
- **Needs:** An invite code from your test owner account
- **Where:** Feed → Create a username-based account → I have an invite code
- **Do:** 1. Leave boxes empty and read what is still missing. 2. Type a name with a space. 3. Fill it in and press Join.
- **Pass:** The button says what is missing. A working handle is offered. You are in.
- **Fail:** Join stays grey with everything filled in. This is what happened on your phone on January 1.
- **Checked by machine:** Every way in, at phone size in both engines; server tests
- **On a real device:** UNTESTED

### A-02 · Write down the code, then get back in

- **On:** All
- **Needs:** The account of A-01
- **Where:** Recovery code screen; later Sign in → I lost my password
- **Do:** 1. Keep the code. 2. Sign out. 3. Get back in with handle and code and a new password.
- **Pass:** The new password works, the old one and the old code do not.
- **Fail:** Locked out, or the old password still works.
- **Checked by machine:** Recovery tests on server and website
- **On a real device:** UNTESTED

### A-03 · Coming back

- **On:** All
- **Needs:** The account of A-01
- **Where:** Sign out, close, open
- **Do:** Open Feed.
- **Pass:** It opens on signing in, not on joining.
- **Fail:** You have to look for Sign in.
- **Checked by machine:** Website identity checks
- **On a real device:** UNTESTED

### A-04 · Join by email

- **On:** All
- **Needs:** **Only if you said yes to test mail**
- **Where:** Feed → Continue with email
- **Do:** 1. Your own address and birthday. 2. Six digits from the mail. 3. Sign out and sign in by email.
- **Pass:** The mail comes within a minute and the code works once.
- **Fail:** No mail, or the code works twice.
- **Checked by machine:** Server tests with a stand-in for mail. No real mail was sent from this build
- **On a real device:** UNTESTED

### A-05 · No Google button

- **On:** All
- **Needs:** Nothing
- **Where:** Feed
- **Do:** Look at the ways to join.
- **Pass:** There is no Google button.
- **Fail:** There is one.
- **Checked by machine:** Google stays off without its three settings
- **On a real device:** UNTESTED

### A-06 · Under 18 stays out

- **On:** All
- **Needs:** None, signed out
- **Where:** Create a username-based account
- **Do:** Type a birthday that makes you 16.
- **Pass:** A kind no. No account.
- **Fail:** An account.
- **Checked by machine:** Age tests on the server
- **On a real device:** UNTESTED

### A-07 · One account, three devices

- **On:** Android, website, Windows
- **Needs:** The account of A-01
- **Where:** Sign in on all three
- **Do:** Post on one, look on the others. Then Settings → Sign-in and safety → sign one out.
- **Pass:** The same account everywhere. The one signed out is out.
- **Fail:** Different content, or it stays in.
- **Checked by machine:** Account continuity checks
- **On a real device:** UNTESTED


## 8 · Barvis in the community

### C-01 · Welcome message, somebody who makes music

- **On:** All
- **Needs:** New adult test account, here to make music
- **Where:** Chats
- **Do:** Open the message from BARVIS and try each of its four buttons.
- **Pass:** One message with your handle, a verified mark, no box to answer. The buttons open the tutorial, commands, Studio and Discover.
- **Fail:** None, two, or a dead button.
- **Checked by machine:** Ambassador tests on the server
- **On a real device:** UNTESTED

### C-02 · Welcome message, a listener

- **On:** All
- **Needs:** New adult test account, here to listen
- **Where:** Chats
- **Do:** As C-01.
- **Pass:** Words about finding music, not about recording.
- **Fail:** The words for artists.
- **Checked by machine:** Ambassador tests
- **On a real device:** UNTESTED

### C-03 · First public song

- **On:** All
- **Needs:** The account of C-01
- **Where:** Arrow → Post to Deivox → Post it → Share
- **Do:** 1. Open the comments. 2. Share a second song.
- **Pass:** One comment from BARVIS under the first, none under the second. It does not count as a comment.
- **Fail:** One under every song, or on a private song.
- **Checked by machine:** Ambassador tests, two shares at once included
- **On a real device:** UNTESTED

### C-04 · Mute, block, turn off

- **On:** All
- **Needs:** The account of C-01
- **Where:** Chats → BARVIS → menu
- **Do:** Mute, block, unblock. Take the comment away. Close the link and open it again.
- **Pass:** It stays away as you chose.
- **Fail:** It comes back.
- **Checked by machine:** Ambassador tests
- **On a real device:** UNTESTED

### C-05 · You post as Barvis

- **On:** Website or Windows, read on Android
- **Needs:** Your test owner account
- **Where:** Feed → News → New announcement → Post as @BARVIS
- **Do:** Post, edit and archive a tip. Look on the phone. Sign in as somebody else.
- **Pass:** It is from BARVIS for everybody. Nobody else has the switch.
- **Fail:** Your own name on it, or another account has the switch.
- **Checked by machine:** Owner checks on the server, news checks in the browser
- **On a real device:** UNTESTED

### C-06 · The six sentences

- **On:** Reading
- **Needs:** None
- **Where:** The list at the end of this page
- **Do:** Read them.
- **Pass:** They sound like Deivox and fit every kind of music.
- **Fail:** A sentence you want changed. Write the new one beside it.
- **Checked by machine:** None: these words wait for your yes
- **On a real device:** UNTESTED


## 9 · Beats, pads and scratching

### D-01 · Make a beat in every style

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** + → Make a beat
- **Do:** Each style once, then Another, New melody, New drums, Close variation, The one before.
- **Pass:** It plays at once, and what you keep stays.
- **Fail:** A stutter, silence, or a kept part changes.
- **Checked by machine:** Beat Maker tests. See the memory note in the handoff
- **On a real device:** UNTESTED

### D-02 · Twenty beats in a row

- **On:** Android
- **Needs:** None, signed out
- **Where:** As D-01
- **Do:** Tap Another twenty times, changing style now and then.
- **Pass:** It stays quick and the app stays open.
- **Fail:** It slows down or closes. This is the real-phone side of the memory failure in the tests.
- **Checked by machine:** Heap report in the Android run
- **On a real device:** UNTESTED

### D-03 · Human percussion and beatbox

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** Beats → Pads → name of the kit; Keys for the beatbox
- **Do:** Tap every pad of the body kit, then make a beat with it.
- **Pass:** Every pad is heard, none is far louder. It sounds like hands and feet.
- **Fail:** Pads too quiet or harsh. Nobody has listened to these on a phone yet.
- **Checked by machine:** Levels compared by machine
- **On a real device:** UNTESTED

### D-04 · Pads with two fingers

- **On:** Android
- **Needs:** None, signed out
- **Where:** Beats → Pads → green play button
- **Do:** Tap along with Tidy on, then off.
- **Pass:** Hits come when you tap and sit in time.
- **Fail:** Late or missing hits.
- **Checked by machine:** Simulated touches
- **On a real device:** UNTESTED

### D-05 · Scratch

- **On:** Android
- **Needs:** None, signed out
- **Where:** Pad → Sound → Scratch
- **Do:** Drag both ways, Spin, hold Cut. Start a take while it turns.
- **Pass:** It follows your finger and closes when the take starts.
- **Fail:** Clicks, or the scratching goes on after closing.
- **Checked by machine:** Scratch checks of the engine
- **On a real device:** UNTESTED

### D-06 · Chop and master

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** Clip → three dots → Chop; top three dots → Mastering
- **Do:** Chop a take onto pads. Then pick a style in Mastering and Apply.
- **Pass:** Pieces play where you tap. Mastering is louder without distortion.
- **Fail:** Clicks at the cuts, or a crushed sound.
- **Checked by machine:** AutoChop and mastering checks
- **On a real device:** UNTESTED

### D-07 · Type a value

- **On:** Android, website
- **Needs:** None, signed out
- **Where:** Effects → tap the number of a knob
- **Do:** Type -6 dB, 2.5k and a word.
- **Pass:** The first two are set, the word is refused.
- **Fail:** A wrong value.
- **Checked by machine:** Typed-value tests
- **On a real device:** UNTESTED


## 10 · Windows: VST3 and MIDI

### V-01 · A VST3 effect

- **On:** Windows
- **Needs:** A VST3 effect you trust
- **Where:** Effects → + VST3
- **Do:** 1. Load it on a voice. 2. Turn a knob in its window. 3. Export. 4. Save, close, open, Load effects.
- **Pass:** It is heard, in the export too, and comes back with its settings.
- **Fail:** Silence, a crash, or dry sound in the export.
- **Checked by machine:** A test effect in the Windows build
- **On a real device:** UNTESTED

### V-02 · A VST3 instrument

- **On:** Windows
- **Needs:** A VST3 instrument you trust
- **Where:** Instrument track → Keys → VST3 → Instrument
- **Do:** Play it and record a part.
- **Pass:** It replaces the built-in sound, live and in the song.
- **Fail:** Both at once, or none.
- **Checked by machine:** A test instrument in the Windows build
- **On a real device:** UNTESTED

### V-03 · A MIDI keyboard

- **On:** Windows, Chrome
- **Needs:** MIDI keyboard
- **Where:** Keys → MIDI
- **Do:** 1. Allow it. 2. Record with soft and hard notes and the pedal. 3. Edit a note. 4. Unplug while holding a key.
- **Pass:** Notes, strength and pedal are right and can be edited. No note hangs.
- **Fail:** Missing, late or hanging notes.
- **Checked by machine:** MIDI tests with made-up notes
- **On a real device:** UNTESTED

### V-04 · A plug-in that breaks

- **On:** Windows
- **Needs:** As V-01
- **Where:** As V-01
- **Do:** End DeivoxFX in the Task Manager while it plays.
- **Pass:** Deivox stays open and says so. The voice goes on dry.
- **Fail:** Deivox closes or the song is lost.
- **Checked by machine:** Interrupted-effect checks
- **On a real device:** UNTESTED


## 11 · Studio Library and working together

### S-01 · All, Mine, Collabs

- **On:** All
- **Needs:** Two test accounts
- **Where:** Studio → Studio Library
- **Do:** 1. Look at each filter. 2. Turn off the internet.
- **Pass:** Your own songs are always there. Shared ones show only online.
- **Fail:** A song of yours disappears.
- **Checked by machine:** Studio Library tests, two accounts in the browser
- **On a real device:** UNTESTED

### S-02 · Two people, one song

- **On:** Two devices
- **Needs:** Two test accounts
- **Where:** Studio Library → Collabs
- **Do:** 1. Invite the other. 2. Accept. 3. Record in turns. 4. Turn the internet off on the one who edits.
- **Pass:** You see who is in it. Only one can change it at a time. No take is lost.
- **Fail:** Both can edit, or a take is overwritten.
- **Checked by machine:** Two accounts in the browser; lease tests
- **On a real device:** UNTESTED

### S-03 · Battles, judging, Radio

- **On:** All
- **Needs:** Three test accounts
- **Where:** Feed, Battles, Radio
- **Do:** 1. Call someone out blind and answer. 2. Judge a song. 3. Listen to Radio with the screen off for ten minutes.
- **Pass:** The blind message says what to do. Judges stay unnamed. Radio keeps playing.
- **Fail:** A judge is named, or Radio stops.
- **Checked by machine:** Server tests, listening checks in both engines
- **On a real device:** UNTESTED

### S-04 · Discover and a shared link

- **On:** All
- **Needs:** Two test accounts
- **Where:** Discover; then a song → Share
- **Do:** Search for a person, a tag and a song. Open the shared link signed out.
- **Pass:** They are found. The link plays and shows the test address.
- **Fail:** The link leads to the real Deivox.
- **Checked by machine:** Public sharing checks
- **On a real device:** UNTESTED

### S-11 · Search, favorites and a copy

- **On:** Android, website, Windows
- **Needs:** Throwaway songs only
- **Where:** Studio → Studio Library → a song's three dots
- **Do:** 1. Record a take and save. 2. Favorite it, rename it, restart, and find it by both orders and by search. 3. Duplicate it and change the copy. 4. Open the first one.
- **Pass:** Each keeps its own sound, lyrics and changes.
- **Fail:** A change in one shows in the other, or a take is missing.
- **Checked by machine:** Storage tests: copy, missing take, name clash
- **On a real device:** UNTESTED

### S-12 · Recently deleted

- **On:** Android, website, Windows
- **Needs:** Throwaway songs only
- **Where:** A song's three dots → Delete… → Move to Recently deleted
- **Do:** 1. Delete the copy and restart. 2. Make a new song with the same name and try Restore. 3. Rename the new one, restore, and play. 4. Erase a throwaway song for good.
- **Pass:** Restore refuses to overwrite. What comes back plays and is still a favorite. Erase asks first.
- **Fail:** A song is overwritten, lost or silent.
- **Checked by machine:** Storage tests: remove, restore, erase
- **On a real device:** UNTESTED

### S-13 · Invite people to a song you have

- **On:** Two devices
- **Needs:** Two test accounts, throwaway songs
- **Where:** A song's three dots → Invite collaborators
- **Do:** 1. Cancel once: no invite may arrive. 2. Send it, accept on the other device, change, save. 3. Look at Mine as host and as guest, switch accounts, go offline and back.
- **Pass:** The other gets a copy, and yours stays private. A new version is announced.
- **Fail:** An invite goes out without you sending it, or an old account's songs stay.
- **Checked by machine:** Library tests
- **On a real device:** UNTESTED

### S-14 · A turn that was left

- **On:** Two devices
- **Needs:** Two test accounts, throwaway songs
- **Where:** Studio Library → Collabs
- **Do:** 1. Turn the internet off on the one who edits. 2. Wait until the list renews. 3. Try to edit on the other.
- **Pass:** It says "Editing turn reserved" and no longer that somebody is in the studio. The other can't edit yet.
- **Fail:** Both can edit, or somebody who left looks present.
- **Checked by machine:** Library tests
- **On a real device:** UNTESTED

### S-15 · Nothing old is broken

- **On:** Android, website, Windows
- **Needs:** Throwaway songs only
- **Where:** Studio
- **Do:** New song, a beat, a project file out and in, and the songs of an app that was closed while recording.
- **Pass:** All as before.
- **Fail:** A way in or out is gone.
- **Checked by machine:** The long Android checks
- **On a real device:** UNTESTED


## 12 · The new look: Deivox Pulse

### U-01 · The song card

- **On:** Android, website
- **Needs:** Any test account
- **Where:** Feed → Hot
- **Do:** 1. Scroll ten songs. 2. Play one and watch the ring. 3. Pause. 4. Drag the thin line.
- **Pass:** The ring is the song's own wave, fills clockwise while it plays and rests when paused. Only the playing one moves. There is no bottom waveform; only the thin seek line remains.
- **Fail:** A ring that moves on a paused song, or scrolling that stutters.
- **Checked by machine:** Ring and timing tests, pictures in both browsers and on Android
- **On a real device:** UNTESTED

### U-02 · Hold to react

- **On:** Android, iPhone, website
- **Needs:** Any test account
- **Where:** Feed → hold the like
- **Do:** 1. Tap the like. 2. Hold it and pick one. 3. Use the smile button beside it instead.
- **Pass:** A tap only likes. Holding shows six reactions, all on the screen. The button does the same.
- **Fail:** A hold also likes, or the picker is cut off.
- **Checked by machine:** Browser walk and Compose test
- **On a real device:** UNTESTED

### U-03 · What the finger feels

- **On:** Android
- **Needs:** Any test account
- **Where:** As U-02
- **Do:** 1. Try each reaction. 2. Turn touch vibration off in Android. 3. Go back to a song and record.
- **Pass:** Short and different for each. Nothing with the setting off. Nothing while the microphone records.
- **Fail:** A buzz in a take, or with the setting off.
- **Checked by machine:** The app asks the same guard as the studio. The feel itself: none
- **On a real device:** UNTESTED

### U-04 · Calm screens

- **On:** Android, website
- **Needs:** Any test account
- **Where:** Android Settings → Accessibility → Remove animations
- **Do:** Play a song and react.
- **Pass:** No pulsing and no flying. Everything still works.
- **Fail:** Things keep moving.
- **Checked by machine:** Reduced-motion paths are in the code, not seen by a machine
- **On a real device:** UNTESTED

### U-05 · Tabs, Judge now, the bar below

- **On:** Android, iPhone, website
- **Needs:** Any test account
- **Where:** Feed
- **Do:** 1. Use each tab and Judge now with your thumb. 2. Largest letters.
- **Pass:** Slimmer and still easy to hit. Nothing is cut off.
- **Fail:** You miss a tab, or words are cut.
- **Checked by machine:** Pictures on Android and both browsers
- **On a real device:** UNTESTED


### U-06 · Studio Library overview

- **On:** Android, Windows, website
- **Needs:** At least one local project and, if signed in, a shared project
- **Where:** Studio → Studio Library
- **Do:** Open All, Mine and Collabs; search, open a song, use its three-dot menu and return.
- **Pass:** Slim segmented filters, arrangement thumbnails, clear local/cloud details, and one prominent New song action; all the original choices still work.
- **Fail:** An unreachable action, incorrect project state, lost project, or clipped controls.
- **Checked by machine:** Pending candidate's Android snapshots and browser tours.
- **On a real device:** UNTESTED

### U-07 · Lessons placement

- **On:** Android, Windows, website
- **Needs:** Lessons enabled; start with no projects
- **Where:** Studio → Studio Library
- **Do:** Find the large lesson action in the empty library; create a song, return, then open lessons from the book symbol beside Search.
- **Pass:** The large button is absent from the populated library; the header symbol opens the same lessons. Help and Me routes remain.
- **Fail:** Lessons are unreachable, or the old row remains beneath the songs.
- **Checked by machine:** Pending candidate screenshots and navigation checks.
- **On a real device:** UNTESTED

### U-08 · DAW control family

- **On:** Android, Windows, website
- **Needs:** A vocal session with a beat and a voice track
- **Where:** Studio → song
- **Do:** Open and close BARVIS and the add-track menu; use Add beat, Mute, Solo and Hear me; switch to Mix and back. Repeat at narrow width and in landscape.
- **Pass:** Consistent quiet outlines, clearly distinct active colours and touch targets of at least 44 dp; each control still does the same thing.
- **Fail:** A cut-off tool, unexpected change to playback/monitoring, inaccessible control, or interference with a recording.
- **Checked by machine:** Pending candidate snapshots and tests.
- **On a real device:** UNTESTED

### U-09 · BARVIS chat actions

- **On:** Android, Windows, website
- **Needs:** The BARVIS ambassador chat
- **Where:** Messages → BARVIS
- **Do:** Open Tutorial, BARVIS commands, Studio and Discover separately; return to chat between each; repeat with large letters.
- **Pass:** Compact quiet chips wrap as needed, all words are visible, and all four destinations open as before.
- **Fail:** Clipped words, inaccessible actions, or the wrong destination.
- **Checked by machine:** Pending candidate screenshots and tests.
- **On a real device:** UNTESTED

## 13 · Titles

### T-01 · Your titles

- **On:** Android, website
- **Needs:** Any test account
- **Where:** Settings → Titles
- **Do:** 1. Look at yours. 2. Wear three, in another order. 3. Wear none.
- **Pass:** The first goes on your picture, and up to three stand on your page. None is a choice too.
- **Fail:** A title you took off still shows.
- **Checked by machine:** Server, browser and Compose tests
- **On a real device:** UNTESTED

### T-02 · A new one

- **On:** Android, website
- **Needs:** A new test account
- **Where:** Join, then open Feed
- **Do:** Wait a minute on Feed, close the card, and restart.
- **Pass:** One card congratulates you, once. Founder is among them while the beta runs.
- **Fail:** It comes back, or it opens over the studio or a take.
- **Checked by machine:** Browser walk and Compose test
- **On a real device:** UNTESTED

### T-03 · The ribbon and the ring

- **On:** Android, iPhone
- **Needs:** Any test account
- **Where:** Feed, a page, comments
- **Do:** Compare the phone with the website: a large picture, a small one, somebody with an award of the year.
- **Pass:** The letters are sharp and centered, and both look alike.
- **Fail:** Letters off the ribbon, or cut off at the edge.
- **Checked by machine:** Same numbers on both, and pictures
- **On a real device:** UNTESTED

### T-04 · Given by an admin

- **On:** Android, website
- **Needs:** The owner account
- **Where:** A person's page → the shield → Give a title
- **Do:** 1. Give Ambassador. 2. Give Lyricist of the Week. 3. Take one back.
- **Pass:** They hear of it and can wear it. Taking it back removes it everywhere.
- **Fail:** A mod can do it too, or it stays after taking it back.
- **Checked by machine:** Server and browser tests
- **On a real device:** UNTESTED

### T-05 · Judges stay unnamed

- **On:** Android, website
- **Needs:** Three test accounts
- **Where:** Judge a song, then open Titles on both sides
- **Do:** Look for anything that says who judged, or when.
- **Pass:** Titles for judging come with the daily count and show no progress. Nothing points to a person.
- **Fail:** A count or a time gives a judge away.
- **Checked by machine:** Server tests
- **On a real device:** UNTESTED


## 14 · A long evening, and every kind of screen

### X-01 · Two hours

- **On:** Android
- **Needs:** Samson, charger
- **Where:** One song
- **Do:** Record, edit, add effects, 20 takes on 8 tracks. Export.
- **Pass:** It stays quick. Storage and battery are reasonable.
- **Fail:** It slows down, gets hot or closes. Note the time.
- **Checked by machine:** None at this length
- **On a real device:** UNTESTED

### X-02 · Turned and split

- **On:** Android
- **Needs:** None, signed out
- **Where:** Any song, and a take
- **Do:** Turn the phone and use split screen, during a take as well.
- **Pass:** The take goes on and every button can be reached.
- **Fail:** The take stops, or a button is off the screen.
- **Checked by machine:** Pictures in both directions, rotation on the emulator
- **On a real device:** UNTESTED

### X-03 · Large letters and TalkBack

- **On:** Android
- **Needs:** None, signed out
- **Where:** Android Settings → Accessibility
- **Do:** 1. Largest letters and display. 2. TalkBack on: join, record, ask Barvis, open a lesson.
- **Pass:** Everything can be read and pressed, and buttons say what they are.
- **Fail:** Cut-off words, or a button without a name.
- **Checked by machine:** Large-letter pictures, labels in Compose
- **On a real device:** UNTESTED

### X-04 · Keyboard only

- **On:** Windows, website
- **Needs:** None, signed out
- **Where:** Studio and Feed
- **Do:** Use Tab, Enter, Esc and the space bar.
- **Pass:** You see where you are and can get out of every card.
- **Fail:** You get stuck.
- **Checked by machine:** Dialog checks in the browser
- **On a real device:** UNTESTED

### X-05 · Back, and no internet

- **On:** Android
- **Needs:** None, signed out
- **Where:** Everywhere
- **Do:** Use the back gesture from each page. Then airplane mode.
- **Pass:** Back goes one step. The studio works offline, and pages say what is missing.
- **Fail:** The app closes, or a page stays empty.
- **Checked by machine:** Navigation tests
- **On a real device:** UNTESTED

### X-06 · Songs from the browser to another device

- **On:** Website, Windows
- **Needs:** One account
- **Where:** Studio
- **Do:** Make a song on each and look for it on the other.
- **Pass:** Each device keeps its own songs until you move the project file or share it. Nothing suggests otherwise.
- **Fail:** A song seems to be everywhere and is not.
- **Checked by machine:** None
- **On a real device:** UNTESTED


## 15 · Only with made-up accounts, on the other test server

### Y-01 · Under 18 with a parent

- **On:** Website
- **Needs:** The teen test server, made-up people, mail to yourself
- **Where:** docs/age-access/TURN-ON.md, "The short phone test"
- **Do:** Follow that page. Never a real child.
- **Pass:** Nothing opens before the parent says yes.
- **Fail:** Anything opens before that.
- **Checked by machine:** Youth checks in the browser. **Off in this build**
- **On a real device:** UNTESTED

## The six sentences BARVIS would say

From `social/worker/src/ambassador.js`. Each pair is picked from at random. They are on in the test build and need your yes before they are ever on for people.

1. To somebody who makes music, after "Welcome to Deivox, @name!": Start with a beat or a recording. Open Studio when you’re ready.
2. The same: Bring a track into Studio or try the recording tutorial.
3. To a listener: Explore Discover for new music and save a song you like.
4. The same: Find your next artist in Discover. Open the tutorial for a tour of recording.
5. Under a first public song: Welcome to Deivox! Thanks for sharing your first public song.
6. The same: Your first public track is here. Welcome to the community!

## When you are done

- **Ready for people:** every test of parts 1 to 4 passed on your phone, nothing under "Stop and write it down" happened, and you said yes to the rest by name.
- **Ready with known gaps:** a FAIL that loses nothing and that you put off in writing.
- **Not ready:** a lost take, scratching that BandLab doesn't have, a wrong action by Barvis, or anybody's private things shown.
