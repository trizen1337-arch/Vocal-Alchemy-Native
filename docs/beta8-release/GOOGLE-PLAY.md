# Beta 8 for Google Play: for checking and submitting

Nothing was uploaded to Google Play. Check these yourself before you submit.

| | |
| --- | --- |
| File | `Deivox-0.1.0-beta.8-google-play.aab`, 90,217,857 bytes |
| Where | [Actions run 53097905492](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53097905492), artifact `for-google-play` (a zip with the bundle and its checksum; needs a GitHub sign-in, kept about 90 days) |
| SHA-256 | `3260797c1efc7db2c5f972438e001fc011dc92af3369c591e16e06482de30344` |
| Package, version | `com.deivox`, code `34`, name `0.1.0-beta.8`. Beta 7 was 33, Beta 6 was 32 |
| Commit | `6d037b2f4fc9ca68644f9abe4805134424c067f0` |
| Android | 12 (31) and newer, targets 36 |
| Signed with | the existing Deivox key, `C1:85:F7:A7:A9:DD:DC:AB:F7:B7:34:1B:F0:85:E2:C1:1F:0D:DB:B6:4B:1C:18:63:A5:25:A6:EB:12:A0:78:68` |
| Checked by | [run 53101212689](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53101212689): checksum, signature, package, version, permissions |
| Permissions | as in Beta 6: internet, network state, record audio, notifications, notification policy, foreground service (data sync, media playback, microphone), wake lock, boot completed, billing |

**Track:** internal testing, as before. Compare the last code Play has: it must be below 34.

**Release notes (en-US)**

    <en-US>
    New in Beta 8
    - The microphone comes on only when it's needed.
    - An easier start in the studio, and names on its buttons.
    - Type an exact value for a knob.
    - Retake asks before it replaces a finished take.
    - Your songs and your collabs in one Studio Library.
    - New symbols and patterns on Radio's cards.
    </en-US>

**Look at before submitting**
- Sign-up is open now. Data safety, the target audience (18 and over) and the app access details for reviewers have to match that.
- At its start this copy asks the server whether younger people may join, for at most 2.5 seconds, and then asks "Are you 18 or older?" as before. Younger people can't join: that is switched off on the server.
- Google's age check is **not** in this bundle, and the app asks nobody's age range. By our reading California's rule for new copies starts January 1, 2027 and expects that. See `docs/age-access/HANDOFF.md`.
- The bundle has Google Play Billing in it, and PAW is under the GPL. That question is open since Beta 2 (`docs/audit/RESEARCH.md`, section 1).
- Buying inside the Play copy stays shut: the server has no `PLAY_SERVICE_ACCOUNT`.
- Never tried on a real phone in this exact build. The preview the owner tried came from the same app code, but was a debug build on the test server.
