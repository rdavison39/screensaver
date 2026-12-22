# Current ScreenSaver architecture

**Reading guide:** The current installed and owner-accepted operational release is R6-R14, `2.10.4-r6-r14` / 55. The consolidated R6-R14 section at the end describes its release architecture (DEF-031 video rotation reliability, DEF-032 Spotify diagnostic ordering, carrying the R6-R13 Correction R2 Spotify monitoring work). Earlier sections are historical milestones and may describe superseded behavior. See the [release record](../testing/R6_R14_55_RELEASE.md).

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

## Sprint 010 BUILD_001_R3 video lifecycle

Version 2.10.0-dev1-r3 (38) preserves the independent, permission-scoped video inventory and muted progressive playback route. Matching duration reads the same saved interval as photo playback. The existing custom-seconds preference remains available in Custom mode. Video history stores the original rendered segment and cap.

The dream starts an automatic preparation after the due photograph becomes visible. An opaque photo backdrop conceals the attached video output while both photo views continue their normal cadence. The video output has a fitted layout during initial attachment, then adopts the aspect reported by the decoder. A matching rendered-frame event, current surface and measured dimensions permit a handoff at an eligible photo boundary. Forced tests and history can hand off between boundaries when no transition or overlay is active.

The output uses an animated TextureView when supported or a stationary SurfaceView. A fallback releases the previous player before creating a replacement and retains the original 20-second deadline. Media3 buffers up to five seconds with a 12 MiB load-control target. The dream checks Android low-memory status before opening a player. Audio tracks and audio-focus handling remain disabled. Preparation, playback and visible-clock state are owned by the dream's main looper. Teardown invalidates pending player events and releases the output.

Video diagnostics keep a bounded stage history with elapsed time, allowlisted format and surface details, and fixed reasons. Inventory refresh retains session failure suppression. Physical rendering, combined motion and the elapsed cap on Bravia remain acceptance checks. See [DEF-004](../investigations/SPRINT_010_BUILD_001_R3_DEF_004.md).

## Sprint 010 BUILD_001_R4 video presentation

The existing Media3 player owns rotation as reported by the decoded video size. The framed view fits that geometry and its sample aspect without a second transform. Pan and zoom transform the complete framed TextureView. An attached hardware-accelerated dream host allows texture animation; stationary rendering and bounded texture fallback use SurfaceView. Diagnostics record the decision and the input and output geometry separately.

The scoped inventory retains the original duration from Immich when present. The existing video settings add a minimum original duration and Normal, Intelligent slow motion or Skip short videos. A valid active player duration confirms stream timing; duration rejections are separate from decoder failures. The default uses the photo interval, a two-second minimum and intelligent slow motion with a 0.5? floor.

The player chooses a random segment only when the delivered stream has adequate media time. History retains its saved start, cap and effective speed. Preparation and explicit pauses contribute zero to the playback clock. Observed progress validates elapsed wall time at any allowed speed, which drives the cap and motion. One decoder, low-memory admission, photo cadence during automatic preparation, bounded retries and muted playback retain their existing ownership.

## Sprint 010 BUILD_001_R5 video preparation

The dream retains scoped Immich discovery and reserves upcoming videos independently of the photo timer. Intelligent segment rotation uses a bounded local span history keyed by a credential/scope/asset hash. A segment updates that history at visible handoff. A previously saved start, wall cap and speed govern history replay.

The optional preparation service uses one authenticated range-backed job at a time. It probes supported source containers and returns a verified direct-original decision or a normalized temporary H.264 clip. Android downloads the entire generated segment before opening the player. A selected-segment JPEG is blurred with the existing photo kernel and staged behind the fitted frame. One decoder owns the output. Automatic video preparation can proceed while photographs advance; a measured first frame still gates presentation.

Continuous test and deterministic acceptance suite are transient modes. Both use the production decoder and preparation path and track host-reported outcomes separately from actual owner visual marks. The Docker service owns fixture and temporary storage independently from Immich.

## Sprint 010 BUILD_001_R6 system health and presentation

Video settings own an inline preset or custom cadence, paired configuration staging, authenticated Test Connection and persistent access to both tests. The prep client verifies HTTPS by platform defaults or requires an observable VPN owner, bound network socket and verified routing for HTTP. The authorized legacy pair stays readable. Automatic selection and playback continue independently of preparation reachability.

