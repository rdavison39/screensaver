# Sprint 003 Build 006 requirements and Phase A record

Phase A covers software integration, security, automated tests and release preparation for version 2.3.0, build 19. The baseline is main at 0338356, the commit referenced by SPRINT_003_BUILD_005-checkpoint. Sprint 003 remains open pending owner acceptance of Phase B.

## Acceptance by requirement

| ID | Phase A disposition |
| --- | --- |
| SEC-001 | Implemented. Explicit password transformation masks the actual stored value on opening. TV display pending. |
| SEC-002 | Implemented. Show and Hide use a normal focusable button. Leaving the activity masks the field again. The control changes view state only. TV interaction pending. |
| SEC-003 | Implemented. Editing and saving continue to use the field's actual value. TV editing, retention and connection testing pending. |
| SEC-004 | Corrected backup wiring, exception disclosure, authenticated redirects and stale connection/album UI responses. Reviewed scope hashing, database/cache names and diagnostic reporting. Host connection checks and device review have separate results. |
| SEC-005 | Verified by scope of the work. The ignored credential directory was not accessed or modified. Tests use synthetic values. |
| SEC-006 | Private existing preferences remain in place. Excluded from legacy backup, modern cloud backup and modern device transfer. Platform backup execution pending. |
| SEC-007 | Source identity and hashes remain compatible with BUILD_005. A replacement credential selects a new scope; old inventory, images and shuffle remain associated with their original identity. Key replacement is deferred to the owner. |
| IMG-001 | Investigated the decoder, current preview URL, original fallback, JPEG cache and layouts. The historical asset and Immich payload are unknown. |
| IMG-002 | Investigated with no application orientation defect established. Production orientation processing is unchanged. |
| IMG-003 | Added Android synthetic fixtures for portrait, landscape, untagged and normalized images, all EXIF orientation codes and a cache-style JPEG round trip. Runtime execution deferred. |
| IMG-004 | No representation change or cache invalidation is needed for this build. |
| IMG-005 | Unresolved. Use the capture and comparison procedure below. |
| INT-001 | Reviewed active inventory gating, atomic snapshots, page deduplication and eligibility after refresh. Host coverage and device checks are recorded separately. |
| INT-002 | Reviewed frame accounting, preview isolation, offline repeats and persisted rotation. No shuffle schema or identity change. Restart/upgrade acceptance pending. |
| INT-003 | Reviewed independent offline ordering and online fixed cursor. Device outage and recovery are pending. |
| INT-004 | Reviewed all three source scopes, independent timestamps and existing People filters including ungrouped detected faces. Populated TV verification pending. |
| INT-005 | Coordinated discovery workers with a process-wide mutex. Dream scheduling now uses the committed inventory timestamp so a newer manual snapshot can be recognized. Scheduled execution on TV remains pending. |
| INT-006 | Reviewed actual request results, bounded retry and retained inventory/shuffle. Authenticated setup checks use protected user, album or metadata endpoints and never use anonymous ping as proof of credentials. TV reconnection pending. |
| INT-007 | Corrected premature count-based eviction on failed writes and recalculation after eviction. Published cache limits, atomic publication and temporary byte accounting are preserved. Active playback and low-storage device checks pending. |
| INT-008 | Clear uses the existing confirmation and image-cache generation guard. Android storage isolation test execution pending. |
| INT-009 | Reviewed rendering, preview, interval, loading and lifecycle. Scoped preview shares the authenticated image client; on-device visual and navigation tests remain pending. |
| PERF-001 | Review and focused correction. Refresh requests are coordinated, and dream teardown cancels activity and clears rendered drawables. |
| PERF-002 | Reviewed network, inventory, decode, cache and report IO dispatch. Frame-sized composition and incremental shuffle writes remain in the render flow. TV responsiveness pending. |
| PERF-003 | Bounded prefetch and cache writer preserved. Hidden transition drawable and stopped dream drawables are released. Extended memory testing deferred. |
| PERF-004 | Existing timer/transition behavior reviewed. No interval or animation redesign. Sony Bravia cadence pending. |
| PERF-005 | Existing saved-inventory startup path preserved. Cold online/offline startup and timing are pending. |
| PERF-006 | Existing paginated inventory and indexed per-frame lookup preserved. A 100,000-record benchmark was deferred. |
| UI-001 | Remote focus order reviewed. Show/Hide is adjacent to the key field. Actual remote navigation deferred. |
| UI-002 | Existing controls and defaults preserved. |
| UI-003 | Counts and timestamps reviewed. Diagnostics explicitly label process counters and retained inventory on refresh failure. Device values pending. |
| UI-004 | Existing export destinations and debug ADB fallback preserved. The runbook includes retrieval commands. TV retrieval pending. |
| UI-005 | Connection and preview errors are sanitized. Cache write IO problems get a diagnostic entry. Existing offline/no-photos and export feedback preserved. |
| TEST-001 | Host tests cover rejected scopes, protected-endpoint fallback and sanitized exception/URL handling. Masking, retention and physical export are Phase B checks. |
| TEST-002 | Synthetic orientation test sources are included. No defect-specific test ran against the unknown historical asset. |
| TEST-003 | Host tests cover inventory, rotation, offline accounting, connection retry, cache and layout. SQLite and actual Android decode tests require instrumentation execution. |
| TEST-004 | See verification results below. |
| ROLLBACK-001 | Runbook covers the previous APK, signer, Android version restrictions, data compatibility and owner-approved recovery. |
| ROLLBACK-002 | Verified the checkpoint points to the baseline commit. Git refs have not been modified. |
| VER-001 | Build configured as 2.3.0 / 19. |
| VER-002 | Setup title, logs and diagnostic report use generated version constants. Installed indicators remain a Phase B check. |
| DOC-001 | This record contains scope, decisions, defect status and verification. |
| DOC-002 | Current architecture records the focused Build 006 changes. |
| DOC-003 | The Sony Bravia checklist contains TV-001 through TV-075 with actual results pending. |
| DOC-004 | The installation and recovery runbook contains owner commands and rollback constraints. |
| DOC-005 | Historical requirements and acceptance records were preserved. |
| DOC-006 | Phase A and Phase B are separately tracked. Owner acceptance remains pending. |

