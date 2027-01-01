# Beta 7 for Google Play: for checking and submitting

Nothing was uploaded to Google Play. Check these yourself before you submit.

| | |
| --- | --- |
| File | `Deivox-0.1.0-beta.7-google-play.aab`, 90,211,727 bytes |
| Where | [Actions run 53080442834](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53080442834), artifact `for-google-play` (a zip with the bundle and its checksum; needs a GitHub sign-in, kept about 90 days) |
| SHA-256 | `2372b666ab9fe98ec34220e70be8ba4b0e45f0749608829b0251cffcd565c94d` |
| Package, version | `com.deivox`, code `33`, name `0.1.0-beta.7`. Beta 6 was 32 |
| Commit | `37ab18934963a4577b2630febb9f2f671baefa28` |
| Android | 12 (31) and newer, targets 36 |
| Signed with | the existing Deivox key, `C1:85:F7:A7:A9:DD:DC:AB:F7:B7:34:1B:F0:85:E2:C1:1F:0D:DB:B6:4B:1C:18:63:A5:25:A6:EB:12:A0:78:68` |
| Checked by | [run 53086603409](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53086603409): checksum, signature, package, version, permissions |
| Permissions | as in Beta 6: internet, network state, record audio, notifications, notification policy, foreground service (data sync, media playback, microphone), wake lock, boot completed, billing |

**Track:** internal testing, as before. Compare the last code Play has: it must be below 33.

**Release notes (en-US)**

    <en-US>
    New in Beta 7
    - The microphone comes on only when it's needed.
    - An easier start in the studio, and names on its buttons.
    - Type an exact value for a knob.
    - Retake asks before it replaces a finished take.
    - Your songs and your collabs in one Studio Library.
    - New symbols and patterns on Radio's cards.
    </en-US>

**Look at before submitting**
- Sign-up is open now. Data safety, the target audience (18 and over) and the app access details for reviewers have to match that.
- Google's age check is **not** in this bundle, and the app asks nobody's age range. By our reading California's rule for new copies starts January 1, 2027 and expects that. See `docs/age-access/HANDOFF.md`.
- The bundle has Google Play Billing in it, and PAW is under the GPL. That question is open since Beta 2 (`docs/audit/RESEARCH.md`, section 1).
- Buying inside the Play copy stays shut: the server has no `PLAY_SERVICE_ACCOUNT`.
- Never tried on a real phone in this exact build. The preview the owner tried came from the same app code, but was a debug build on the test server.