The native display handoff retains a composed picture or the outgoing clip frame before decoder release. Photo-to-video and video-to-video admission use first-frame readiness. Video-to-photo retains the outgoing display until the target photo is decoded and committed. One extra service preparation can run while the current video displays; media downloads and leases remain bounded.

System Overview measures TV and preparation links independently. Prep-to-Immich observations and the optional least-privilege host snapshot come through the same authenticated service. Health retains last success separately from a newer failed check. Offline guide cards use the existing Settings hierarchy and approved generic flows.


## Sprint 010 R6-R2 health evidence

The seven-node native system map presents TV, configured VPN, Pi, Immich, preparation, Spotify and NAS as independently measured components. The interactive detail pane preserves selection and exposes check evidence and supporting services. The existing R6-R1 configured-VPN transport and media paths stay intact. Spotify control writes and playback reads have separate account-scoped evidence. The collector resolves the effective mount ID and filesystem in its current namespace. The authenticated status admits selected inventory fields and explicit Not monitored results for unavailable optional probes.

## R6-R10 (51) consolidated release architecture

`MainActivity` owns TV settings; `MyDreamService` owns photo cadence, video reservations, presentation and lifecycle. Immich supplies scoped photo/video metadata and media. Photo inventory and rotation, Smart Rotation, offline cache and display history are persisted independently. The VideoPrep Python/Docker project in `VideoPrep/` is a separate Raspberry Pi service; it authenticates requests, reads originals from the configured Immich origin in bounded ranges and returns either a verified direct source or a temporary normalized muted H.264 clip. The Android client verifies the configured VPN/HTTPS route, downloads a normalized clip before decoder handoff and releases its server lease. TV and Pi configuration/secrets are outside Git; this source reconciliation does not deploy the Pi service.

Automatic video cadence shares the photo slideshow without blocking photo progress. `VideoRotation` reserves unseen eligible assets first. `VideoSpanStore.present` commits cycle/seen/history only after a measured visible presentation. Continuous/forced tests and history replay have no automatic reservation. R6-R7 strict rotation retains unavailable fresh assets until safely excluded or deferred; it does not reset history to escape a tail.

R6-R10 corrects the cycle-tail stall: measured short/incompatible assets enter a persistent **six-hour quarantine**; repeated server-reported asset faults such as `input_budget`, `segment_validation_failed` and job `timeout` enter a **30-minute deferral after three failures**. A new cycle may use seen playable assets only when all remaining fresh assets are deferred and a recent preparation capability proof exists. A background probe of a seen asset can refresh stale proof without presenting it. Transport, service, HTTP 5xx/408, clip-download and network failures receive a global hold without incrementing an asset failure counter or changing rotation history. Expired marks permit retry; failures can renew bounded marks.

The single startup-volume setting is an actual TV/AVR index maximum (default 35), not a percentage. At dream start the target is `min(current, configured maximum)`; mute and lower volume are preserved. With HDMI ARC/CEC system audio, the controller verifies the exact first one-step CEC response, then lowers in guarded spaced steps and checks the settled result before automatic music/video starts. Ambiguous manual/external changes abort further lowering. Restoration is guarded and remains a separate physical acceptance item. Spotify music uses the native TV app, saved account/playlist state and separate playback controls; photos can continue when music is unavailable. The video track remains muted.

See [release evidence and limitations](../testing/R6_R10_51_RELEASE.md), [approved R6-R10 recovery requirements](../requirements/SPRINT_010_BUILD_001_R6_R10.md) and [VideoPrep contract](../../VideoPrep/README.md).

## R6-R11 (52) diagnostic architecture

