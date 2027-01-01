# DX-BV3-A01 · Beta 8 dispatch inventory

Base `7312f237625df8b72ee98055169c551a092b8feb`. Source coverage only. **All rows are untested end to end on devices.** W means a working code path exists for the registered operation, P means partial (handoff, platform-dependent, confirmation or preview), — means no direct handler. Website means outside the song. Its P for song actions means only via a song-opening chain. A standalone song action has no website handler. Windows includes both web surfaces. Help W means the answer exists, P means instructions depend on client or feature availability. A limitation entry explains a boundary and never proves the underlying operation works.

Under 18 is a proposed allowlist, currently **all off**. Local means eligible only for isolated local use after server capability and founder approval. Closed includes mixed answers and destinations that can lead outside Studio. Recheck every button and chain independently before any rollout. Export is local files only. Its answer mentions posting, so that answer stays closed. The mixed WhatNow answer outside a project suggests judging and must also stay closed.

Android uses `app/src/main/kotlin/org/paw/app/{social/BarvisSocial,ui/BarvisStudio}.kt`. Browser Studio shares the latter via `web/studio/patches.mjs` and hands off via `WebStudio.kt` and `room.js`. Website uses `web/studio/ear/src/Exports.kt` and `web/public/js/barvis.js`. Windows adds the optional insert bridge. Go opens a destination, Make starts a draft, Yours only shows the user's next tap. Live depends on transport and hardware.

`tools/barvis/run.sh train` uses Dump, train.py and Score to regenerate ear.bin and heard.txt. Score also rewrites heard.txt. Leave both frozen for answer and dispatch changes. Corpus in app/src/test/resources/barvis has 1326 learned, 197 tuning, 203 sealed, 86 fresh and 486 kept lines. JVM BarvisTest, TalkTest and HowToTest exercise matching, handoffs and labels. BarvisOnPhoneTest covers UI. web/test/barvis.test.js checks doors, signed-out parity, sensitive actions and compiled corpus parity.

