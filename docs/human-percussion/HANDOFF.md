# Human Percussion — candidate phase 1

Base: claude/deivox-web-dx-one-app at cb9c92f4d178959f70006f8c69367195416e48d4. Isolated branch; no merge, release or deployment.

16 CC0 body-percussion recordings, pinned source in manifest.json, adapted to the existing 16-place kit. Total WAV bytes: 1775800. Actual source headers show mixed 24-bit PCM and 32-bit float. Original blob IDs, measured sizes, formats, peaks and frames are recorded. Converted to mono 48 kHz PCM16; numeric format, peak, and non-finite checks performed. No listening check yet. These are actual body taps, snaps, stomps and claps; fixed pad roles are approximate, not beatbox kicks or cymbals. No true velocity-layer/round-robin switching claimed.

Android and web share the existing kit directory via web/studio/assets.mjs. Existing recipes omit kit override. Engine 2 supports explicit body palette; engine 1 remains frozen. Optional kit=human-body-1 field. Existing composer may use kit duration for turn/fill behavior; the palette does not intentionally roll other parts. Drum lock prevents palette changes. DAW sampler selects kit or individual samples. Keys uses a separate SoundFont engine, so no duplicated SF2 or unverified MIDI integration.

Before merge: run Kotlin tests including HumanPercussionTest and unchanged beat fingerprints, Compose snapshots, web build/Studio tests, verify phone/PC pad preview, placement, reopen, auto generation, mixdown and shared beat metadata. Compare onset, tails and relative levels (quiet snaps vs stomps); no full Android checkout/toolchain available in this session.

Next: acquire cleared Freesound one-shots via legitimate account, audit and add another immutable kit. No dedicated beatboxing yet; full starter target incomplete. Do not clone voices or train models. Hum-to-Groove should map detected labels to existing Place contract and kit IDs rather than altering timing or copying samples. Keep its branch, phone widgets and wearable controls separate.

Dec 31, 2026: the recordings came out far quieter than every other kit (the soft finger clap at 2% of full scale), so half the pads couldn't be heard beside a beat and `RealSessionTest.drumsOnTheRealEngine` failed. Each is now at the usual peak of its pad in the other 15 kits; `levelledBy` in manifest.json says by how much. Nobody has listened to it yet.