R6-R11 adds read-only diagnostics without changing media selection or rotation algorithms. `RotationDiagnostics` (pure) and `RotationDiagnosticsReader` (Android) read the existing `photo_inventory.db`, `smart_rotation.db`, `photo_rotation.db` (SQLITE_OPEN_READONLY) and `video_rotation_v3` preferences without writes, preference edits, migrations or `PhotoCache.acquire()`, overlay live `RotationStats` when present, and format photo/video rotation rows for the existing System Health Media rotation pane, an Immich summary and the diagnostic report. `RecentMediaHistoryStore` keeps an append-only NDJSON ring of the last 500 presentations (7 days, 256 KB cap, atomic compaction) plus a separate small atomic cumulative-stats file (`recent-media-stats.json`) so repeat statistics remain meaningful after entries expire; `MediaDiagnostics` writes it best-effort on one daemon thread from existing presentation callbacks (`recordSmart`, `recordDisplayed`, `showRemembered`, `recordVideoPresentation`). `SmartDisplay.previouslyExposed` and read-only `ShuffleRotation`/`VideoSpanStore` accessors supply classification evidence without altering rotation state. `StartupMusicStore` / `StartupMusicRecorder` keep 20 music-startup sessions (24 KB, 30 days) with an immutable original result and separate later-recovery fields, written from `MyDreamService` (dream attach, gate resolution, end) and `SpotifyMusicSession` (attempt phases, verification observations, recovery). System Health shows selected-session startup fields, recent startups, recent media history rows with local-cached photo thumbnails (120x80 dp) and scan/selection; the diagnostic export appends music-startup, photo/video rotation and recent-media sections. `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1` is a read-only ADB retrieval script with a strict file whitelist, automatic report saving, clipboard copy and green completion. No visual-similarity or video-fingerprint processing exists. Video history recording is centralized in the production `VideoPresentationHistory` coordinator used by `MyDreamService`: it captures pre-presentation evidence at threshold, records the actual committed rotation cycle after `videoSpanStore.present` accepts a reservation, and emits one terminal entry for automatic, forced, history-replay and test presentations (nonautomatic entries are uncounted). `RecentMediaHistoryStore` reads a valid NDJSON backup (`.bak`/`.bak2`/`.tmp` candidate) after interrupted compaction and restores the target before appending; missing cumulative statistics with any retained history evidence render Unknown rather than complete zero. See [R6-R11 requirements](../requirements/SPRINT_011_BUILD_001_R6_R11.md), [traceability](../testing/SPRINT_011_BUILD_001_R6_R11_TRACEABILITY.md) and [second replacement corrections](../testing/R6_R11_52_REPLACEMENT2_CORRECTIONS.md).

## R6-R12 (53) final release architecture

R6-R12 keeps the R6-R10 media/rotation architecture and the R6-R11 diagnostic layer unchanged and
replaces only the startup-volume contract and its rendering. The installed release is
`2.10.2-r6-r12` / 53; see the [release record](../testing/R6_R12_53_RELEASE.md).

**Best-effort startup volume.** `StartupVolumeFlow` and `StartupVolumeController` still compute the
dream-start target as `min(current, configured maximum)` (default 35 actual TV/AVR steps) and never
raise volume. Mute, deadline, no-progress, audio-ownership, lifecycle and guarded exit restoration
are preserved. The controller lowers in guarded, spaced steps; any downward HDMI-CEC feedback,
including a larger decrease than the requested step, is now accepted and lowering continues from the
observed index instead of aborting as an unexpected decrease. Reaching the deadline or failing the
attempt is a recorded terminal outcome (`ABORTED_TIMEOUT`, `ABORTED_UNEXPECTED`, `ABORTED_NO_PROGRESS`,
`ABORTED_MANUAL`, `ABORTED_MUTE`, `ABORTED_LIMIT`, `ABORTED_OWNERSHIP`, `ABORTED_STOPPED`), not a fatal
error, and the settled index can remain above the target; the owner accepted that residual.

**Transient overlay.** `StartupVolumeOverlay` draws the speaker icon, the target on the left, the live
current index on the right, a left arrow and a range-correct meter while a reduction is in progress.
It updates from actual receiver feedback and is dismissed on every terminal outcome; it is not shown
when no reduction is needed. The overlay is display-only and does not hold the playback path.

**Playback independence.** The former strict volume gate that withheld automatic Spotify and video no
longer blocks playback. Photos start immediately, video discovery/preparation/presentation does not
depend on the volume outcome, and Spotify starts after the bounded volume attempt regardless of
success while keeping its configuration and lifecycle safeguards. `gateReleased` and `gateReason` are
still recorded in the startup history so a failed attempt remains an acceptance failure even when
playback proceeds.

**Diagnostics and acceptance tooling.** The R6-R11 bounded history (`no_backup/startup-music-history.json`,
`no_backup/recent-media-history.ndjson`, `no_backup/recent-media-stats.json`), System Health panes,
sanitized export and `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1` are unchanged; startup
sessions now record the R6-R12 volume outcome, settled index, step count, receiver-override flag,
duration, gate release and reason. `tools/diagnostics/Start-ScreenSaverPhysicalAcceptance.ps1`
version 2.1-r6-r12 runs three natural five-minute idle startups with fail-fast reporting, checks the
overlay, and monitors two hours only after qualification; Phase 4 validates the `2.10.2-r6-r12`
System Health header and Phase 3 measures deltas from a post-qualification baseline.

