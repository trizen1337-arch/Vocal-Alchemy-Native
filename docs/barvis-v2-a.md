# BARVIS V2-A resource safety and pipeline reliability

Baseline commit `6f66e641704151460d94bf72f865e43a8eded328` on `integration/deivox-release-consolidation`.

## Processing and resource enforcement

- The scheduler still attempts at most two jobs per invocation. A single D1 claim checks the UTC daily limit and the shared meter's existing admission headroom. The default is 40 first starts per day, with the existing `BARVIS_DAILY_LIMIT` override. Migration `0037` counts first starts in `ai_days.review_starts` in the same transaction, including when a review is later deleted. `started_at` keeps the first start and `attempts` advances on each claim.
- Each inference attempt reserves against `ai_days.hears + ai_days.writes` before contacting the provider. The limit is 9,000 neurons. Reservations use the Opus packet duration for transcription, a conservative input size and requested output maximum for text, and the existing fixed Clef estimate. Available measured usage settles against the UTC day of the reservation. A timeout, worker interruption or response without measured usage keeps the reservation charged. A stage that cannot reserve defers the review. Existing meter callers continue to use the same writing allowances and settlement behavior.
- The existing lease lasts ten minutes. Lease generation, expiry, artist and track eligibility, and the track input snapshot guard checkpoints and provider reservations. For completion, a fenced state transition, prior-review retirement, learning signals, and notice creation share one D1 batch. Terminal failure and opt-out or deletion operate with the existing unique refund ledger and credit trigger. Changes to the track while a worker is active invalidate publication from the old snapshot.
- Retries keep the same review record and use no additional member allowance or credits. Resource or database deferrals preserve the review's retry allowance when D1 can release the lease. The rolling 10 member short reviews per day, three included full reads per week, automatic and manual eligibility rules, and the debit and refund policies continue through the existing request routes.

## Checkpoints and retention

Completed transcription can be reused across attempts and review kinds for the same track and artist. Its identity includes the immutable R2 object key, track duration, transcription model, input language mode, and transcription version. In-progress transcription chunks, classification, artist intent and valid lyric-model replies use bounded per-review checkpoints. Their keys include the audio object key and applicable stage inputs and options. Recognized styles already use the shared D1 style store.

V2-A keeps temporary checkpoint JSON in the review row, capped at approximately 256 KiB of text with a 32 KiB per-entry limit. Terminal rows clear checkpoints. Opt-out clears intermediate evidence and hides the review using the existing visibility rules. Deletion clears evidence and published review contents. Completed transcriptions can remain on the latest short and full reviews for reuse. Each upload has a fresh object key, so cache validation needs no R2 HEAD requests.

Existing review results, timestamps, answers and ledger entries remain readable. Legacy transcriptions lack a verifiable audio key and processing version. The first future review of a track with only legacy evidence may need to transcribe the audio once to establish a bound checkpoint. Calls already handed to a provider can finish after cancellation or lease expiry. Their reservation remains accounted for and the worker loses permission to publish or continue processing. A provider reply lost before its checkpoint is committed can require a repeat call. The meter is an estimate based on the existing model rates and reported usage. It cannot determine a provider's exact bill or cancel an accepted request.

## Local comparison

The benchmark ran both pipelines on eight identical fixtures with mocked providers, local SQLite D1 fakes, and an in-memory R2 fake. It checked exact equality of stored review results. The provider estimates apply the same estimator and simulated usage to both paths, including a timeout after the simulated provider accepted a request. They measure estimated provider work separately from the conservative amount reserved for admission. The p95 uses nearest rank over the eight fixtures.

| Metric | Baseline | V2-A |
| --- | ---: | ---: |
| Inference calls, total | 39 | 35 |
| Estimated neurons, total | 790.63 | 687.67 |
| Estimated neurons, mean per fixture | 98.83 | 85.96 |
| Estimated neurons, p95 per fixture | 212.14 | 109.19 |
| D1 standalone read statements | 74 | 34 |
| D1 write statements | 100 | 158 |
| SQLite rows changed, including triggers | 90 | 154 |
| D1 round trips | 164 | 162 |
| R2 GET operations | 10 | 9 |
| R2 HEAD, PUT and DELETE operations | 0 | 0 |

Each ordinary fixture used the same number of inference calls. The interrupted-publication fixture used five calls after checkpoint recovery, down from nine. Write overhead comes from pre-call reservations, measured-usage reconciliation, checkpoints, the daily start trigger, and the fenced publication batch. Read counts are standalone statements, and row changes are SQLite observations. Cloudflare D1 billed rows and dollar charges are outside this fixture.

To reproduce from the repository root, export the verified baseline and run the benchmark against it.

```sh
baseline_dir="$(mktemp -d)"
v2a_dir="$(mktemp -d)"
git archive 6f66e641704151460d94bf72f865e43a8eded328 social/worker | tar -x -C "$baseline_dir"
git archive 97bb4ea36d7a617c40d73b6fba2fb9fab027fae1 social/worker | tar -x -C "$v2a_dir"
node social/worker/test/barvis-resources.mjs "$baseline_dir/social/worker" "$v2a_dir/social/worker"
```

## Migration and rollback

`social/worker/migrations/0037_barvis_pipeline.sql` is required before a future rollout. It adds three review fields, a shared-meter daily count and a trigger, and seeds starts from existing review timestamps. A legacy timestamp may reflect the last baseline attempt. Validation ran locally with all preceding migrations and an upgrade fixture containing an existing review and AI usage.

Quiesce the scheduler and let existing leases expire before changing the Worker version. The baseline Worker can read the additive schema. Rolling back the Worker restores its original admission and retry behavior, so the V2-A safety guarantees require the V2-A Worker. Keep the additive schema and existing credit and usage ledgers. Clear review checkpoint metadata before mixing versions or resuming V2-A after baseline processing because the baseline Worker can rewrite transcripts without updating their identity. A UTC boundary avoids carrying baseline retry timestamps into the new daily count.

## V2-B handoff

The listening and review-rendering contracts and prompts are available through the existing `listener/job.js` and `listener/words-ask.js` entry points. Keep model calls routed through `ai.run` and allow `ReviewDeferred` to reach the queue from any new fallback. The stage keys include prompt text and inference options, so prompt changes invalidate affected model checkpoints. Change `CHECKPOINT_VERSION` if the stored stage representation or compatibility rules change. Change `TRANSCRIPT_VERSION` for audio extraction, recognition or normalization changes. Preserve the transcription version for lyric-only changes that can still consume the same evidence. Use the V2-A branch as the handoff and rerun the mocked resource comparison when modifying the pipeline.
