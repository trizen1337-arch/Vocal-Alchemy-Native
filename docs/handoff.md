# Deivox AI development handoff

The active release is `integration/deivox-release-consolidation`. Start with [the current release checklist](release-checklist.md), [project persistence](project-file.md), [the scope and backlog](scope.md), and [known issues and verification](status.md). Use the exact artifact source SHA when reproducing a release. Use the two BARVIS handoffs for inference accounting, local migration validation, benchmarks and later owner-approved quality evaluation.

Keep one written release scope and one checklist. Distinguish observed behavior, scripted fixture results, hardware checks and proposed work. When updating a release branch, record the starting refs, verified artifacts, remaining blockers and which production actions need owner approval. New ideas go into the backlog.

## Historical handoff, 28 December 2026

For whoever works on Deivox next. Go on from the newest commit of `claude/deivox-takeover`. It holds all of
`codex/deivox-song-collabs`, `claude/deivox-clean-sound` and beta 4 (0.1.0-beta.4, version code 30).
`vocal-alchemy/phase0-native-baseline` is the release branch: a push there tests, signs and drafts a release and
builds the Google Play bundle. It never sends anything to Google.

## What beta 4 holds

- Recording: no click when a mic or headphones are plugged in, less fuzz, and the mic that is plugged in is used
  without setting it on each track.
- A posted song can lead to its Studio project, and people can ask to join. Only people let in hear the recordings.
- 18 and up on the website and in the rules, privacy and terms. Who is signed in is asked once per device.
- Covers move on older songs too. The crew page no longer crashes when a member wears a crew tag.

## Measured, against the same app before the tuning (emulator, `tools/measure`)

| | before | after |
| --- | --- | --- |
| App with both processors | 117 MB | 92 MB |
| Memory on the first screen | 71 MB | 54 MB |
| Memory with a 21 track song | 116 MB | 102 MB |
| Work with that song open and at rest | 12% of a core | 2% |
| Work while it plays | 88% | 70% |
| Work out of sight | 2.3% | 0.1% |
| Time to open | about 1.4 s | the same |

## Not tried on a real phone

Everything above. By ear and by hand: plug a USB mic in while a song plays; record without setting anything; sing
loud; record with Hear yourself off; scroll and play a song with many tracks; leave the app and come back. The
website's studio hasn't been tried on a real iPhone.

## Things to know

- The app people get is shrunk (R8, `app/shrink.pro`, names kept). Something reached only by name from C++ or by
  reflection needs a line there. `[release]` in a commit message runs the phone checks on that build.
- `[site]` in a commit message has GitHub build the website; putting it and the server live is in `web/README.md`
  and `social/worker/README.md`. What is live now stands at the end of `web/README.md`.
- `claude/barvis-writes` (not merged) also has a migration 0027. Whoever merges it renumbers it.
- `[measure]` compares the app with the commit in `tools/measure/BEFORE`.

## Left for later

- The time to open, the 80 MB of built-in sounds, and playing on without a gap when something is plugged in.
- Before going public on Google Play: a way in for Google's reviewers, whether Google's billing code fits the GPL,
  and a closed test with 12 people for 14 days.