| Registry | Android | Web Studio | Website | Windows | Under 18 |
|---|---|---|---|---|---|
| Feed · Go | W | P | W | W | Closed |
| Studio · Go | W | P | W | W | Local |
| Discover · Go | W | P | W | W | Closed |
| Me · Go | W | P | W | W | Closed |
| Search · Go | W | P | W | W | Closed |
| Person · Go | P | P | P | P | Closed |
| Followers · Go | W | P | W | W | Closed |
| MyStats · Go | W | P | W | W | Closed |
| Charts · Go | W | P | W | W | Closed |
| CrewClash · Go | W | P | W | W | Closed |
| Battles · Go | W | P | W | W | Closed |
| Contests · Go | W | P | W | W | Closed |
| Beats · Go | W | P | W | W | Closed |
| BeatDay · Go | W | P | W | W | Closed |
| Crews · Go | W | P | W | W | Closed |
| Chats · Go | W | P | W | W | Closed |
| Chat · Go | P | P | P | P | Closed |
| Activity · Go | W | P | W | W | Closed |
| Judge · Go | W | P | W | W | Closed |
| Feedback · Go | W | P | W | W | Closed |
| Listened · Go | P | P | P | P | Closed |
| Career · Go | W | P | W | W | Closed |
| Radio · Go | W | P | W | W | Closed |
| Featured · Go | W | P | W | W | Closed |
| Playlists · Go | W | P | W | W | Closed |
| Collabs · Go | W | P | W | W | Closed |
| EditProfile · Go | W | P | W | W | Closed |
| Settings · Go | W | P | W | W | Closed |
| StudioSettings · Go | W | P | W | W | Local |
| Membership · Go | W | P | W | W | Closed |
| Security · Go | W | P | W | W | Closed |
| Blocked · Go | W | P | W | W | Closed |
| ReportProblem · Go | W | P | W | W | Closed |
| CreditsPage · Go | W | P | W | W | Closed |
| WhatNow · Go | P | P | P | P | Closed |
| NewSong · Make | P | P | P | P | Local |
| Write · Make | P | P | P | P | Local |
| MakeBeat · Make | P | P | P | P | Local |
| PostSong · Make | P | P | P | P | Closed |
| PostPhoto · Make | P | P | P | P | Closed |
| ShareBeat · Make | P | P | P | P | Closed |
| StartBattle · Make | P | P | P | P | Closed |
| NewCollab · Make | P | P | P | P | Closed |
| NewCrew · Make | P | P | P | P | Closed |
| NewRoom · Make | P | P | P | P | Closed |
| OpenSong · Go | P | P | P | P | Local |
| Tracks · Go | W | W | P | W | Local |
| Mixer · Go | W | W | P | W | Local |
| Pads · Go | W | W | P | W | Local |
| Keys · Go | P | P | P | P | Local |
| Lyrics · Go | W | W | P | W | Local |
| SongSettings · Go | W | W | P | W | Local |
| Input · Go | P | P | P | P | Local |
| Takes · Go | W | W | P | W | Local |
| Effects · Go | W | W | P | W | Local |
| Tune · Go | W | W | P | W | Local |
| MixForMe · Go | P | P | P | P | Local |
| Mastering · Go | W | W | P | W | Local |
| SaySound · Song | P | P | P | P | Local |
| AddBeat · Go | P | P | P | P | Local |
| Export · Go | P | P | P | P | Local |
| Record · Live | P | P | P | P | Local |
| Stop · Live | P | P | P | P | Local |
| Play · Live | P | P | P | P | Local |
| Pause · Live | P | P | P | P | Local |
| Restart · Live | P | P | P | P | Local |
| Chop · Go | P | P | P | P | Local |
| ToPads · Go | P | P | P | P | Local |
| Analyze · Go | W | W | P | W | Local |
| EvenOut · Go | P | P | P | P | Local |
| Undo · Song | W | W | P | W | Local |
| Redo · Song | W | W | P | W | Local |
| SetTempo · Song | W | W | P | W | Local |
| Click · Live | P | P | P | P | Local |
| CountIn · Song | W | W | P | W | Local |
| Mute · Song | W | W | P | W | Local |
| Solo · Song | W | W | P | W | Local |
| Volume · Song | W | W | P | W | Local |
| Autotune · Song | W | W | P | W | Local |
| Loop · Live | P | P | P | P | Local |
| AddDrums · Song | W | W | P | W | Local |
| AddInstrument · Song | W | W | P | W | Local |
| AddTrack · Song | W | W | P | W | Local |
| Retake · Live | P | P | P | P | Local |
| Monitor · Live | P | P | P | P | Local |
| MusicPlay · Live | P | P | P | P | Closed |
| MusicPause · Live | P | P | P | P | Closed |
| MusicNext · Live | P | P | P | P | Closed |
| SendToHot · Yours | P | P | P | P | Closed |
| DeleteSong · Yours | P | P | P | P | Local |
| DeleteTake · Yours | P | P | P | P | Local |
| DeleteAccount · Yours | P | P | P | P | Closed |
| SignOut · Yours | P | P | P | P | Closed |
| SendMessage · Yours | P | P | P | P | Closed |
| Follow · Yours | P | P | P | P | Closed |
| Block · Yours | P | P | P | P | Closed |
| DeletePost · Yours | P | P | P | P | Closed |
| HowTo.RecordSong | P | P | P | P | Local |
| HowTo.AddBeat | P | P | P | P | Closed |
| HowTo.Latency | P | P | P | P | Local |
| HowTo.Autotune | W | W | W | W | Local |
| HowTo.FindKey | W | W | W | W | Local |
| HowTo.Effects | W | W | W | W | Local |
| HowTo.SaySound | W | W | W | W | Local |
| HowTo.Mix | W | W | W | W | Local |
| HowTo.Master | W | W | W | W | Local |
| HowTo.Export | P | P | P | P | Closed |
| HowTo.Post | W | W | W | W | Closed |
| HowTo.Lyrics | W | W | W | W | Local |
| HowTo.Tempo | W | W | W | W | Local |
| HowTo.CountIn | W | W | W | W | Local |
| HowTo.Drums | W | W | W | W | Local |
| HowTo.Instrument | W | W | W | W | Local |
| HowTo.MakeBeat | W | W | W | W | Local |
| HowTo.MoreTracks | W | W | W | W | Local |
| HowTo.EditClip | W | W | W | W | Local |
| HowTo.Undo | W | W | W | W | Local |
| HowTo.RestoreTake | W | W | W | W | Local |
| HowTo.Loop | W | W | W | W | Local |
| HowTo.Retake | W | W | W | W | Local |
| HowTo.MuteSolo | W | W | W | W | Local |
| HowTo.Volume | W | W | W | W | Local |
| HowTo.Bluetooth | P | P | P | P | Local |
| HowTo.UsbMic | P | P | P | P | Local |
| HowTo.MicQuiet | P | P | P | P | Local |
| HowTo.Noise | W | W | W | W | Local |
| HowTo.HearBeatInTake | W | W | W | W | Local |
| HowTo.HearYourself | P | P | P | P | Local |
| HowTo.ProjectFile | P | P | P | P | Closed |
| HowTo.Judging | W | W | W | W | Closed |
| HowTo.JudgeRank | W | W | W | W | Closed |
| HowTo.EarnCredits | W | W | W | W | Closed |
| HowTo.UseCredits | W | W | W | W | Closed |
| HowTo.Hot | W | W | W | W | Closed |
| HowTo.MoreJudges | W | W | W | W | Closed |
| HowTo.Battles | W | W | W | W | Closed |
| HowTo.Contests | W | W | W | W | Closed |
| HowTo.Crews | W | W | W | W | Closed |
| HowTo.Collab | W | W | W | W | Closed |
| HowTo.Collaborators | W | W | W | W | Closed |
| HowTo.Message | W | W | W | W | Closed |
| HowTo.FindPeople | W | W | W | W | Closed |
| HowTo.Playlist | W | W | W | W | Closed |
| HowTo.Invite | W | W | W | W | Closed |
| HowTo.EditProfile | W | W | W | W | Closed |
| HowTo.ShareLink | W | W | W | W | Closed |
| HowTo.Password | W | W | W | W | Closed |
| HowTo.TwoStep | W | W | W | W | Closed |
| HowTo.Membership | W | W | W | W | Closed |
| HowTo.Notifications | P | P | P | P | Closed |
| HowTo.Offline | P | P | P | P | Closed |
| HowTo.Iphone | P | P | P | P | Closed |
| HowTo.Free | W | W | W | W | Closed |
| HowTo.DeletePost | W | W | W | W | Closed |
| HowTo.DeleteAccount | W | W | W | W | Closed |
| HowTo.BlockReport | W | W | W | W | Closed |
| HowTo.Who | W | W | W | W | Closed |
| Cannot.Words | W | W | W | W | Closed |
| Cannot.Impression | W | W | W | W | Local |
| Cannot.Stems | W | W | W | W | Local |
| Cannot.Stores | W | W | W | W | Closed |
| Cannot.Plugins | P | P | P | P | Local |
| Cannot.Money | W | W | W | W | Closed |
| Cannot.Fakes | W | W | W | W | Closed |
| Cannot.Pictures | W | W | W | W | Closed |
| Cannot.Opinion | W | W | W | W | Closed |
| Cannot.Live | W | W | W | W | Closed |
| Cannot.OtherWords | W | W | W | W | Local |
| Cannot.Download | W | W | W | W | Closed |
| Cannot.Orchestra | W | W | W | W | Local |

