# Current ScreenSaver architecture

**Reading guide:** Current software baseline is BUILD_006B (2.3.1 / 20). The baseline and earlier sections below are historical snapshots, not a complete description of current behavior. Later build sections and their requirements supersede conflicting earlier descriptions (including fallback photos, volatile inventory, rotation history and diagnostics). See [handover](../../FOR-NEXT-SPRINT.md).

## Sprint 3 Build 002

Build 002 sets version 1.9, code 10, with the same app ID and preference keys. The baseline below describes Build 001.

- `AlbumDiscovery` selects a metadata contract per album. It reads a legacy embedded asset array once, or pages Immich v3 metadata search per selected album. It checks continuation, page fingerprints and advertised counts, applies the same image filter, and deduplicates by asset ID. `ImmichApiClient` owns cancellable HTTP. `ImmichRepository` runs discovery on IO and preserves the optional repository shuffle before returning URLs.
- The dream's main looper owns `DiscoveryRefresh`. A ticket authorizes one in-flight refresh for the current source. Finished results publish atomically, failures keep the active same-source list, and configuration changes cancel work and invalidate stale images. Timed discovery retries back off to five minutes. The same picker and Coil rendering pipeline consume the resulting list.
- `ScreenSaverDiscovery` logs credential-safe startup, server capability, per-album and refresh summaries. See [Build 002 results](../investigations/SPRINT_003_BUILD_002_RESULTS.md) for supported contracts, verification and ADB commands.

## Baseline

Reviewed 2026-11-26 on `main`, tracking local ref `origin/main`. HEAD was `6ae373eb22468baafaa33586fc4b009d27941812` (`latest changes`, 2026-06-05). Initial Git status was clean and reported no divergence against the local tracking ref. The actual TV build and server version were unavailable for verification.

| Area | Implementation |
| --- | --- |
| App | Version 1.8, code 9, package `ca.thedavisons.screensaver`. Kotlin and Android XML with a single `:app` module. |
| Toolchain | Gradle wrapper 9.4.1, AGP 9.2.0, Kotlin Compose plugin declared at 2.2.10, Gradle daemon JDK 21, Java source/target 11. |
| Android | Compile SDK 36.1, target SDK 36, minimum SDK 24. Release minification disabled. |
| UI | Native programmatic Android Views on AppCompat 1.7.1 and Material 1.13.0. Compose is enabled with BOM 2026.02.01 and Activity Compose 1.8.0. The entry points use Views. Core KTX 1.10.1 and Lifecycle Runtime KTX 2.6.1. |
| Network and image | OkHttp 4.12.0, Android coroutines 1.8.1, Coil 2.6.0, Android JSON parsing. |
| Testing | JUnit 4.13.2, AndroidX Test JUnit 1.1.5, Espresso 3.5.1 and Compose test dependencies. One arithmetic smoke test and one package identity assertion. |

References: [app build](../../app/build.gradle.kts), [version catalog](../../gradle/libs.versions.toml), [wrapper](../../gradle/wrapper/gradle-wrapper.properties), [daemon toolchain](../../gradle/gradle-daemon-jvm.properties).

## Repository map

- Root Gradle settings/build/properties, wrapper scripts, `gradle/` catalog and toolchain, `.idea/` IDE metadata, and `AI commandments` development notes.
- `app/src/main/` manifest, Kotlin sources under `java/ca/thedavisons/screensaver/`, and Android resources under `res/` including three bundled fallback photos, launcher art, values and service/security XML.
- `app/src/test/` host tests and `app/src/androidTest/` instrumentation tests. `app/` also contains build configuration and ProGuard rules.
- `docs/immich/` contains system requirements and a migration plan. `app/src/main/java/requirements.txt` is the earlier Google Photos brief. The package-level `readme.txt` describes emulator and device installation.

## Entry points and components

