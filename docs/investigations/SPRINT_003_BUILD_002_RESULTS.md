# Sprint 3 Build 002 results

## Summary

ScreenSaver 1.9 (10) discovers complete selected-album metadata, removes repeated IDs, and publishes a replacement collection only after every selected album succeeds. Before this change a single album could contribute at most 200 asset rows, filtered afterward. A failed retrieval could replace a working pool. The TV picker and recent-history rules are still the Build 001 algorithm.

The starting branch was `main` at `6ae373e`, tracking `origin/main`. The three Build 001 documents existed as untracked files. The historical requirements and repetition report are preserved, and the architecture now includes a Build 002 section. There were no other initial worktree changes. No commit, push, physical installation or server/NAS changes were performed.

## Contract and publication

| Contract | Retrieval |
| --- | --- |
| Legacy embedded membership, modeled on Immich v2 | One `GET /api/albums/{id}` per album. Parse the full `assets` array in server order. A legacy asset whose type is omitted retains the existing default to IMAGE. |
| Immich v3 documented search | When a valid album detail response lacks embedded assets, use `POST /api/search/metadata` for that album with `albumIds`, `page`, `size=500` and `withStacked=true`. Begin at page 1, follow the returned numeric string in `assets.nextPage`, and finish only at explicit null. The endpoint uses its server-defined sort. |

