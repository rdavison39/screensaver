# ScreenSaver Sprint 003 Build 003

Approved for implementation. Target version 2.0, Android versionCode 11. Build on the 1.9/10 baseline, which includes paginated, deduplicated and transactional Immich discovery. Replace recent-photo history with a persistent shuffle without replacement.

## Development rules

Follow root AGENTS.md and review Sprint 003 Builds 001 and 002. Preserve existing functionality, compatibility and unrelated worktree changes. Preserve the root .gitignore protection for the `api keys/` directory and keep credentials out of logs and reports. Changes to NASWatchdog, Immich, Pi services and NAS configuration are out of scope. This build authorizes no commits, pushes or physical television deployment.

## Approved functionality

| ID | Requirement |
| --- | --- |
| SHUF-001 | Shuffle across the entire eligible photo inventory without replacement. |
| SHUF-002 | Do not repeat an asset ID within a cycle. |
| SHUF-003 | Persist progress locally across process termination and TV restart. |
| SHUF-004 | Count both displayed photos in side-by-side mode. |
| SHUF-005 | Count only displayed photos. Retry failed loads later and prevent them from blocking other photos. |
| SHUF-006 | Randomly incorporate additions into the remaining inventory without resetting the cycle. |
| SHUF-007 | Remove ineligible photos following a successful inventory refresh. |
| SHUF-008 | Start a randomized cycle on exhaustion and avoid boundary repeats where possible. |
| SHUF-009 | Preserve fixed-order playback and follow repository ordering. |
| SHUF-010 | Keep preview independent of normal playback progress. |
| SHUF-011 | Select distinct primary and companion asset IDs. |
| SHUF-012 | Isolate progress by Immich server, account and source configuration. |

Use lightweight local persistence. Save changes promptly and atomically and handle empty, small and interrupted inventories. Preserve progress on ordinary refresh. Keep the schema extensible for future persistent inventory and native Immich face filtering. Prefer existing dependencies and keep the implementation focused.

Preserve album and API settings, discovery pagination and deduplication, background refresh, duration, rendering, side-by-side mode, preview, Android TV DreamService and Sony Bravia compatibility. Keep the existing settings and UI, with changes only if required to identify the approved version.

## Essential acceptance tests

1. **TEST-001** Run a complete simulated cycle of 100,000 unique IDs without a repeat, then verify automatic rollover.
2. **TEST-002** Display a subset, recreate playback and persistence, then check that previously displayed IDs do not repeat before exhaustion.
3. **TEST-003** Count both displayed side-by-side photos, keep failed loads eligible and prevent duplicates in the pair.
4. **TEST-004** Partially consume inventory and reconcile additions/removals. Prior eligible displays remain used, additions become eligible, removals cannot be selected and the cycle continues.

Run existing applicable regression tests and one Android TV emulator smoke test covering normal playback and preview. Report important unverified behavior. Extensive additional tests, benchmarks and physical-device tests are excluded.

## Supplied Immich research

The owner reports that Immich is running v3.4.2 and that the face detection and recognition queues are empty. Reported statistics are approximately 69,712 library photographs, 47,304 photographs containing faces, 131,767 detected faces (115,087 grouped and 16,680 ungrouped) and 8,013 person records.

The completed API research verified native face filtering against PostgreSQL with positive and negative examples, including photographs with ungrouped faces. An earlier benchmark while detection was running found 30,144 unique qualifying photographs, 31 requests, nine duplicate records, 26.88 MiB of metadata and 16.59 seconds of retrieval time. These figures are context for Build 004. They require no repeat research or new benchmark in this build.

## Scope and handoff

Native face filtering, new source UI, full persistent inventory, diagnostics screen/export, manual refresh controls, server changes, NASWatchdog changes and physical-TV deployment are deferred. Reuse existing code and tests and avoid unrelated refactoring or repeated API research.

Report the build/version, changed files, implementation, four test results, regression and emulator results, limitations, unverified behavior and Git status. Confirm credentials were protected and NASWatchdog was untouched. Stop after Build 003.