See [R6-R12 requirements](../requirements/SPRINT_012_BUILD_001_R6_R12.md), [acceptance record](../testing/SPRINT_012_BUILD_001_R6_R12_ACCEPTANCE.md), [acceptance-script correction](../testing/R6_R12_53_ACCEPTANCE_SCRIPT_CORRECTION.md) and the [defect register](../investigations/SPRINT_010_DEFECT_REGISTER.md).

## R6-R13 (54) candidate architecture — Spotify playback monitoring and bounded recovery

The R6-R13 candidate (versionCode 54, `2.10.3-r6-r13`; superseded as the installed build by R6-R14,
which carries this architecture) keeps the
R6-R12 media, volume, video, rotation, settings and Pi architecture and changes only the existing
Spotify playback monitor inside `SpotifyMusicSession` plus its bounded diagnostics. No new service,
worker or process is introduced. See the [R6-R13 requirements](../requirements/SPRINT_013_BUILD_001_R6_R13.md),
[traceability record](../testing/SPRINT_013_BUILD_001_R6_R13_TRACEABILITY.md) and
[DEF-030 investigation](../investigations/DEF_030_SPOTIFY_PLAYBACK_MONITORING_20261221.md).

- **Pure policy (`SpotifyWatchdog`).** A JVM-testable, synchronized state machine classifies each
  read (`SpotifyWatchClass`: playing, stalled/frozen progress, paused, no active player, other
  device, other context, authorization, rate limit, unreachable, API error) and returns an
  owner-friendly status plus at most one bounded action (`SpotifyRecoveryAction`: none, resume
  play, context restart). It keeps the existing 60 s cadence, adds one confirmation check about
  15 s after a suspected interruption, counts one interruption per episode, and enforces the
  recovery policy: maximum two attempts per screensaver session, at least five minutes between
  attempts, automatic recovery disabled for the session after an unsuccessful or unconfirmed
  attempt, no commands for another device/playlist context, owner pause, music switched off,
  account change, authentication/network/rate-limit failures, or ambiguous ownership. A context
  restart (Spotify reports no active player) additionally requires recent owned playback (Correction
  R1: within **120 seconds**, originally 30 minutes) and, in the session, a `/me/player/devices` check
  that the intended TV is still available and no other device is active. `SpotifyPlayback` now
  carries `progress_ms` and `duration_ms`; progress advance/reset and track change avoid false stall
  detection.
- **Reliable loop (`MonitorLoop`).** Wraps the existing main-looper `Handler` ticks; exceptions are
  recorded and the normal tick is always rescheduled (unless stopped), re-entrant or duplicate
  ticks are ignored, a busy operation retries the tick after 5 s without overlapping the serialized
  Spotify worker, and `stop()` clears both timers and prevents late callbacks from restarting
  monitoring when the dream ends.
- **Diagnostics.** The existing bounded `no_backup/startup-music-history.json` (20 sessions / 24 KB /
  30 days) gains monitoring fields (status, checks, last check/success, last observed state,
  interruptions with timestamps and kind, recovery attempts/times/results, monitoring exceptions,
  API failure/rate-limit events) and up to 10 recent monitor events (≤96 characters each). Old
  records decode with defaults; existing startup fields and limits are unchanged; no credentials or
  tokens are stored.
- **System Health and export.** The existing Spotify component detail pane (same diagram,
  navigation, styling and authorization/connectivity health semantics) gains owner-friendly playback
  monitoring rows (status, 60 s/15 s interval, checks, last observed playback, monitored session
  duration, interruptions, recovery attempts, last interruption, last recovery result, suspended
  reason, exceptions, recent events) and a `Playback device` row. The diagnostic export includes
  the same rows with their timestamps.

### Correction R1 (2026-12-22)

The independent review of the original R6-R13 candidate returned FAIL; Correction R1 keeps the same
release identity and corrects four findings (record: [R6_R13_54_CORRECTION_R1.md](../testing/R6_R13_54_CORRECTION_R1.md)).

