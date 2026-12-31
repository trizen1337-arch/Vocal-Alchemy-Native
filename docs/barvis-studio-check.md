# BARVIS Studio check — first private slice (v1)

Base 29220b32c1c89f76fdce03d83de2d10181f5095b. Off by default, local opt-in from Studio More menu → Experimental Studio check: On → BARVIS Studio check. No server, AI, review queue, judging, upload, deployment or database migration. No Worker/listener edits.

## Evidence format (in memory; no network contract yet)

`StudioEvidence(sampleRate: Int, endFrame: Long, vocals: Set<Int>, findings: List<StudioFinding>)`. The controller binds it to the exact in-memory Song snapshot; if the Song changes, findings are stale. The set is explicitly chosen by the artist, not inferred from track names or genre. IDs are local project IDs, not account IDs.

`StudioFinding(kind, from: Long, to: Long, measuredDb: Float, referenceDb: Float?, changeDb: Float)`. Range is [from,to), in project frames, not byte offsets. Kind:
- FullScaleRisk: float master output **sample** peak at or above 0 dBFS, max peak over consecutive flagged windows, reference 0 dBFS. This is a risk of output clipping, not evidence of ADC clipping, true-peak measurement or unrecoverable flattened source samples. Proposed whole-song master fader reduction to bring measured maximum to -1 dBFS (recheck).
- VocalLevelDip: aggregate selected vocal bus RMS dBFS minus aggregate remaining audible project RMS dBFS, before master FX/fader. Compare to median of the same song wherever both groups exceed -45 dBFS. At least eight active windows, two consecutive complete 1-second windows >=6 dB below median and five outside the run. measuredDb is mean of flagged ratios; referenceDb is median. Suggest reversible +2 dB gain automation on selected strips, with 100 ms ramps inside region; no overwrite of existing gain automation; no universal target ratio. Intentional differences, rests, overlapping vocals and effects can explain findings. This does not diagnose intelligibility or grade an artist.

Sorted by category and time, max 20 findings. Whole master output is rendered float (no integer peak guard); group renders use existing per-track effects/faders, clip edits, sampler and offline renderer, neutral master. Existing SoundMap RMS/peak meter scans 15 one-second hops at a time. Final partial window is measured separately (under 16 frames omitted); partial windows not eligible for vocal comparison. No tails after timeline end analyzed. Restrict to 2 seconds–5 minutes, 8–48 kHz, private non-shared projects, no solos, bus/send routing, active Make Room or muted master. Muted tracks excluded. More complex routing requires further work. Other automation is rendered; finding apply refuses preexisting gain lanes in selected tracks or fader limit. SoundMap/renderer errors discard entire result; no claim if unsupported.

## UI and actions

One card per finding: what, time, one experiment, Jump to (seek), Preview (existing mix preview + temporary audition loop), Apply (existing putMix, one undo step) and Undo (existing undo, only if exact applied snapshot is current). Preview cannot save changes, ends on dialog close, and must stop before Apply. Preview includes existing 250 ms audition padding. Jump sets timeline mode and playhead; close to inspect the timeline. Apply invalidates the result; rescan after any change. Undo remains in normal project history. No automatic fix. No raw audio writes other than scratch float WAV, reused serially and deleted in finally; no project export artifact. Scan uses existing shared offline mutex, IO context, measuring guard and cancellation check between renders and measurement blocks. Stop waits for the currently running native render; no global cancel call that could affect another export. No audio callback changes.

## Future review compatibility

Do not send this object automatically. If Claude later consumes a derived evidence envelope, agree explicit opt-in, immutable audio/project revision, algorithm version, source scope, units, validity and evidence expiry. The master peak claim belongs only to master output; vocal/rest relative RMS belongs to the chosen project tracks (not stereo uploads). No public scores or credits. Results not proof of source authenticity.

## Tests and real device gate

Added deterministic unit tests for sustained dip vs silence/single-second transient, clipped-output window, partial-window abstention, immutable suggestion and gain lane interpolation. Verify stopped transport, no upload, preview restore after close/audio focus loss, jump frame, apply/undo, stale result, clipping guard and intentional quiet vocals on actual phone. Check two separate vocal tracks against a beat, imported instrumental, pattern/instrument, FX, muted tracks, no bus/send acceptance, rejecting shared projects, and a long scan with cancel. Check temp cleanup, disk, responsiveness, thermal, recording/export contention and web compilation/parity before enabling. No paid calls. 
