# Beta 7 candidate — isolated integration

Base: Beta 6 code 32, a64e8e70. Merged studio-library-phase1 bd7675ca and youth-family-screens 5af41a96. Candidate version 0.1.0-beta.7 / Android code 33. Next new migration: 0050; none added. Keep all six age/family flags off; no under-13 accounts.

Preserved the base /get implementation and both existing download manifests, no release or news changes. No deploy, live migration, Play upload, signing key or distribution. CI uses synthetic accounts and disposable local server/database; Windows package smoke checks run without release signing; Android builds without vaAge. CI results must be read for the final commit before calling the candidate verified. No real phone or PC tested by this change. See age-access handoff for remaining approval/device gates.

Initial candidate CI returned 542 pass / 8 fail: approval's query lacked the user age fields. Corrected query to include the complete user record, and allow permission revocation while flags are off. Rerun required on this follow-up commit; prior results are not final.
