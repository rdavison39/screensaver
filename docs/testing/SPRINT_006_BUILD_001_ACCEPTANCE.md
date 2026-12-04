# Sprint 006 BUILD_001 acceptance record

Candidate version 2.6.0-dev1, code 28. Approved base 6ca3914871481ff4307e3c6617bf9e151220a439. Production acceptance remains with Sprint 5, and physical acceptance of Sprint 6 is scheduled for BUILD_003.

| Requirement | Candidate implementation and verification route |
| --- | --- |
| SR-001, SR-007 | MainActivity rotation mode, three presets, advanced bounded adjustments and defaults. Existing shuffle preference determines legacy mode when Smart Rotation is absent. Physical remote focus and settings restoration are pending. |
| SR-002, SR-003, SR-012 | SmartEvents and SmartEnrichment. Adaptive time/GPS boundaries, conservative untrusted dates, parent overlap and independent duplicate IDs. Cursor guard, account/source scope, hourly delta and weekly full reconciliation. UTC and grouping unit checks plus representative host fixture. Authenticated live Smart refresh remains pending. |
| SR-004, SR-005, SR-006 | SmartRotation weighted parent service, overdue guard, bounded duplicate preference, child debt and least-recent selection. Anonymous People replay compares Kotlin with the Investigation 003 hybrid across five seeds and four checkpoints. |
| SR-008, SR-009 | Independent recent duplicate ledger and hard same-known-duplicate pair rule. Distinct parents preferred, with single-photo fallback when the companion is unsafe. Unit test and replay cover both constraints. |
| SR-010 | Dedicated source-keyed SQLite sidecar, latest exposure per asset, aggregate counters and recent 512 successful slots. Engine restores ages and duplicate history without migrating existing history. Android fixture tests a reopened database and isolated source keys. |
| SR-011, SR-014 | Offline chooses only from the cached/inventory intersection. Smart selection is opt-in; fixed order and standard shuffle retain their paths. Existing playback-cache limits remain 100 photos and 250,000,000 bytes. Replay covers sparse and offline selection; physical playback regression is deferred. |
| SR-013 | Diagnostics report actual display exposure and refresh evidence. The anonymous bounded host replay writes separate simulation results. |
| SR-015, SR-017 | Rendering, navigation, pause, email and service boundaries stay in existing flows. Smart accounting hooks run after successful visibility and never on back/forward history. SQLite and metadata work run off the main looper. Android TV cadence, integration and memory remain acceptance gates. |
| SR-016, SR-018 | Supported read-only Immich search operations. No Pi deployment or new permanent service. |

## Data and rollback

Smart Rotation is stored as a new preference flag plus optional constraint settings. The previous shuffle boolean remains readable by older app versions. Smart accounting uses a new version-1 SQLite sidecar. Existing inventory, shuffle, picture cache and history schema versions are untouched. The metadata/event replacement is atomic per source. A failed enrichment leaves the previous complete state available. Missing metadata is represented by singleton groups. Reinstalling an older APK would still require normal Android signing/version and separately authorized deployment procedures.

## Operating limits

The first Smart metadata enrichment can read all eligible source metadata in bounds of 300 pages of 500 records, with no people payload. Later reads use the supported updated-at filter with a five-minute overlap and hourly gating. A weekly sweep reconciles metadata changes that may lack reliable revision signaling. A source with unavailable Smart metadata continues to play. The source ID, exposure and event records stay local. Backups exclude the sidecar and its journal companions. A single latest-exposure record per previously shown asset is retained for fairness; the time-ordered duplicate window is bounded to 512 successful displays.

## Next-build handover

Review the BUILD_001 report and its actual replay/test results before approving BUILD_002. Keep blind blur holdout data separate. Quality filtering is not part of this candidate. Final integrated release, physical Bravia acceptance and stable resource measurements belong to BUILD_003.
