# Sprint 003 Build 005 — Persistent Photo Cache, Offline Playback and Diagnostics

The approved baseline is 2.1.1 (17), checkpoint `SPRINT_003_BUILD_004A-checkpoint`. This build targets 2.2.0 (18). The application ID, configuration keys and inventory source identity remain compatible.

## Approved scope and acceptance

| Criterion | Implementation and verification status |
| --- | --- |
| CACHE-001 | Application-private disk storage. Host recreation test covers persisted files. Process termination, TV restart and an installed upgrade require device acceptance. |
| CACHE-002 | 100 entries and 250,000,000 bytes globally. Pending data counts toward the byte budget. Host tests cover both limits. Low-storage behavior requires device acceptance. |
| CACHE-003 | Immich preview-sized images are preferred. Coil applies the existing bounds and orientation handling. Its decoded playback bitmap is encoded as JPEG in the background. Original-image fallback is limited to a missing or unsupported preview. Device image-quality and orientation comparison pending. |
| CACHE-004 | Existing upcoming-photo prefetch and foreground loads both feed one bounded writer. A valid local file is read first. Population is progressive during playback. Device population and timing pending. |
| CACHE-005 | Writes use one temporary file, a JPEG envelope check, a file sync and a same-directory rename. Coil decodes files before use. Host tests cover aborted writes and restart cleanup. |
| CACHE-006 | Access-ordered eviction protects leased files and current, incoming and prefetched assets known when a write is queued. Host tests cover eviction and protection. |
| CACHE-007 | File keys use the existing credential-derived source hash, a supported asset ID and the `playback-v1` representation namespace. Modes have separate cache keys. Host tests cover scope separation. |
| CACHE-008 | Playback checks membership in the current source inventory. A complete replacement invalidates removed photos in active and incoming frames. The previous saved inventory remains available after a failed refresh. Host tests cover picker/source and refresh ticket behavior. Device switches and mid-play refresh pending. |
| CACHE-009 | Startup indexes published JPEG files, removes unexpected or incomplete entries and reapplies limits. A missing or invalid entry is dropped on access. Decoder failures invalidate the file before alternatives are tried. Host tests cover filesystem reconciliation. |
| OFFLINE-001 | Playback tries eligible local images and retains the displayed frame while looking for another. Configured sources retain the existing text state when there is no playable photo. Device outage pending. |
| OFFLINE-002 | Saved inventory and cache are loaded on IO before discovery must succeed. Empty and unavailable sources have distinct messages. Cold offline device start pending. |
| OFFLINE-003 | Offline shuffle prefers unused eligible files. The rendering callback records successful draws. Host tests cover selection and accounting. Device frame and companion verification pending. |
| OFFLINE-004 | Session-local repeat order allows the eligible subset to cycle and avoids the current frame where possible. Offline repeats never roll the full shuffle cycle or add used rows. Host tests cover repeat and recovery accounting. |
| OFFLINE-005 | Fixed-order offline selection follows inventory order from the online cursor. Offline selections leave the online cursor unchanged. Fixed-order live outage and recovery pending. |
| OFFLINE-006 | Offline companions use distinct eligible files. The single-image frame stays visible if a suitable companion is unavailable. Device layout pending. |
| RECOVERY-001 | Diagnostics show unknown, connected, recovering, unavailable and offline playback based on application requests. TV runtime pending. |
| RECOVERY-002 | Shared dream retry state delays attempts by 5, 10, 20, 40 and up to 60 seconds. Authentication and configuration errors use five minutes. Host policy tests cover the delay and reset. |
| RECOVERY-003 | Success clears backoff and resumes ordinary selection, writes and due refreshes. Host tests cover policy reset and resumption of shuffle selection. End-to-end reconnect pending. |
| RECOVERY-004 | Inventory replacement remains transactional. Existing host refresh tests cover retention. The Android test also simulates an interrupted database write. Its execution is deferred. |
| RECOVERY-005 | Saved timestamps and configured intervals determine the next refresh. The dream also reloads a manually saved inventory for its current source. Host tests cover freshness and source tickets. Scheduled refresh and independent timestamps pending. |
| DIAG-001 | Settings shows the eligible count next to the source and distinguishes unknown, loading, zero and nonzero. Labels are covered on the host. Device display pending. |
| DIAG-002 | Diagnostics reports total files, those eligible for the active source, bytes, limits, population status and hit/miss counts. Actual Android counts are covered by the deferred storage test. |
| DIAG-003 | Diagnostics reports request state, last contact, saved inventory timestamp, interval, recent failure and offline use. TV behavior pending. |
| DIAG-004 | Diagnostics reports the persisted shuffle cycle, eligible/used/remaining counts and offline repeats. Existing progress is retained by the additive migration. Android storage test execution pending. |
| DIAG-005 | Manual refresh reports activity, completion including zero photos, or failure with the retained inventory count where available. Device feedback pending. |
| DIAG-006 | Sanitized text report supports the system document picker, a Downloads fallback on Android 10+, and private debug ADB retrieval. Runtime export and Android credential-exclusion test pending. |
| DIAG-007 | A confirmation dialog explains the offline impact. Clearing targets only image files, invalidates pending writes, and permits later replenishment. Host test covers the generation guard. Inventory and shuffle storage are checked by the deferred Android test. |
| DIAG-008 | Diagnostics and cache controls use standard TV-focusable views and buttons. Remote navigation pending. |
| SEC-001 | Tests and documentation use synthetic configurations and placeholders. |
| SEC-002 | The private API key directory and existing ignore rules are untouched. |
| SEC-003 | New cached photos are stored under Android's no-backup directory. |
| SEC-004 | The report uses allowlisted state descriptions and excludes request details, raw exceptions and identity keys. Android report-content execution pending. |
| SEC-005 | Inventory, image cache and shuffle use the same existing server/account/source identity. Host tests cover cache/source filtering. Device switching pending. |
| SEC-006 | Immich server settings and permissions were untouched. Credential masking and regeneration remain deferred. |
| PERF-001 | Downloads and decoding use Coil's background pipeline. Cache IO, inventory reads and the initial shuffle load run off the UI thread. Device timing pending. |
| PERF-002 | The decoded prefetch remains bounded to three items, with one queued and one active cache write. The disk cache is decoded on demand. Device memory measurement pending. |
| PERF-003 | Dream teardown cancels the single prefetch and writer, current loads, refresh and recovery work. A queued write is discarded on cache clear. Device lifecycle pending. |
| PERF-004 | Existing transitions, motion and display intervals remain in place. Cache writes run separately from display. Runtime timing pending. |
| PERF-005 | Per-frame offline selection walks the bounded cache and uses indexed inventory membership. Resuming online after offline shuffle filters the existing shuffle queue once. |
| PERF-006 | Failed writes leave the decoded online result available to display. Failed cache reads fall through to other eligible candidates. Device low-storage testing pending. |
| PERF-007 | The saved inventory remains the startup path. Device startup timing pending. |
| PERF-008 | The existing paged inventory supports large inventories. Runtime verification with 100,000 records is deferred. |
| VER-001 | Version 2.2.0, code 18, is set in the app build configuration. |
| VER-002 | The settings label and startup version indicators use generated build values. On-device display pending. |
| DOC-001 | This build record documents the approved scope and verification status. |
| DOC-002 | The current architecture records cache, playback, recovery and diagnostics behavior. |
| DOC-003 | The architecture records the private cache format, limits and rotation schema migration. |
| DOC-004 | This record contains diagnostic export and ADB retrieval commands. |
| DOC-005 | BUILD_004 and BUILD_004A records are preserved. |
| Existing functionality | Existing Immich discovery, settings, source modes, Dream integration, transitions and layouts remain in place. Preview is separate from dream rotation. Compatibility beyond host tests remains subject to device acceptance. |

