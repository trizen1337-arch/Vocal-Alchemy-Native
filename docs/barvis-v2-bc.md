# BARVIS V2-B and V2-C handoff

The resource and pipeline baseline is V2-A, commit `97bb4ea36d7a617c40d73b6fba2fb9fab027fae1`. This phase uses its existing scheduler, review limits, shared meter, leases, checkpoints, opt-outs and accounting. It requires no new migration, provider or model.

## Feedback changes

- The lyric prompts ask how specific choices work, including double meanings, imagery, shifts in perspective and form. The worker verifies quotations at their exact line, separates readings from observations, and accepts sparse output. Optional tests use a specific passage, describe a comparison the artist can make, and are framed against the artist's stated goal when supplied. A weaker transcription gets tentative observations without lyric edit advice. The existing missing-lyric detector still flags unmatched passages without attributing them to particular collaborators.
- Short reviews favor one or two distinct insights. Full reviews can connect different sections, explain distinct local choices, present up to two prioritized artistic experiments, and include measured evidence and a technical listening test when warranted. Repetition, brevity and the absence of a hook are treated as formal choices. When the evidence for a paid lyric read is insufficient, the existing failed-review and refund path applies.
- Dictionary-backed examples describe internal echoes, alternating endings and differences in written phrase length. These observations concern the text. The worker can identify a recognized entrance, measured silence, whole-export dynamics and stereo properties. Delivery, timing against the beat, stem balance, individual processing choices and actual listener reactions require evidence beyond those measurements.
- Artists can request a measurement-only full review for a lyric-free track by starting its goal with **Instrumental** when export measurements are available. That path uses the same full-review price, allowance, priority, scheduling and cancellation rules, and makes zero inference calls. It can discuss measured pauses, endings, contrast and stereo tradeoffs. The eligibility for a lyric full review continues to require enough English text. Existing clients can render the review fields, and updated native and web clients preserve the original section number when an unsupported section is omitted.

## Illustrative comparisons

These are excerpts rendered by the benchmark from scripted provider replies for the same kitchen-and-river lyric. They illustrate how the software presents a reading and a recommendation. A live provider did not generate the examples.

| Review | V2-A | V2-B/C |
| --- | --- | --- |
| Short, on “the kettle sings at seven” | “It puts a time on the day and makes the routine specific.” | “The kettle gives the daily routine a fixed hour before the narrator leaves, making time feel like an obligation. Read a draft without the hour and compare whether leaving still feels like a break from a repeated obligation.” |
| Full, on the opening and the closing image | “It puts you in the kitchen before anything happens.” The mock gave independent notes for each part. | The report pairs “the kettle sings at seven” with “the river never asked me” and offers this reading. “The fixed time in the kitchen gives way to a river that needs no explanation, turning departure from a scheduled task into a possible release.” It then prioritizes testing the opening against the stated goal and names the written “door” and “floor” echo. |

## Resource comparison

Eight identical workload fixtures ran against V2-A and V2-B/C with scripted inference, SQLite D1 and in-memory R2. The fixtures include tagged and untagged short reviews, transcription, an artist goal, full reads, transcription reuse, a provider timeout and interrupted publication. Calls include retries. Input and output sizes measure the serialized mock payloads. The text-only rows apply to chat-style messages and replies. Neurons use the same rate estimator and simulated usage in both revisions. The p95 uses the nearest-rank value over eight fixtures.

| Metric | V2-A | V2-B/C |
| --- | ---: | ---: |
| Inference calls | 35 | 35 |
| Serialized inference input, bytes | 489,637 | 479,924 |
| Serialized inference output, bytes | 8,297 | 10,346 |
| Chat messages, bytes | 58,202 | 48,489 |
| Chat replies, bytes | 2,423 | 4,438 |
| Estimated neurons, mean | 85.96 | 84.53 |
| Estimated neurons, p95 | 109.19 | 107.89 |
| D1 standalone reads | 34 | 34 |
| D1 write statements | 158 | 158 |
| SQLite rows changed, including triggers | 154 | 154 |
| D1 round trips | 162 | 162 |
| Persisted review JSON, bytes | 4,433 | 8,153 |
| R2 GET operations | 9 | 9 |
| R2 HEAD, PUT and DELETE operations | 0 | 0 |

Every paired fixture used the same call count. The separate paid instrumental regression recorded zero calls. The text-heavy output and final review storage grew even though the estimates and operation counts held or fell. Cloudflare charges and model quality in live use remain outside this measurement. New prompt inputs invalidate stale lyric-stage checkpoints by their existing input keys. Compatible transcription checkpoints keep their V2-A identity.

```sh
baseline_dir="$(mktemp -d)"
git archive 97bb4ea36d7a617c40d73b6fba2fb9fab027fae1 social/worker | tar -x -C "$baseline_dir"
node social/worker/test/barvis-resources.mjs "$baseline_dir/social/worker" --craft
```

## Quality validation and release gate

| Criterion | Local coverage |
| --- | --- |
| Specificity and grounding | Rejects misplaced and partial-word anchors, unsupported signal claims, and overconfident statements about listeners. Renders the exact text beside the reading. |
| Interpretive depth | Dense philosophical fixture includes a supported double reading, a change in a recurring object, and a relationship across blocks. Separate fixtures cover internal and alternating rhyme and written phrasing variation. |
| Practical usefulness | Checks prioritized passage-level comparisons, rejects generic edits, and ensures uncertain freestyle transcription supplies no edit advice. |
| Genre and preference | Contrasting folk, country, avant-garde hip hop, soul, spoken word, freestyle and experimental ambient fixtures preserve the supplied context. Tests cover plain-language and advanced preferences through the existing goal field. |
| Restraint and repetition | Drops repeated anchors and repeated readings, leaves weak sections empty, and exercises insufficient evidence, a track without identified weaknesses, and a deliberately unconventional instrumental. |
| Short versus full | Checks cross-section relationships, independent section observations, measured evidence and prioritized options that are absent from the short review of the same song. |
| Compatibility | Exercises collaborator privacy, missing lyrics, an instrumental purchase, the original entitlement and refund tests, and all V2-A reservation and stale-worker tests. |

The scripted replies validate the pipeline and provide reviewable examples. They cannot establish whether the existing live model will consistently produce interpretations this specific or subtle. The remaining quality check is a small, owner-approved evaluation using the same provider in an isolated environment with a fixed budget. Use a curated, authorized set covering these fixture categories. Hold the recording, typed text, goal, limits and model constant between versions. Have human reviewers compare blinded short and full pairs for grounding, depth, useful experiments, genre fit, repetition and premium differentiation. Record actual provider usage, malformed replies, unsupported assertions and the rate of useful full reads. Owner approval and a native build check remain release gates. The changed Android presentation could be source-reviewed here, with build validation requiring an Android SDK.
