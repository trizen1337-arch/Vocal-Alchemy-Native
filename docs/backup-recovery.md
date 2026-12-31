# DX-RECOVERY: backup and restore runbook

Status: fixture rehearsal passed; production recovery NOT verified. No cloud, live data, credentials, migrations, deployment or billable service used. The owner must separately authorize any real backup/restore operation.

## Recovery objectives

Preserve committed source/history, signed-release provenance, account and entitlement IDs, relational data, audio, covers and other stored objects as one coherent recovery point. Do not restore a database without its associated objects. Device-local project files are not held by the server and require a separate user-controlled export/restore path. Choose and record acceptable RPO/RTO with the owner; a fixture runtime is not a production estimate.

## Establish a recovery point (future authorized maintenance)

1. Record UTC time, approved release commit, deployment versions, schema/migration history, binding names, object inventory and backup format/tool versions. Establish a consistent read snapshot across DB and object storage by coordinating writes (including background jobs and uploads), or capture a validated change journal and reconcile it. Do not rely on two unrelated exports being consistent.
2. Clone the approved repository as a mirror; run git fsck --full; create a git bundle --all and verify it. Save the full ref-to-SHA listing and the default branch. Independently include and checksum any Git LFS objects, submodule repositories, release assets, and necessary build/artifact provenance: a Git bundle alone does not contain those. Retain an independent copy of signing/key recovery instructions, not the keys in Git.
3. Create an authorized export/snapshot of the configured D1 database using the provider's supported export facility. Keep schema, indexes, data and migration ledger together. Validate a restore into an isolated database before accepting the export. The fixture below uses SQLite's consistent backup API; it is not a test of Cloudflare D1 export/import.
4. Enumerate all relevant object buckets and keys, including MEDIA, any configured site-file bucket and any future separately restricted evidence store. Copy objects with their content type, size, custom metadata, checksum and version where available; retain paths exactly. Reconcile the inventory against database references and identify missing/unreferenced objects. Never copy restricted evidence to a general-purpose backup: follow a separately authorized restricted retention/key policy.
5. Build a manifest: bundle, ancillary artifacts, DB export, object keys/metadata/bytes/SHA-256, source commit and ref list, schema/migration versions, snapshot time and validation results. Store an independently authenticated checksum/signature for the manifest off the snapshot; a manifest beside files is not protection against deliberate tampering. Encrypt backup material, restrict access, retain at least one independent copy and verify its recoverability. Never include plaintext Worker/OAuth/Stripe/signing secrets or private keys in source or logs. Record where the owner can recover secrets separately. Choose retention/deletion policy and approve any spend before configuring storage.

## Restore (isolated only)

1. Identify snapshot and target scope. A production incident requires owner approval, incident identifier, freeze plan and rollback pointer. Do not run a restore against active production resources. Verify the manifest independently and check every artifact before proceeding; reject unexpected/missing files and checksum differences.
2. Restore repository to a new bare mirror from the bundle, recover refs/tag and default branch, run git fsck --full and compare exact ref-to-SHA inventory, verify LFS/submodules/release assets separately. Check out the pinned revision for validation. Do not force-push, replace existing branches or publish anything.
3. Restore the database into a new isolated instance with the matching schema and migration history, verify integrity, foreign keys, account IDs, credits/entitlements, songs, rules, role assignments, and row counts/representative known records. Never replay migrations blindly. Use synthetic identities for behavioral testing.
4. Restore objects to separate isolated storage, preserve keys and metadata, reconcile database references in both directions, then verify bytes/hashes. Missing media or unexpected rows are a stop condition; never silently rewrite IDs, public links or balances.
5. Validate secret availability without exposing secret values or using real providers, point an isolated app at the restored test bindings and verify representative read/consistency checks; disable mail, payments, OAuth, scheduled jobs and external writes. Record validation and elapsed time. Only after explicit owner approval of a separate cutover plan can any production switch be considered; preserve original bindings and a known rollback pointer. Rollback needs its own rehearsal.

## Local rehearsal (automatic, fixture-only)

From repo root:

    python3 tools/recovery/rehearse.py

It creates a temporary synthetic Git repo (two branches and a tag), SQLite database (two users and two media rows) and two synthetic objects. It packages and checksums them, deletes the disposable sources, recovers a bare mirror, DB and files, validates exact references and content, and rejects a tampered object before creating a restore destination. All data is removed with the temporary directory. No arguments or cloud connection are needed; use standard Python 3 and Git.

Observed output on December 31, 2026:

    PASS repo: two branches, release tag, exact refs and git fsck
    PASS database: integrity, foreign keys, exact users and references
    PASS storage: two objects; keys, sizes, SHA-256 and DB references
    PASS corruption: restore rejected before creating destination
    PASS fixture-only rehearsal; no live data accessed

Open: actual D1 export/restore in a disposable staging instance, object metadata/version preservation tests, real Git LFS/release-asset restore, encrypted offsite manifest authentication, secure secret/key recovery, application-level staging smoke, measured RPO/RTO, separate device-local project backups. Owner authorization required before any cloud resource operation. No production recovery claim.
