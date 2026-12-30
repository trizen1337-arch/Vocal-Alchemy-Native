# Smart Input — Intelligent Guidance V1
Status: proposed; isolated from remediation acceptance. No DSP or capture changes.

## Contract
Consume the typed InputCalibration::Result and Channel fields after analysis on the worker. Never parse the English report. Only selected channels affect the summary. Route/version invalidation remains owned by the existing panel. A failed or stale calibration cannot produce a ready summary. Do not infer a broken cable, hardware identity, furnace, or absence of interference. No persistent identifiers, network, inference, gain changes or PCM writes.

## Priority
1. Invalid result, no selected channel, missing/invalid samples: measurement incomplete; retry.
2. Any selected channel with clipped samples or <3 dB headroom: check loudest passage; move back or lower hardware gain if available. Clipping cannot be repaired by trim.
3. Missing performance: retry after cue; if quiet samples were also zero, check live meter and input selection.
4. Missing noise floor: repeat quiet measurement.
5. Existing CheckDc/CheckHum advice: possible interference, not a diagnosis.
6. Existing ReduceBackground advice: reduce nearby noise and repeat.
7. Existing RaiseInput advice: move closer and repeat loudest passage; no automatic trim.
8. Otherwise: input detected; no immediate issue indicated by this measurement. Not a guarantee of recording quality.

Noise labels are descriptive dBFS bands, not acoustic SPL or universal quality standards: <=-80 very low, >-80 to -60 low, >-60 to -45 moderate, >-45 elevated. Missing/nonfinite is unknown. Digital silence and the analyzer's -120 dBFS floor are not evidence of a quiet room. Labels only for selected channels with a valid noise estimate and nonzero quiet AC RMS. No fluctuation label in V1: current analyzer exposes a median but no dispersion. Future worker-side block quantiles require separate validation.

## UI
Show one prioritized action and per-selected-channel environmental labels. Expand existing report for technical details; retain secondary advice and unused-channel measurements. No new buttons that alter gain. Use text alongside status icons, accessible labels and existing theme. Do not claim the room is quiet from a single window; say measured background. Preserve existing retry and close behavior. Existing bridge returns a string: integration needs a version-bound typed result or separately generated structured summary; do not parse the report. Keep web patch compatibility.

## Acceptance
Test invalid/stale results, no selected channels, silent selected channel, unused silent channel, clipped and quiet channels together, missing noise, nonfinite values, low-level advice, hum/DC flags, exact boundaries, and both Samson examples (-75.9 and -86.1 dBFS). Verify no capture or WAV changes. Android UI and web sync remain required before integration. No release without owner approval.