| Component | Responsibility |
| --- | --- |
| [Manifest](../../app/src/main/AndroidManifest.xml#L14) | Registers a regular and Leanback launcher activity and an Android `DreamService` guarded by `BIND_DREAM_SERVICE`. Requests internet access and enables cleartext traffic. |
| [MainActivity](../../app/src/main/java/ca/thedavisons/screensaver/MainActivity.kt#L45) | Launcher and setup surface. Loads saved status on creation, restores focus on TV resume, accepts Immich configuration, tests connectivity, lists albums and persists selection/timing/transition options. Single-photo preview at lines 612–647. It exposes no continuous standalone slideshow. |
| [MyDreamService](../../app/src/main/java/ca/thedavisons/screensaver/MyDreamService.kt#L30) | Native screensaver. Android binds the configured dream. On window attachment it creates two fullscreen image views and a fallback banner, starts IO discovery and starts the main Handler immediately. Timed ticks select images, load through Coil and animate. On dream stop it removes scheduled ticks and cancels its IO scope. The class has no custom dream-start, detach or destroy cleanup. |
| [ImmichRepository](../../app/src/main/java/ca/thedavisons/screensaver/immich/ImmichRepository.kt#L60) | Reads preferences, delegates HTTP, collects eligible original URLs and deduplicates. |
| [ImmichApiClient](../../app/src/main/java/ca/thedavisons/screensaver/immich/ImmichApiClient.kt#L27) | Calls Immich on IO, constructs authenticated GET requests, parses album and asset models. Connection/listing can try the server origin as well as the configured base. Asset discovery uses the saved base directly. |
| [ImmichSettingsStore](../../app/src/main/java/ca/thedavisons/screensaver/immich/ImmichSettingsStore.kt#L17) | App-private SharedPreferences for server URL, API key, selected album IDs, shuffle, interval and enabled transitions. Defaults to shuffle on, ten seconds and all transitions. Interval constrained to 2–120 seconds. Includes legacy single-transition preference reading. No stored index or rotation history. |
| [ImmichModels](../../app/src/main/java/ca/thedavisons/screensaver/immich/ImmichModels.kt#L3) | Auth, album, asset, page, transition and slideshow setting types. |

## External systems and flow

Setup lists albums accessible to the configured Immich key, then stores checked album IDs. Preview and dream each use the selected-album repository path. Immich sends asset metadata and serves original images. The proposed NAS and backend host in the Immich requirements sit behind Immich. This Android module has no direct NAS, Google Photos or device photo browsing integration. Bundled drawables cover unavailable remote content. Coil maintains normal loader caches and the dream holds a volatile list of URL metadata. See the [investigation](../investigations/SPRINT_003_PHOTO_REPETITION.md) for the exact discovery limit, selection policy and refresh/lifecycle behavior.

## Build, test and run

- Open the project in Android Studio with JDK 21 and provisioned Android SDK 36.1. Run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest` on Windows or use the IDE Gradle tasks. The expected debug APK is `app/build/outputs/apk/debug/app-debug.apk`.
- Select an Android TV AVD in Android Studio and run the app to install and open setup. Select this screensaver in the emulator's system screen saver settings, then use **Start now**. Use an emulator-only device set or target its serial explicitly for `:app:connectedDebugAndroidTest`.
- The historical readme uses ADB over the LAN and Android Studio target selection for the physical TV. Physical installation and device testing require explicit authorization. Device access and test execution limits are recorded in the investigation.
- Existing diagnostics include setup status, selected album count, reported album asset counts, preview pool count, a fallback banner, and `MyDreamService` Logcat messages for ticks, fallback and lifecycle. There is no report export or persistent metrics store.

## Repository instruction and documentation reconciliation

No applicable `AGENTS.md` was found. `AI commandments` asks for complete code and prior approval for removals/UI changes. It also contains historical emulator status and advice to avoid editing manifest, dream wiring and emulator configuration. These rules align with Build 001. The historical ADB instructions describe a procedure and are subordinate to the current physical deployment approval rule.

The historical Google Photos brief conflicts with the current Immich-only source decision documented in `docs/immich/requirements.md` and Git commit `2726e28`. The Immich requirements and migration plan describe planned Room metadata, configurable rolling cache, offline playback, prefetch and paging. Those are gaps between plans and implementation. The current app uses private preferences, loader defaults and a one-page discovery path. Prior working-device status is historical evidence. Existing documents remain useful as dated records.

## BUILD_004
Automatic sources use Immich v3 metadata cursor search. Inventory snapshots use a separate SQLite database keyed by the existing credential-derived source hash, with atomic replacement. Album shuffle scope remains unchanged. Manual refresh uses setup preview.

## Sprint 003 Build 005

Build 005 is version 2.2.0, code 18. Inventory discovery still publishes complete, source-specific SQLite snapshots to `photo_inventory.db`. A saved snapshot loads on IO, including its timestamp. The dream uses the current snapshot as the eligibility gate for both downloaded and cached photographs. Source changes cancel current work and clear the display before new-source playback. A newer manual refresh is reloaded from storage for that source.

`PlaybackImages` uses Coil to load the preferred Immich preview representation at playback dimensions and falls back to an original when the preview is missing or unusable. The loader disables HTTP redirects and its built-in disk and memory caches for dream image requests. Local JPEGs are already oriented by Coil when encoded. The existing three-image decoded prefetch uses the same path, with one prefetch request active at a time. Foreground decoding produces the drawable before a single bounded IO writer tries to store it. The writer discards work on clear or dream teardown.

`PhotoCache` stores JPEGs under `no_backup/playback-v1`. The directory name identifies the representation, and each filename contains a length-framed SHA-256 source identity plus an asset identifier. The identity matches the existing inventory and shuffle scope, incorporating server, credential and selected source. The app never uses filenames as proof of eligibility. The file index is reconstructed from the directory on startup. The writer uses a bounded `pending.tmp` and publishes with a same-directory rename. The global limits are 100 files and 250,000,000 bytes. Least-recently accessed files are evicted first, with protection for decode leases and current or upcoming assets supplied by playback. Invalid filenames, interrupted writes and malformed JPEG envelopes are discarded during reconciliation. A decoder failure also invalidates its cached file.

When server requests fail, the dream selects from the cached intersection with the active inventory. Shuffle gives unused eligible assets priority while keeping a separate session-local repeat order. Only draws count toward the full shuffle cycle. Fixed-order offline playback leaves the online cursor at its interrupted position. On reconnect, shuffle removes offline-consumed assets from the remaining online queue without changing its order. `photo_rotation.db` moves from schema 1 to 2 with an additive `cycles` table. Existing used and last-frame records are preserved, and the first recorded cycle starts at 1 for migrated sources.

Connection retry uses monotonic time and one scheduled recovery callback per dream. A server ping or authenticated image request provides a recovery signal, depending on whether a photo is available and a failure is known. Authentication/configuration failures have a longer retry interval. A due inventory refresh runs in the background based on the saved timestamp. Settings reports source-scoped runtime metrics alongside persisted inventory and shuffle data. The exported text contains only counts, timings, device/app versions and sanitized status descriptions. See the [Build 005 record](../requirements/SPRINT_003_BUILD_005.md) for acceptance status and retrieval commands.

## Sprint 003 Build 006 Phase A

Version 2.3.0, code 19, retains the BUILD_005 storage formats and source identity. Setup uses an editable password-transformed field with a nonpersistent show/hide control that resets on pause. Android backup and transfer rules exclude the existing private Immich preferences. No credential data is rewritten on upgrade. Authenticated API and image clients reject redirects; setup validates using protected endpoints and presents sanitized failures.

Manual and background discovery share a mutex. The dream schedules and compares refreshes by the timestamp committed with the inventory, preserving current-scope eligibility and existing offline and shuffle behavior. Cache publication still bounds bytes during encoding and now delays count eviction until validation. Playback releases hidden and stopped drawables. Reports label process-local counters and identify retained inventory after refresh failure.

Orientation investigation found no reproducible application defect. Preview, original fallback, Coil decode, normalized cache encoding and drawable-based rendering retain their established behavior. Synthetic EXIF coverage is supplied for later Android execution. See the [Build 006 requirements](../requirements/SPRINT_003_BUILD_006.md) for findings and the Phase B handoff.

## Sprint 003 Build 006B

Version 2.3.1, code 20, shares Ron's ScreenSaver across application, launcher activity and dream labels. MainActivity declares the approved xhdpi banner alongside its existing intent categories. Legacy, round and adaptive launcher resources use the approved artwork derivatives.

ServerContactHistory stores the last authenticated contact using the same server, credential and source hash as inventory and shuffle. Only network images and successful protected requests contribute. A complete inventory database commit remains the only update to refresh time. Live reachability stays process-local, and restored timestamps do not establish a connection. The asynchronous history preferences are excluded from backup and transfer. Existing inventory, cache, settings, shuffle and dream formats are unchanged.

## Sprint 004 BUILD_001C

Accepted application version: 2.4.3 / 24.

The picture-frame prototype separates the stationary frame
and background from animated foreground photographs.

Production components:

- MyDreamService.kt: slideshow integration and transitions.
- PictureFrameBackground.kt: frame and background rendering.
- FrameBlur.kt: background blur processing.
- FrameFit.kt: photograph fitting and coverage.
- PhotoMotion.kt: expanding, shrinking and panning motion.

Companion photographs use a unified background rather than
individually blurred panels within another blurred surround.

Motion targets are 35% expanding, 35% shrinking and 30%
panning, with horizontal, vertical and diagonal directions.

The frame and background remain stationary during foreground
photo motion. Existing Immich selection, inventory, shuffle,
cache and recovery behavior must be preserved.

Configuration is deferred to BUILD_002.
See the Sprint 004 requirements and acceptance record.

## Sprint 006 BUILD_001 candidate

Smart Rotation is opt-in. RotationControls exposes fixed, shuffle and Smart modes. Only Smart mode uses the event policy. MyDreamService reserves an eligible asset and records it only from its successful visibility callback. Source changes cancel obsolete loading. Standard and fixed playback retain their previous paths.

SmartEvents groups capture instants and GPS into parent events, with up to 40 items in each child. Immich duplicate IDs are independent. SmartRotation applies weighted parent scheduling, prioritized overdue parents, child and photo exposure debt, and deterministic soft-constraint relaxation. A known same-duplicate companion is ineligible and may leave the primary alone.

SmartStore is a separate SQLite sidecar, keyed by the existing source and credential scope. The active source inventory is still the eligibility authority. Event enrichment uses bounded cursor searches on an IO worker, without loading people metadata. Successful updates are published transactionally. Rotation reads and writes run off the main looper, with bounded recent display history and per-asset exposure state. The existing recovery and cache limits remain in force. The existing SQLite files retain their original formats.


## Sprint 6 BUILD_003 candidate

Smart Rotation is the only integrated Sprint 6 feature. Quality analysis was not validated and is not integrated; no quality index or permanent Pi service. Candidate scans further only when a zero-penalty choice has not been found, skipping parents unable to improve the best rank. History write errors are surfaced in playback diagnostics; physical resource/persistence validation remains required.
