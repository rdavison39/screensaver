# BUILD_004A — 2.1.1 (17)

Restore persisted inventory and timestamp per existing source scope; skip network discovery while fresh, refresh stale snapshots in background, preserve snapshot on failure. Explicit manual refresh remains forced. Show progress and success/failure feedback, including retained count when verified. Resolve mixed SQL bind array warning. Preserve shuffle, settings, rendering and existing database schema.

Acceptance pending: compile/unit tests; fresh restart and source switching show inventory_restored and refresh_skipped; 5-minute scheduled refresh; forced refresh failure retains inventory and shows feedback; recovery. Physical TV and API key masking deferred.

## Acceptance Testing Checkpoint - November 30, 2026

Version: 2.1.1 (build 17)

Verified:
- Successful compilation and unit tests.
- Previous Kotlin compiler warning eliminated.
- People inventory: 47,304 photographs.
- All Photographs inventory: 69,712 photographs (BUILD_004).
- Persistent inventory restored in approximately 0.46 seconds.
- Unnecessary refresh skipped when cached inventory is fresh.
- Shuffle progress preserved across application upgrade.
- Normal five-second playback interval observed.

Deferred:
- Scheduled background refresh.
- Independent refresh timestamps across source modes.
- Failed refresh notification and inventory retention.
- Extended playback and memory testing.
- Physical Sony Bravia acceptance.
- API key masking and credential regeneration during final cleanup.
- Investigation of incorrectly oriented photographs.

Emulator testing was curtailed because prolonged operation
significantly degraded Windows laptop performance and exhibited
intermittent graphics instability.

This checkpoint records successful implementation and partial
runtime acceptance, not final production acceptance.