- **Recovery orchestration (`SpotifyPlaybackMonitor`).** The monitor logic moved out of the Android
  session into a JVM-testable production class (`SpotifyPlaybackMonitor.kt`) wired to the session
  through narrow ports (Spotify actions through the existing `SpotifyOperationReport`, session state
  as an immutable snapshot with a lifecycle generation, diagnostics sink to the existing recorder).
  `SpotifyMusicSession` only supplies the Handler timers (`MonitorTickKind`: normal 60 s,
  interruption confirmation 15 s, recovery verification 15 s), the volatile session state and the
  `SpotifyAudio` calls. No new service, worker or process; the main UI thread is never blocked.
- **Fresh revalidation before every automatic command.** Immediately before a resume or context
  restart the orchestration revalidates session, lifecycle generation, account, music-enabled and
  playback-requested state, obtains a fresh `/me/player` read (plus a fresh `/me/player/devices` check
  and a second fresh playback read for a context restart), verifies the owned TV and playlist
  context, and suppresses the command (without consuming an attempt) when ownership is ambiguous or
  conflicting. Attempts are consumed only at the moment the command is issued. Stale asynchronous
  responses after session end, account change, music-off, owner pause or playlist change are
  discarded. Residual limitation: Spotify has no atomic ownership compare-and-set, so an external
  client can still change playback between the fresh read and command acceptance.
- **Progress-confirmed recovery.** `verifyRecovery` was removed: a pending attempt is confirmed only
  by bounded follow-up reads (15 s interval, 90 s window) showing owned playback on the TV and
  playlist with advancing progress or a valid track transition (first owned playing read after a
  context restart becomes the reference). Expiry or conflicting playback records the attempt as
  unconfirmed, disables further automatic recovery for the session and continues passive monitoring;
  two attempts and the five-minute spacing are preserved.
- **120-second ownership window.** The previous-ownership validity window for a no-player restart is
  120 s (`SpotifyWatchdog.OWNERSHIP_WINDOW_MS`) and ownership evidence is invalidated immediately by
  conflicting device/context, owner pause, music off, account change or session termination.
- **Monitoring freshness and terminal status.** `StartupMusicSession` gains the optional
  `monitorStateAt` timestamp (backward compatible). System Health distinguishes Current, Stale,
  Monitoring stopped, Screensaver session ended and Unavailable (`MonitorFreshness`, 75 s evidence
  convention like `SpotifyReading.recent`), prefixes stale rows with `Stale · ` and adds a
  `Monitoring freshness` row; the diagnostic export includes it. The recorder ignores late monitor
  writes after the terminal `stopped` status or the session end, so a late worker write cannot
  overwrite the terminal status. Storage limits (20 sessions / 24 KB / 30 days / 10 events) are
  unchanged.
- **Tests.** `R6R13CorrectionR1Test` drives the production orchestration and lifecycle with mocked
  Spotify responses, a controlled clock and timer map, and the real persisted recorder behind a
  queued single-thread dispatcher; focused 3 suites / 44 tests and full host regression 46 suites /
  338 tests (337 passed, 1 known skip) pass.

### Correction R2 (2026-12-22)

The independent re-review of Correction R1 returned FAIL: original findings 2-4 closed, finding 1
partially closed, plus a new late recovery-summary finding and a low documentation count error.
Correction R2 keeps the same release identity (record:
[R6_R13_54_CORRECTION_R2.md](../testing/R6_R13_54_CORRECTION_R2.md)).

- **Command-dispatch boundary.** `SpotifyPlaybackMonitor` owns a `dispatchGate`. The final local
  eligibility revalidation, the attempt consumption, the attempt diagnostic and the committed
  monitor record form one `synchronized` critical section (`SpotifyPlaybackMonitor.kt:429`); the
  Spotify command itself is issued after the gate is released, so the gate is never held across
  network I/O and the main UI thread never waits for Spotify. Every local lifecycle transition in
  `SpotifyMusicSession` (session end, account switch, music off, intentional overlay pause, manual
  play, playlist start, renewal start) runs inside `monitor.lifecycle { ... }`, so the volatile
  state mutation and the monitor notification are atomic with respect to the commit; the monitor's
  own lifecycle methods take the same reentrant gate.
- **Race categories.** A lifecycle transition that wins the gate suppresses the command without
  consuming an attempt. A transition after the commit is a command that was already dispatched
  (cannot be recalled); its attempt is recorded before the gate is released and verification is
  cancelled. External Spotify clients can still change playback between the fresh read and command
  acceptance; the API has no ownership compare-and-set and no atomicity is claimed.