`GET /api/server/version` provides optional diagnostics. Capabilities are verified using response shape, so an unavailable version endpoint does not block discovery. Required read scopes include album read and, on the v3 search route, asset read. Existing original-media access is still required for playback. See [Immich migration guidance](https://immich.app/blog/v3-migration#album-responses--albumresponsedto), [v3 search DTO](https://github.com/immich-app/immich/blob/v3.0.0/server/src/dtos/search.dto.ts), [v3 search service](https://github.com/immich-app/immich/blob/v3.0.0/server/src/services/search.service.ts) and [v2 album service](https://github.com/immich-app/immich/blob/v2.7.5/server/src/services/album.service.ts).

Discovery validates row shapes and page counts, follows continuation on short and video-only pages, rejects repeated page contents and non-advancing or malformed continuation, and rejects a definitive shortfall against an advertised album count. No arbitrary collection cap or original-media download is used. A visibility difference between the count and the authorized search result can cause a conservative refresh rejection. Page offsets are not a server-side snapshot. A mutation that changes membership but keeps counts consistent may remain undetectable until a later refresh. The server reached through the emulator's existing configuration reported Immich 2.7.5 and supplied legacy embedded responses. The Bravia configuration and a live Immich v3 deployment remain unverified.

Each album records retrieved references, image references, excluded references, local duplicates and unique eligible IDs. The global result retains first image occurrence by ID across selected albums. Discovery preserves server/album iteration order when the repository's shuffle preference is off, and preserves the existing optional repository shuffle. The playback picker itself is unchanged.

The main looper owns refresh tickets and collection publication. IO performs metadata retrieval and parsing. The current list remains available during retrieval. The same-source in-flight ticket is exclusive, and a success may publish all URLs or a legitimate empty result. Failure preserves the last good list. A server, key or selected-album change cancels obsolete work, clears its URLs, and suppresses its pending image callbacks. Metadata calls have a 45-second call timeout and propagate cancellation to OkHttp. Healthy rechecks occur about every five minutes on active ticks. Failed checks back off from 30 seconds to five minutes. Coil still loads preview, primary and companion images on demand.

## Build environment and verification

- PATH Java was Oracle 8u451. Android Studio is under `C:\Program Files\Android\Android Studio` and its bundled JBR is 21.0.10. Gradle requires JDK 21 for this project. Java source/target stays 11. Gradle wrapper 9.4.1, AGP 9.2.0, Kotlin and SDK settings were preserved.
- `local.properties` points to the user-local Android SDK. No overrides for `JAVA_HOME`, `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `GRADLE_USER_HOME` were initially present. Build commands set `JAVA_HOME` for the invocation. SDK platform 36.1, build tools 36.0.0, 36.1.0 and 37.0.0, and ADB 37.0.0 were verified. The dedicated local TV AVD booted Android API 33.
- Sandbox-only offline Gradle still could not resolve the Foojay plugin and SDK paths were denied. Approved local execution resolved the configured dependencies and built without persistent toolchain changes. The existing package assertion was corrected, and the AndroidX instrumentation runner is declared. A JVM-only `org.json` test dependency lets tests execute the same parsing code used on Android.
- Baseline host tests and debug assembly succeeded using the approved local JBR and wrapper. The baseline instrumentation test was unavailable before the runner/package repair and emulator startup.
- The Build 002 host suite passed all 16 cases (15 unit/contract tests and one mocked OkHttp integration test), with zero failures or skips. Both debug APKs assembled successfully. The application APK is `app/build/outputs/apk/debug/app-debug.apk`. Build output metadata confirms package `ca.thedavisons.screensaver`, version 1.9 and code 10.
- The corrected package instrumentation test passed on the read-only Television_1080p AVD. The launcher cold-started and logged 1.9 (10). Settings > Device Preferences > Screen saver > Start now started the native DreamService. The initial configured refresh completed in 805 ms. Both selected albums reported zero assets, so the active collection stayed at zero and the dream advanced through bundled fallback at the configured ten-second interval. Back stopped the dream. Physical TV tests were not run.
- Setup listed two albums on the configured 2.7.5 server and both selected boxes restored. Both album counts in setup and refresh were zero. No real nonempty album was visible to the emulator's saved credentials.
- A temporary, emulator-only preferences file and loopback Immich v3 fixture verified a second page after a short 200-row first page. Preview reported 201 photos. The native dream activated the same 201-ID pool in 145 ms and logged two-second frames. The fixture served original image requests after metadata discovery, and a captured synthetic dream frame had the expected blue primary image in its center. The setup also displayed the supplied fixed-order preference and Crossfade option. The captured frame did not establish side-by-side composition, and every transition mode was not exercised. The existing companion-selection and rendering path was preserved. The loopback endpoint is a fixture, so it does not verify a live v3 installation.

### Synthetic discovery

The production discovery parser and continuation loop consumed synthetic in-memory API responses. From the second page on, each fixture repeats one ID from the prior page. Requests include the version and album queries. Heap delta was not measured. The results characterize the host fixture, independent of TV runtime, network latency or an actual Immich server.

| Rows | Requests | Retrieved | Unique eligible | Duration | Binary requests |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 200 | 3 | 200 | 200 | 8 ms | 0 |
| 201 | 3 | 201 | 201 | 4 ms | 0 |
| 1,000 | 4 | 1,000 | 999 | 9 ms | 0 |
| 10,000 | 22 | 10,000 | 9,981 | 61 ms | 0 |
| 50,000 | 102 | 50,000 | 49,901 | 161 ms | 0 |

By comparison, Build 001 source capped the same single-album inventory at 200 rows before filtering. Tests also cover legacy 0/1/199/200/201/1,000/10,000 boundaries, valid emptiness, all-video and mixed pages, repeated IDs on and across pages, cross-album overlap, malformed data, repeated pages, authentication, HTTP/server/network failures, and cancellation. Refresh tests cover initialization, in-flight reuse, retention, recovery, confirmed empty replacement, suppression of overlap, and obsolete completion rejection. The primary picker method was compared against HEAD and matched exactly.

## Diagnostics and live baseline

`ScreenSaverDiscovery` emits start/end timing, per-album completion, API mode, server version availability, retained state, failure reasons and counts. Counts and last success are kept in memory for the running service. An unavailable server value is logged as `unavailable` and is distinct from zero. Album references use a shortened hash. Discovery logs omit raw album IDs, asset IDs, hostnames, credentials, filenames, and raw exception or response text.

Example shapes from the implemented format, using synthetic values:

```text
event=startup appVersion=1.9 buildCode=10 fallbackCount=3
event=server serverVersion=3.0.0
event=album albumSlot=1 albumRef=0987654321ab mode=metadata_search reported=4 pages=2 refs=4 images=1 excluded=3 duplicates=0 eligible=1 complete=true durationMs=8
event=refresh_end startMs=1000 endMs=1008 durationMs=8 result=success active=1 successCount=1 failureCount=0 incompleteCount=0 lastSuccessMs=1008 retained=false mode=metadata_search serverVersion=3.0.0 albums=1 refs=4 uniqueAssets=4 images=1 videos=2 unsupported=1 filtered=3 duplicates=0 eligible=1
```

To compare the Bravia's baseline without a new TV installation, record the version displayed in the Immich web administration interface and the asset counts for each checked album in the installed ScreenSaver setup. Use **Preview** to record the current app's eligible count. In the matching read-only Immich API, count images and videos per album using embedded membership or paged metadata search. Share versions and aggregate counts only. The existing physical installation was not accessed.

The PowerShell block rebuilds locally and reads logs from an already authorized ADB target. Use the emulator for Build 002. Use a Bravia serial only with separately approved diagnostic access and an already installed Build 002. This block performs no APK installation.

```powershell
clear
Set-Location -LiteralPath 'C:\Rons Documents\Rons Personal Stuff\gitRepos\repo-programs\screenSaver'
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed' }
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adb devices
$serial = Read-Host 'Enter the emulator or approved diagnostics target serial'
& $adb -s $serial logcat -v threadtime -s ScreenSaverDiscovery:I
```

## Next build

Build 003 should implement a persistent shuffle-without-replacement cycle and stable fixed order, count successfully rendered primary and companion IDs, defer retryable failures, avoid indefinitely blocking a cycle on unavailable media, reconcile additions/deletions, and prevent immediate boundary repeats where possible. Include a repeatable emulator fixture for settings, preview, remote rendering, live refresh, transitions and companion behavior before any physical rollout. Graphical diagnostics, offline inventory and production validation remain later builds.

## Acceptance

| ID | Result | ID | Result |
| --- | --- | --- | --- |
| AC-01 | PASS | AC-16 | PASS |
| AC-02 | PASS | AC-17 | PASS |
| AC-03 | PASS | AC-18 | PASS |
| AC-04 | PASS | AC-19 | PASS |
| AC-05 | PASS | AC-20 | PASS |
| AC-06 | PASS | AC-21 | PASS |
| AC-07 | PASS | AC-22 | PASS |
| AC-08 | PASS | AC-23 | PASS |
| AC-09 | PASS | AC-24 | PASS |
| AC-10 | PASS | AC-25 | PASS |
| AC-11 | PASS | AC-26 | PASS |
| AC-12 | PASS | AC-27 | PARTIAL |
| AC-13 | PASS | AC-28 | PASS |
| AC-14 | PASS | AC-29 | PASS |
| AC-15 | PASS | AC-30 | PASS |

AC-27 remains partial. Successful emulator checks covered launcher, saved settings, album discovery, preview, native dream, configured timing, primary Coil rendering and bundled fallback. Companion composition and the full transition matrix remain unverified, and physical Bravia checks are outside Build 002 authorization.

## Build 002 file inventory

- New `AGENTS.md`, `docs/requirements/SPRINT_003_BUILD_002.md`, and this report. Updated `docs/architecture/CURRENT_ARCHITECTURE.md`.
- Updated `app/build.gradle.kts` and `app/src/androidTest/java/com/example/screensaver/ExampleInstrumentedTest.kt`.
- Under `app/src/main/java/ca/thedavisons/screensaver/`, updated `MainActivity.kt`, `MyDreamService.kt`, `immich/ImmichApiClient.kt`, `immich/ImmichRepository.kt` and `immich/ImmichSettingsStore.kt`. Added `immich/AlbumDiscovery.kt` and `immich/DiscoveryRefresh.kt`.
- Added `AlbumDiscoveryTest.kt` and `DiscoveryRefreshTest.kt` under `app/src/test/java/ca/thedavisons/screensaver/immich/`.