Live diagnostics and counters are scoped to the current app process. Inventory timestamps and shuffle counts survive restart. On older TVs without a system document picker, private ADB export requires a debuggable build. The disk cache grows as playback advances and retains a bounded recent subset. A damaged file with a valid JPEG envelope is removed when Coil rejects its decode.

## Verification performed

- The pre-change Gradle attempt stopped before running tests because the sandbox blocked the wrapper download. BUILD_004A's historical results remain in its own record.
- The BUILD_005 host suite passed all 32 tests. Following the offline companion accounting update, all 17 focused cache, offline, shuffle and inventory refresh tests passed.
- Android test sources compiled. Instrumentation, APK packaging, emulator smoke testing and all physical-device tests were deferred.
- `git diff --check` passed. No commit, tag, push or deployment was performed.

## Owner verification

Compile and run host tests from the repository root.

```powershell
Clear-Host
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
```

After a device is explicitly approved for test APK installation, target that device's serial. This command installs the app and test APK on the selected device.

```powershell
Clear-Host
$env:ANDROID_SERIAL = '<approved-device-serial>'
.\gradlew.bat :app:connectedDebugAndroidTest
```

Open the setup activity on the selected device.

```powershell
Clear-Host
adb -s '<device-serial>' shell am start -n ca.thedavisons.screensaver/.MainActivity
```

Select **Export diagnostics**. Choose a destination when the document picker is available. If the app reports a Downloads filename, substitute that filename below.

```powershell
Clear-Host
adb -s '<device-serial>' pull '/sdcard/Download/<reported-filename>' .
```

For a debug build, the private report is available even if the picker was cancelled or unavailable.

```powershell
Clear-Host
adb -s '<device-serial>' shell run-as ca.thedavisons.screensaver cat no_backup/screensaver-diagnostics.txt
```

## Deferred Sony Bravia acceptance

- Start with a populated cache and measure initial cache population and extended online playback.
- Disconnect Immich, check extended offline playback and companion rendering, reconnect and verify automatic recovery and shuffle accounting.
- Restart the TV while offline and verify persistent cache survival and startup from eligible saved photos.
- Verify scheduled refresh during playback, distinct source timestamps and the retained-inventory message after a failed manual refresh.
- Confirm cache clearing and replenishment. Check storage, memory and playback timing, including a large inventory.
- Verify directional remote navigation, export and retrieval, transition options, and companion photo behavior. Run the Android storage and compatibility tests on an approved test target.