- **Terminal write ordering.** `MyDreamService.closeVolumeSession` records the session end marker
  after `session.end()`, so the gate-protected terminal `stopped` transition precedes the end marker
  and a recovery attempt committed just before the end keeps its historical record ahead of it.
- **Recovery-summary guards.** `recordRecoveryAttempt` and `recordRecoveryResult` ignore writes once
  the session is terminal; `watchRecoveryText` renders an unconfirmed `requested` recovery in an
  ended session as "Recovery requested - session ended before confirmation" rather than an active
  recovery.
- **Tests.** `R6R13CorrectionR2Test` adds 12 integration tests: four real two-thread dispatch-boundary
  race tests (termination, intentional pause, music off, account change), lifecycle-wins-boundary
  suppression, four `onCommand` command-boundary tests, late recovery-summary writes, ended-session
  display, and a two-attempt/five-minute-spacing orchestration test; the six initial failures against
  the Correction R1 code are retained. Focused 4 suites / 56 tests and full host regression 47
  suites / 350 tests (349 passed, 1 known skip) pass.


## R6-R14 (55) release architecture — video rotation reliability (installed and owner-accepted, 2026-12-22)

R6-R14 keeps the R6-R13 media, diagnostic and Spotify architecture and corrects the automatic video
rotation pipeline in `MyDreamService` (DEF-031; no Pi change). The photo cadence is no longer reset
when a due boundary falls back to a photograph or an attempt fails: `VideoCadence.boundaryMissed()`
keeps the video due and counts fallback photographs; only a presented video, a settings/source
change or teardown resets it. `VideoReserve` (new, `VideoReserve.kt`) keeps a bounded reserve of up
to `VIDEO_RESERVE_AHEAD = 2` prepared or preparing automatic plans ahead of the active plan, filled
by `fillVideoReserve` with one preparation job at a time while videos and photographs run. Each
reserve entry holds its own `VideoRotation` reservation (the held set includes the reserve), so
unseen-first variety, deferral, quarantine and cycle rules are unchanged. `chooseReserve` prefers a
ready entry over an in-progress one and reports invalid entries for release; `adoptReserve` adopts
the plan with the segment window chosen when it was prepared (no redraw), `adoptDueReadyReserve`
promotes a ready entry after a failure or when a reserve preparation finishes while a video is due,
and `substituteSlowPlan` replaces a still-preparing intended plan with a ready entry at a due
boundary while keeping the slow plan in the reserve. `stopVideo`, inventory/source changes and
teardown release every reserve entry; the clip cache allows `CLIP_LIMIT * (VIDEO_RESERVE_AHEAD + 2)`
and stale clips older than 180 s are deleted before a download. Test modes keep their own single
ahead preparation. `VideoPrepClient.resolvedSegmentStart` accepts a relocated automatic segment
(when the requested window exceeds the measured source duration) with its actual start; saved
replays still require their start and the reported source duration corrects the inventory.
Diagnostics add `opportunity_fallback`, `reserve_dropped`, `reserve_substituted`, `reserve_promoted`,
`segment_relocated`, asset/`reserve=` details, and System Health session rows for prepared reserve,
substitutions and relocated segments. `R6R14VideoRotationTest` adds 17 tests; full host regression is
48 suites / 367 tests (366 passed, 1 known skip). Installed on the Sony Bravia on 2026-12-22 with
installation and version verification PASS; owner operational acceptance granted 2026-12-22 (formal
30-minute diagnostic run, ≥95% opportunity target and individual Spotify acceptance scenarios remain
unmeasured). See the [R6-R14 release record](../testing/R6_R14_55_RELEASE.md), [correction
record](../testing/R6_R14_55_VIDEO_ROTATION.md) and
[DEF-031](../investigations/DEF_031_VIDEO_ROTATION_RELIABILITY_20261222.md).

**DEF-032 (R6-R14 regression finding).** `SpotifyPlaybackMonitor.persist` now takes its watchdog
snapshot and submits the monitor record and overlay text under the same `dispatchGate` used by the
command commit and the session lifecycle transitions, so a snapshot taken before a concurrent
pause/music-off/account-change/session-end transition cannot overwrite the persisted lifecycle
status with a stale `recovering` record. The sink only enqueues; no I/O is held under the gate.
All other R6-R13 Spotify behaviour is unchanged.