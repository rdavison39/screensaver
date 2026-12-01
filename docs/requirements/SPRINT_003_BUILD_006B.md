# Sprint 003 Build 006B — Android TV branding and diagnostics

The starting application was 2.3.0, build 19. HEAD and SPRINT_003_BUILD_006A-checkpoint both resolved to f008f44. The approved source artwork was present as owner-supplied untracked files. This software-only build targets 2.3.1, build 20.

| Requirement | Implementation and acceptance |
| --- | --- |
| UI-001 | Copy the approved 320 × 180 banner byte-for-byte to drawable-xhdpi/screensaver_banner.png. Application and MainActivity reference it. APK verification is recorded below. The Sony tile appearance and launcher refresh remain physical checks. |
| UI-002 | Generate legacy and round launcher PNGs in mipmap-mdpi through mipmap-xxxhdpi (48–192 px), plus adaptive definitions in mipmap-anydpi-v26. Center the approved artwork in a 60 dp square inside the 108 dp adaptive foreground and use a matching navy background. Remove the white connected corner pixels from generated derivatives only. Round legacy icons use a slightly inset drawing on a circular navy field. The optional themed icon uses a TV silhouette. Retain both originals under artwork/BUILD_006B for the next approved checkpoint. |
| UI-003 | Application, MainActivity and MyDreamService use the shared Ron's ScreenSaver label. Setup uses it in the version heading. The package, component names, service permission and launcher categories are unchanged. |
| DIAG-001 | Persist authenticated network successes separately from inventory refresh and current reachability. Network photos, authenticated setup operations and valid protected inventory responses qualify. Cache hits, failures and anonymous reachability probes leave the persisted timestamp alone. Application-restart behavior on Sony remains pending. |
| Compatibility | Existing settings and credential masking, inventory/cache formats, shuffle data, playback options, refresh and service registration carry forward. No schema migration or cache invalidation. Actual data preservation on upgrade is pending. |
| Version | Gradle and generated display identifiers use 2.3.1, code 20. The diagnostics header is ScreenSaver 2.3.1 (build 20). |
| Television shutdown | Investigation recorded below. The app has no new power intervention. |

## Approved artwork

- artwork/BUILD_006B/screensaver_banner.png (320 × 180)
- artwork/BUILD_006B/screensaver_icon.png (512 × 512)
- app/src/main/res/drawable-xhdpi/screensaver_banner.png
- app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher{,_round}.png
- app/src/main/res/mipmap-anydpi-v26/ic_launcher{,_round}.xml
- app/src/main/res/drawable-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/screensaver_icon_foreground.png
- app/src/main/res/drawable/screensaver_icon_monochrome.xml

The TV artwork uses xhdpi, equivalent to a 160 × 90 dp launcher banner. Both existing launcher intent categories remain registered. Source PNGs are unchanged.

## Diagnostic investigation

BUILD_006 marked successful network photo loads in the active process, including primary, companion and prefetch work. The timestamp lived in process-local PlaybackDiagnostics state. After restart the report fell back to the persisted inventory timestamp, so the two displayed dates could match even after later authenticated image requests. Cache-heavy playback can also leave the latest network time legitimately unchanged. The screenshot alone cannot distinguish these cases. Unknown after a restart is an appropriate live connection state until a new result establishes reachability.

BUILD_006B stores only an epoch timestamp under the existing opaque source hash in the app-private, backup-excluded server_contact_history preferences. Successful Coil NETWORK results count for playback and setup preview. Private disk and decoded-memory hits do not count. The existing authenticated setup operations and protected inventory responses also contribute. Inventory discovery writes once per operation using its latest successful protected response, even when a later request prevents inventory publication. Only a fully committed snapshot advances the inventory refresh timestamp. The old saved-inventory timestamp is shown as historical contact until a new contact is recorded. It does not set live connectivity. Preferences apply asynchronously from an IO dispatcher. Abrupt termination before a queued write reaches storage can lose the last update.

