# Current ScreenSaver architecture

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