## Established defects and corrections

| Problem and cause | Correction and affected files | Verification and limitations |
| --- | --- | --- |
| Backup definitions were sample resources and were not wired to the manifest. Credential preferences were eligible for backup. | Wired backup resources and excluded the existing Immich preference file in the manifest and both rules. The preference contains other Immich settings as well. | Build resource validation and review. A same-device update preserves local XML. Device transfers exclude the entire file. |
| Raw exceptions could appear in connection and album feedback. A public endpoint could report a successful key test. The API and setup preview could follow redirects while holding a custom authentication header. | Use sanitized feedback and protected connection checks in ImmichApiClient. Disable authentication redirects there and in the shared Coil loader used by PlaybackImages and MainActivity. Keep setup responses scoped to the tested settings. | Host security checks use synthetic credentials. Servers that redirect require the direct configured endpoint. HTTPS protects transport; HTTP remains available for existing LAN setups. |
| Manual and scheduled refreshes could run concurrently. Completion after in-memory indexing could be treated as the saved timestamp. | Serialize discovery in ImmichRepository and use the actual committed timestamp from InventoryDatabase in MyDreamService. | Host refresh tests verify replacement and rejection of obsolete results. Scheduled TV verification is deferred. |
| At the count cap, a failed write could evict a valid photo. A deleted file could leave stale byte accounting during eviction. | Validate the temporary image before count eviction and recalculate bytes after eviction in PhotoCache. Report IO failures from PlaybackImages. | Host cache regression. Byte-pressure eviction may still occur during encoding to enforce the hard byte cap. |
| Hidden image views and stopped dreams could retain decoded drawables. | Release the previous drawable after transition completion and clear displayed state during teardown in MyDreamService. Dispose obsolete setup preview work in MainActivity. | Compiled and reviewed. Extended TV timing and memory checks are pending. |

Existing credentials remain unencrypted in Android app-private preferences. Rooted or debug-capable environments can access app data. The build excludes the preference file from future configured Android backup operations. Existing backup copies are managed by the owner and platform. Deliberately revealed keys remain visible until hidden or the settings activity loses foreground focus.

## Orientation investigation

Dream requests an Immich preview-sized derivative and falls back to an original for a missing or unusable preview. Setup preview requests an original. Coil decodes and scales each request. A cached JPEG is encoded from the decoded bitmap and subsequently decoded again. Companion composition takes the drawable dimensions and fits the rendered images into their slots. No second application EXIF transform was found. A derivative with incorrectly tagged or already rotated pixels remains a server-specific possibility. The reported asset was unavailable, so the cause and reproduction remain open.

If an anomaly occurs, record timestamp, source, single or companion slot, and the observed orientation. Keep a local reference photo of the screen if appropriate. Locate the same image privately in Immich using capture date, album and visible content, then record the asset ID privately. Compare the Immich preview, original and original EXIF metadata. Compare TV results online, from the cache if reproducible, and in setup preview. This can isolate a derivative, original decode, cache or layout issue without exporting private asset identifiers. Follow the standalone settings command in the installation runbook when opening setup.

## Verification results

- Baseline focused run executed 13 tests successfully before changes. The development-focused run executed 10 tests successfully.
- Final offline Gradle run freshly executed all 37 host tests. Passed 37, failed 0, skipped 0. The app and Android test Kotlin compilation and both packaging tasks executed. Of 75 actionable tasks, 15 executed and 60 were up to date. No compiler warnings appeared in the final run.
- App APK metadata reports version 2.3.0 and code 19. The app APK and instrumentation APK were generated. The Android suite, including the EXIF fixtures and SQLite storage tests, was compiled and packaged. Device execution was deferred.
- No emulator, extended benchmark or Sony Bravia acceptance ran. The physical workload is tracked as TV-001 through TV-075.

## Owner handoff

Use the [Sony Bravia acceptance checklist](../testing/SPRINT_003_BUILD_006_ACCEPTANCE.md) and [installation and rollback runbook](../deployment/SONY_BRAVIA_INSTALLATION.md). The app APK output is app/build/outputs/apk/debug/app-debug.apk. No emulator launch, connected tests, deployment, credential regeneration, commit, tag or push was performed.
