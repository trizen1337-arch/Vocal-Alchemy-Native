# BARVIS command speech • P1-002

## What changed

Android uses Android SpeechRecognizer, preferring the on-device service. The browser, PWA and Windows desktop shell use Web Speech when exposed. Installed iPhone web apps retain their typing fallback. The recognizer is separate from the Kotlin cue matcher and the bundled SmallEar intent classifier. Server song transcription is unrelated.

Both speech adapters previously requested one US English transcript. The web adapter could accept an interim transcript on silence or abort. Both cards could immediately run the first interpretation. These are reproducible failure paths. We have no paired tester audio and transcript evidence to assign individual reports to one stage.

The speech region defaults to a device English locale where available. The region preference is local. The picker selects English recognition variants, without claiming multilingual command support. Providers may ignore hints, return fewer than four results or require a language pack. Android requests 1.2 and 1.8 second silence intervals. Browsers request continuous results with a 1.8 second final-segment grace period and a 30 second listening limit. The provider can still stop earlier.

A final speech result shows the transcript and previews the proposed action. Tap an alternate transcript to reinterpret it, edit the field to type, or retry. Typed commands retain their normal path. No provider confidence cutoff is imposed. Providers vary in how they expose confidence. The intent matcher retains its trained score thresholds (1.0 for recognition, 1.2 for certainty and 0.8 separation). These scores are not speech probabilities. The existing song and app contexts, name lookup, recording guard and protected-action gates remain in place.

No audio is saved by this change. An OS or browser provider may process audio remotely as disclosed on the card. Existing voluntary feedback sends text only when confirmed.

## Real-device validation still required

Use volunteers who choose their own wording and English region. Compare quiet and everyday background sound, slow and fast delivery, a pause before the object, and different emphasis. Exercise Android with and without local language packs, Windows desktop, Chrome, Safari on Mac and iPhone, and installed web apps. Check denied permission, unavailable service, switching regions, stopping mid-phrase, reopening and starting a Studio take afterward.

For each attempt compare the displayed words with the intended command. Correct the text and check the action independently. If the transcript changes the meaning, classify it as recognition. If correct words lead to the wrong action, classify it as interpretation. Record aggregate outcomes only. Do not collect recordings or identifiable transcripts.

## Future recommendations (not implemented)

- Measure first-choice and alternative recovery rates with consenting speakers before tuning any thresholds.
- Consider opt-in personal aliases for artist and track names, stored on device.
- Evaluate offline recognition on representative low-memory phones before adding a model. Measure battery, latency, download size and coverage by region.