## DX-BV3-A01–A04 task record

**IMPLEMENTED** by Codex on `codex/barvis-v3-a`. No numeric usage ceiling supplied. Base verified against GitHub before editing. Claude's teens-and-join, tutorial pictures and the separate Studio check remained separate. No age settings, accounts, enrollment, rooms, reviews, model assets, recording engine or feature flags changed. No merge or deployment approval.

| Task | Implementation commit | Scope and evidence |
|---|---|---|
| A01 | `6a61a45c5af918606abdd2a48c43e87d3783bbab` | Matrix above covers 97 actions (40 in songs), 60 answers and 13 limitations. |
| A02 | `ffe33a911eb0c264c8fe1d93f5f4a45e55278b4d` | Host-dependent answers in Barvis, HowTo, Talk, patches.mjs and ear exports. Website checks desktop bridge support. Studio requires installed inserts. No launch button. |
| A03 | `d50e9d154bee7bca91a736ad82d312a81571dddc` | Targets, Barvis and BarvisStudio. Exact names, selected IDs, unique roles and unambiguous clips. No unknown-audio lead fallback. Instrumentals get arrangement and mixer options. |
| A04 | `3c99d797462ed0cca7ee0a01b834f0697ed6fa20` | Talk, Targets, BarvisCard, BarvisStudio, SongScreen, BarvisSocial, MainActivity, WebStudio, barvis.js, door.js and studio/studio.js. Also routes explicit VST questions ahead of trained generic Effects matches. Tests in FoundationTest, BarvisSnapshots and web/test/barvis.test.js. |

**Safety choices.** Confirm Retake through the existing dialog. One mixer edit per request. Undo remains one existing controller operation per edit. A partially completed chain reports prior outcomes and stops at refusal. Ask again inside a shared project when the open is deferred. Pending steps belong only to their destination controller. A requested recording is not proof of a saved take. Explicit literal names are supported for direct mute, unmute, solo and turn up/down forms. Unknown or ambiguous requests may require selecting a track manually. Precise dB commands remain outside this phase.

**Executed locally on A04 sources.** Standalone Kotlin 2.2.21, JDK 21 and JUnit 4.13.2. Compiled the shared barvis package plus Phrases and the following four suites, then from app ran `java -cp "$CP" org.junit.runner.JUnitCore org.paw.app.barvis.{BarvisTest,HowToTest,TalkTest,FoundationTest}`. 32 passed, zero failed or skipped. Compiled the same package plus listener and web/studio/ear/src/Exports.kt with K2JSCompiler and the JS stdlib, then ran `BARVIS_TEST_MODULE=/tmp/bvjsout/barvis.mjs node web/test/barvis.test.js`. Four passed, zero failed or skipped, including all 486 kept lines, mocked host changes and partial failure. These temporary compiler paths are local only. `node web/studio/sync.mjs` synchronized 139 files. Node syntax checks on all three changed runtime JS files and `git diff --check` passed.

**Open checks.** No Android SDK here. Full Compose Studio, installed Android, Windows, real VST3, USB, speech handback and two-account collaboration are unverified. No live inference. Source sync is not a client build. The next checkpoint is to run `tools/unit_tests.sh` in the Android validation environment, including all three new BarvisSnapshots checks, and run `node web/test/barvis-song.js /tmp/look chromium` with a built site. Exercise failed opens, selection changes during speech, Retake cancellation and undo on device. Verify the Windows insert host present and absent. Keep youth access off pending separate server capability, legal and founder review. Stop before B.