## Owner-reported BUILD_006 physical evidence

The owner upgraded BRAVIA_4K_UR2, Android 10 (SDK 29), from 1.8 build 9 to 2.3.0 build 19. The original APK was preserved in Downloads/ScreenSaver-Bravia-v1.8-Backup. Approximately 1.3 GB was available after cleanup and initial operation. Authentication succeeded after correcting key entry. The People inventory was 47,304, consistent with earlier observations. The owner verified activation and approved transitions, proportions, variety and side-by-side appearance.

The configured interval was 10 seconds and measured steady-state intervals were about 10.004 seconds. Logs recorded 121 prefetch hits and zero misses during roughly 50 minutes with PID 5814. PSS samples were 188.5 MiB initially, 287.7 MiB intermediate, 228.9 MiB at 12:16 PM and 236.1 MiB at 12:47 PM. Memory was reclaimed within the same process. Longer-term behavior remains unmeasured.

After application restart, diagnostics showed 47,304 eligible photographs, 100 cached (all eligible), 34,976,460 of 250,000,000 cache bytes, shuffle cycle 1 with 362 displayed and 46,942 remaining, and a 60-minute refresh interval. The last successful inventory refresh was December 1, 2026 at 11:55:33 AM. This verifies observed persistence of the inventory, populated cache and nonzero shuffle progress. Exact shuffle continuity, byte-cap saturation, scheduled refresh, offline playback, automatic recovery and TV reboot remain pending.

## Sony automatic shutdown

Android reported sleep_timeout=-1, screen_off_timeout=300000, attentive_timeout=-1 and mLastSleepReason=timeout. The owner identified Sony's 15-minute no-signal shutdown option as a possible cause. These observations do not establish which timeout caused the event. During separate owner testing, record the active input and timing and compare behavior with the Sony setting under owner control. No wake locks, screen-on flags or power configuration changes were added.

## Verification

- Baseline targeted host run passed 21 tests before the changes.
- Final targeted host run freshly executed 38 tests. Passed 38, failed 0, skipped 0. The suites covered album discovery (12), metadata discovery (1), connection security (2), refresh (4), offline playback (6), photo cache (5), layout (2), server contact policy and identity (2), and shuffle rotation (4).
- Android storage and failed-connection timestamp tests were compiled. Their execution, including an actual platform process restart, remains pending.
- AAPT2 and APK inspection verified the shared label, both launcher categories, MainActivity's resolved banner, DreamService identity and binding permission, and 2.3.1 / 20. The packaged xhdpi banner measures 320 × 180. The source and project banner hashes match. All 15 packaged launcher and foreground PNGs matched their expected dimensions and had transparent corner pixels. Adaptive, round, legacy and monochrome resources were present.
- Debug APK: app/build/outputs/apk/debug/app-debug.apk, 21,106,717 bytes, packaged December 1, 2026 at 1:16:49 PM EST. No compiler warnings appeared in the build output.
- No emulator, instrumentation runtime, TV installation, Git commit, tag or push. The supplied originals and generated artwork remain in the working tree for the next approved checkpoint.

## Upgrade and rollback

Use the [installation runbook](../deployment/SONY_BRAVIA_INSTALLATION.md) and [acceptance record](../testing/SPRINT_003_BUILD_006_ACCEPTANCE.md). Preserve the same signer, the previous APK and application data. Build 20 adds optional contact preferences with no schema revision. An older build ignores those preferences, but Android may reject a lower version code. The historical 1.8 APK is a separate fallback artifact and does not establish compatibility of newer saved data. Any installation or rollback requires owner approval.

## Closeout release audit — December 1, 2026

Owner-generated SHA-256 for the recorded 21,106,717-byte APK: `F848D5A5AE26852BFFFB2E45B4582C73560B8041CBA0E2CA5DC8F725A71842C8`. The APK itself was not supplied for independent verification. Software complete; physical build 20 checks and Git publication remain pending at this audit. See [handover](../../FOR-NEXT-SPRINT.md).
