# Beta 6 for Google Play: for checking and submitting

Nothing was uploaded to Google Play. Check these yourself before you submit.

| | |
| --- | --- |
| File | `Deivox-0.1.0-beta.6-google-play.aab`, 90,167,125 bytes |
| Where | [Actions run 53024736772](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53024736772), artifact `for-google-play` (a zip with the bundle and its checksum; needs a GitHub sign-in, kept until March 31, 2027) |
| SHA-256 | `2e4acbb24e25b3ce04dc9f9c3e92ba43f7ba321af62a82903d9a9d167960f50b` |
| Package, version | `com.deivox`, code `32`, name `0.1.0-beta.6`. Beta 5 was 31 |
| Commit | `1c918fce553a6b8fb36da2b9e8d603032da4b375` |
| Android | 12 (31) and newer, targets 36 |
| Signed with | the existing Deivox key, `C1:85:F7:A7:A9:DD:DC:AB:F7:B7:34:1B:F0:85:E2:C1:1F:0D:DB:B6:4B:1C:18:63:A5:25:A6:EB:12:A0:78:68` |
| Checked by | [run 53042393421](https://github.com/trizen1337-arch/Vocal-Alchemy-Native/actions/runs/53042393421): checksum, signature, package, version, permissions |
| Permissions | internet, network state, record audio, notifications, notification policy, foreground service (data sync, media playback, microphone), wake lock, boot completed, billing |

**Track:** internal testing, as before. Compare the last code Play has: it must be below 32.

**Release notes (en-US)**

    <en-US>
    New in Beta 6
    - No invite code needed to join. Deivox is for people 18 and over.
    - Say whether you're here to listen, make music, or both.
    - New Radio with stations and unlimited skips.
    - More beat styles, body percussion and beatbox kits.
    - Blind battles: nobody hears a verse until it's answered.
    </en-US>

**Look at before submitting**
- Sign-up is open now. Data safety, the target audience (18 and over) and the app access details for reviewers have to match that.
- Google's age check is **not** in this bundle, and the app asks nobody's age range. By our reading California's rule for new copies starts January 1, 2027 and expects that. See `docs/age-access/HANDOFF.md`.
- The bundle has Google Play Billing in it, and PAW is under the GPL. That question is open since Beta 2 (`docs/audit/RESEARCH.md`, section 1).
- Buying inside the Play copy stays shut: the server has no `PLAY_SERVICE_ACCOUNT`.
- Never tried on a real phone in this exact build. The preview the owner tried came from the same app code, but was a debug build on the test server.
