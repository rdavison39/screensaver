# Sprint 3 Build 001 photo repetition investigation

## Executive summary

Two code paths explain how photos can repeat while others go unseen. Selected-album discovery takes only the first 200 usable metadata rows per album before filtering for images. Playback picks randomly from outside a 100-selection primary history where possible, with unrestricted selection when that history covers the pool. It tracks choices before loading and ignores companion appearances. These are confirmed mechanisms. Their relative impact on the Bravia depends on the installed app build, selected albums, Immich version, response ordering, session lengths and image load outcomes.

The current application has a launcher setup/preview activity and a native Android screensaver. The dream sources remote originals from Immich and uses three packaged images for startup and fallback. The [architecture record](../architecture/CURRENT_ARCHITECTURE.md) covers the baseline and component responsibilities. Line references below are relative to commit `6ae373e`, with Kotlin filenames under `app/src/main/java/ca/thedavisons/screensaver/`.

## Discovery to display

1. `MainActivity.kt:420–503,592–609` tests the connection, loads albums accessible to the API key, shows each reported asset count, sorts album labels and saves checked IDs. The list call is one authenticated `GET /api/albums` per applicable base candidate and consumes the returned array or recognized wrapper. It sends and follows no pagination parameters. It doesn't sync the whole Immich library or auto-select albums.
2. `ImmichRepository.kt:60–94` requests page zero with a default size of 200 for each selected album. `ImmichApiClient.kt:297–353` makes an authenticated `GET /api/albums/{albumId}` with no page query, parses the response's top-level `assets` array in its returned order, skips blank IDs and slices locally. The generic size is clamped to 1–500 and the result carries `hasNext`. The active caller never reads that flag. The whole payload is read and parsed even when only the first slice is used. The 200 limit applies per album, with up to 200 times the number of selected albums before filtering and deduplication. Errors, omitted arrays and genuine emptiness all return empty pages.
3. The repository filters case-insensitive `IMAGE` after slicing. An omitted type defaults to `IMAGE`. Videos and other non-images within the slice consume slots. No date, filesize, geolocation, filename, face or content filters run in this path. Each asset ID becomes a server-scoped original URL via `ImmichApiClient.kt:360–362`. Distinct URL strings remove repeated memberships across albums under that configuration. Optional list shuffling happens after truncation and deduplication. Source order and account visibility can bias inclusion, even though there is no client request for random server sampling. The deployed server's sort order and actual response size are unknown.
4. The setup preview displays the first eligible URL and reports the list size (`MainActivity.kt:612–647`). The dream uses its own index and a main Handler. At each tick it samples a primary and potential companion, stages the current bundled fallback in the inactive view, starts a transition, and asks Coil to load the primary authenticated original into the view (`MyDreamService.kt:66–109,311–367`). A sufficiently narrow image triggers an independent companion load and composition (`370–447`). Content can change after a transition has started. A primary error can leave fallback or Coil's error/default drawable state and show the banner. A companion error keeps the primary. The normal no-remote branch cycles the three bundled resources by frame index. There is no direct NAS, Google Photos or Android storage/photo picker source. A NAS can supply originals to Immich if configured there. The thumbnail URL builder and one-page single-album helper have no current callers.

### Pagination verdict

The client-side slice computes a continuation flag correctly for ordinary input sizes, but the active repository fetches one slice per album. The dream's `additionalPages` values 8, 2 and 3 never reach discovery. `includeLatestPage` and `force` affect successful timestamps only. There is no incremental expansion, total discovered counter or following server cursors. An eligible photo outside every selected-album slice has zero probability of appearing. Immich v3 also removed embedded album assets and directs clients to metadata search, so the client can report zero on that schema even when listing albums succeeds. This is conditional on the server version. [Immich v3 migration guide](https://immich.app/blog/v3-migration#album-responses--albumresponsedto)

## Selection, refresh and lifecycle

- `MyDreamService.kt:722–736` uniformly chooses from URLs absent from its deque, falling back to a uniformly random draw over all URLs if none qualify. It then drops the oldest entry when at capacity and appends the chosen primary. This is a rolling exclusion, with replacement across windows or during an exhausted window. A stable pool above 100 excludes immediate primary repeats in a fresh run. At 100 or fewer, immediate repeats can occur when the history covers the pool. A one-photo pool always repeats. For a fresh stable pool of at most 100, the first pass selects all IDs before primary repeats, assuming no reset. For larger pools there is no complete-cycle guarantee. The chances are uniform among current candidates only. Selection counts, successful visible counts and exposure as companion can differ.
- The service RNG is seeded once per service instance with the current wall clock (`49–54`), and shared between primary, companion and transition choices (`298–308,722–736`). This is adequate for ordinary randomized playback. Equal seeds and identical calls can reproduce a sequence, but no fixed seed explains systematic repeats across typical restarts. Disabling shuffle only skips the repository's preliminary reorder. The dream's picker remains random despite the setup's “fixed order” label (`MainActivity.kt:334`).
- The companion is sampled from every other eligible URL regardless of recent history and is only shown if requested and successfully composed. The same photo can appear in adjacent frames across primary and companion roles. A primary enters history before the request, even if it fails or never becomes visible. An image is eligible again after aging out or whenever the pool is exhausted. Failures do not create a permanent exclusion or explicitly requeue the previous remote image.

| Event | State and result |
| --- | --- |
| Launcher startup | Preferences restore. The launcher does not start rotation or discover photo URLs until preview is requested. |
| Dream entry / new instance | Starts with empty index and history and a new RNG, launches discovery and ticks immediately. A startup fallback frame is possible. |
| Dream exit | Removes Handler callbacks and cancels the discovery scope. History and index are instance fields. There is no explicit reset on stop. |
| TV standby/resume | Depends on OS dream lifecycle and process retention. If it stops the dream and creates a new instance, same reset behavior as new entry. Same-instance reattachment is a test target because the canceled scope is never rebuilt. |
| TV reboot, actual app process restart or process kill | Index, history and decoded memory cache are lost. Preferences survive normal restarts and cached disk entries can survive. Closing/reopening settings alone need not restart the process. |
| Healthy refresh | Initial forced load, then roughly every five minutes on active ticks, with a separate hourly branch and a 30-second empty retry gate. Each rereads selected albums and replaces the index. No explicit history clear. Success updates timestamps. The hourly path takes precedence when due. |
| Network loss/recovery | Existing index can still select URLs until replaced. Individual requests can hit cache or fail. Album failure produces partial or empty replacements, and an empty index forces bundled playback even if disk images remain. Discovery retries on active ticks, without a connectivity callback. A failed discovery may trigger a near-immediate retry if the empty timestamp is stale, then follows the empty gate. |
| Album/settings changes | Changes persist in preferences. No immediate index refresh listener. Next discovery rereads selections, and retained history can include obsolete URLs. Interval and transitions are read during playback. An auth change can temporarily pair old indexed URLs with newly read credentials. |

Evidence in `MyDreamService.kt:40–62,112–274,298–367` and `ImmichSettingsStore.kt:17–96`. Short sessions can repeatedly encounter the same capped discovery subset and startup fallback. Refresh doesn't inherently repeat the same random sequence. The main Handler owns picker calls, and the IO coroutine swaps a volatile list. The IO coroutine also resets the main frame index when it exceeds the pool size, without synchronization (`100,246–249`). The index controls fallback and logging, so that race does not change the picker. Late image callbacks, especially companion scratch requests that write a captured view without a frame generation check, could change a reused view. Visual impact needs reproduction.

## Cache behavior

The URL list is metadata, not a downloaded cache. Coil 2.6.0 supplies an app singleton image loader and handles on-demand preview, primary and companion loads. The app specifies no custom quota, image count, prefetch queue, replenishment worker or offline catalog. Library source in the locally cached `coil-base-2.6.0-sources.jar` (`coil/disk/DiskCache.kt`, `DiskLruCache.kt`, `coil/memory/MemoryCache.kt`, `coil/util/Utils.kt`, `coil/fetch/HttpUriFetcher.kt`) shows:

- Disk cache under the app cache directory in `image_cache`, sized at 2% of filesystem capacity clamped to 10–250 MiB, with least-recently-used eviction. Entries can survive termination until evicted or cleared. Memory is process-scoped, with a default strong cache budget of 20% of the app memory class (15% on low-RAM devices) and LRU eviction.
- Disk requests use the original URL as the default cache key. The same generated URL ordinarily shares one disk entry across album memberships and preview/primary/companion roles. Different URLs can have separate entries for identical content. Decoded variants and request parameters can create multiple memory representations. HTTP cacheability and freshness affect disk reuse. Cache entry counts and effective TV budgets/occupancy require measurement. An entry count is not necessarily a distinct photo count.
- Selection uses the entire discovered in-memory URL index regardless of cache membership. Cache hits can improve the chance of showing a photo during slow or disconnected periods while uncached photos fail. No code chooses the next photo from a cache inventory. Empty or failed refresh can eliminate even that opportunistic use of cache. The dominant confirmed bias occurs before Coil, at discovery.

## Duplicate cases

| Case | Current behavior |
| --- | --- |
| Same ID selected again | Detected only by recent primary URL membership for exclusion purposes. No cumulative display ledger or repeat metric. |
| Distinct IDs pointing to the same file | Treated separately. The client does not read an original-file path. |
| Different files, identical bytes | Treated separately. Neither source checksums nor local hashes are read/calculated. |
| Visually similar content | No similarity recognition or grouping by content. |
| Same ID in more than one selected album | Deduplicated when it survives each album slice, because it maps to the same URL. An unseen membership outside the slice has no selection weight. |

The parser captures ID, type, original filename and optional resize/preview path fields when supplied (`ImmichApiClient.kt:318–335`, `ImmichModels.kt:15–20`). Only ID and type affect eligibility or identity. Filename is not a unique identifier. Additional server-side metadata or checksum availability depends on the endpoint/version and permissions. No content deduplication is proposed for Build 001.

## Findings and priority

| ID | Classification | Priority | Evidence and effect |
| --- | --- | --- | --- |
| F01 | Confirmed | High | Page-zero-only enumeration with 200 rows before image filtering. Refresh repeats the same algorithm. `ImmichRepository.kt:60–94`, `ImmichApiClient.kt:297–353`, `MyDreamService.kt:160–164,177–269`. Best explanation for consistently missing photos from large albums. |
| F02 | Confirmed | High | Rolling primary history does not ensure full coverage and relaxes when exhausted. Companion bypasses history and history tracks choices before load. `MyDreamService.kt:311–419,722–736` and simulation. |
| F03 | Confirmed | Medium | Fixed-order label disagrees with dream behavior. `MainActivity.kt:334`, `ImmichRepository.kt:89–94`, `MyDreamService.kt:722–736`. |
| F04 | Confirmed | High | Album request/schema errors collapse into empty results and replace working inventory with partial/empty results. `ImmichApiClient.kt:308–353`, `MyDreamService.kt:241–265`. |
| F05 | Suspected | High | v3 API mismatch may leave no eligible assets on the deployed server. Official change confirmed, device version unknown. |
| F06 | Suspected | Medium | Slow or failing original downloads, fallback staging and late companion callbacks can skew actual visible exposures. `MyDreamService.kt:311–447`. Frequency unknown. |
| F07 | Confirmed | Medium | New instances lose history. Same-instance scope reuse and the fallback-index race are additional lifecycle risks whose device impact is unverified. `MyDreamService.kt:40–61,112–174,246–249`. |
| F08 | Ruled out | Medium | Direct NAS/Google/on-device sources, cache-only selection and extra lottery weight for repeated memberships of the same generated URL have no active playback path. |
| F09 | Suspected | Low | Multiple IDs might carry identical or visually similar photos. The client cannot measure it and the actual library was unavailable. |
| F10 | Confirmed | Medium | Baseline instrumentation assertion expects an obsolete package, and no tracked build setting declares `testInstrumentationRunner`. Runner behavior needs a successful Android build. `app/build.gradle.kts:14–20`, `ExampleInstrumentedTest.kt:18–22`. |
| F11 | Confirmed | Medium | Existing diagnostics cannot establish successful coverage and include exception text that may contain sensitive request context. `MyDreamService.kt:93–104,344–365,263–265`. No credential disclosure was observed during this investigation. |

F01 and F02 establish mechanisms for missing and repeated selections. F04 establishes a separate fallback mechanism. Actual contributions on the physical TV remain unmeasured.

## Baseline testing

Two test methods are present. Neither ran. Passed 0, failed assertions 0, skipped by runner 0, blocked 2. The arithmetic test checks only `2 + 2`. The instrumentation assertion compares the runtime package to `com.example.androidscreensaver`, which differs from the declared application ID. No Android compiler, lint or test warnings were reached.

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain` and the connected instrumentation task both stopped at the Gradle wrapper download with `java.net.SocketException: Permission denied: connect`.
- The cached Gradle 9.4.1 distribution with Android Studio's bundled Java reached settings in an offline attempt covering all three tasks. It stopped at `settings.gradle.kts:14` because the Foojay resolver convention plugin 1.0.0 could not be resolved from available repositories offline. This establishes an environment blocker before compilation. The configured SDK/ADB path was inaccessible from the command environment. No application installation or connected device run occurred.
- A provisioned Studio environment with JDK 21, SDK 36.1 and Gradle repository access is needed to confirm compilation and test behavior. Run host tests and debug assembly first, then use an emulator-only target. Coverage gaps include response contract, pagination, duplicate memberships, empty/failure distinction, order modes, history, process death, cache, rendering and device browsing.

## Production picker simulation

Copied the complete method body from `MyDreamService.kt:722–737` into a temporary JVM class, retaining the production deque and both random draws. Compiled and ran with the cached Kotlin 2.3.0 tools. Used deterministic seed `20261126L` and distinct synthetic URL strings. The harness counts successful primary selections as a proxy for display. No Android views, HTTP, Coil, companion display, transition RNG draws or real lifecycle callbacks were executed. The first four cases bypass the discovery cap deliberately to isolate the picker.

| Pool | Scenario | Primary draws | Unique | Repeats | Min–max | Mean | Never selected | Adjacent duplicates | Draw at full coverage |
| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10 | Stable | 10,000 | 10 | 9,990 | 958–1,030 | 1,000 | 0 | 1,012 | 10 |
| 100 | Stable | 10,000 | 100 | 9,900 | 99–103 | 100 | 0 | 3 | 100 |
| 1,000 | Stable | 10,000 | 1,000 | 9,000 | 2–20 | 10 | 0 | 0 | 8,321 |
| 10,000 | Stable | 10,000 | 6,328 | 3,672 | 0–7 | 1 | 3,672 | 0 | Unreached |
| 1,000 | New instance every 50 ticks | 10,000 | 1,000 | 9,000 | 2–24 | 10 | 0 | 0 | 8,057 |
| 1,000 | Empty index for 1,000 ticks, then reversed pool | 9,000 | 1,000 | 8,000 | 1–21 | 9 | 0 | 0 | 6,927 |

Repetitions equal draws minus unique. Means include unseen IDs. To reproduce, feed `List(n) { it.toString() }` to the extracted picker for 10,000 ticks and tally its first result. In the restart scenario reset the deque and seed at ticks 51, 101 and every 50 thereafter to `20261126L + tick`. In the empty refresh scenario skip selection on ticks 4,001–5,000, end consecutive comparison across the gap, and reverse pool order starting at tick 5,001 while retaining history. The restart and outage rows illustrate one deterministic run each. Their earlier completion than the stable 1,000-ID case does not establish a coverage advantage.

## Diagnostics and Bravia evidence

| Requested metric | Current availability |
| --- | --- |
| Total source photos | No library or eligible-source total. Setup shows Immich's per-album asset counts, which can include videos and duplicate memberships. |
| Discovered rows before filtering | No cumulative or per-album runtime metric. |
| Unique IDs and eligible pool | Current eligible distinct URLs via dream tick `remoteCount` and setup preview count. No separate raw unique-ID count or per-filter breakdown. |
| Cached photos | No app-level count. Coil can expose cache state and load data source after instrumentation. |
| Total displays, unique displays, repeats and per-photo displays | No confirmed display accounting. The tick index can reset and counts attempts, including fallback. |
| Percentage displayed | Requires a defined complete eligible denominator and confirmed distinct displays. |
| Failed downloads | Primary failure callback shows a banner. Companion failures keep the primary. No count. |
| Refreshes and selection-history resets | No counters. Logcat dream attach/stop timestamps help bracket lifecycle. |
| Algorithm and reason per choice | Algorithm recoverable from code. Setup reports the ordering preference. No reliable live algorithm or per-choice reason record. |

Use a small opt-in TV diagnostic view with bounded local aggregate storage and a user-triggered sanitized report export. Pair it with structured Logcat during emulator debugging. Logcat alone is convenient for short captures but requires ADB and loses history. A rolling local event buffer supports lifecycle comparisons, and on-device counters suit TV remote navigation. Keep only counts, coarse timings, normalized outcome categories, session IDs and per-install pseudonyms for assets. Emit primary/companion visible, fallback, selection, HTTP and decode failures, cache hit tier, pages and rows per refresh, and transition or cycle events. Track both photo and frame totals. Confirm a frame-generation match and actual presentation before counting a display. Exclude endpoints, headers, filenames, raw IDs and exception message bodies. Bound retention and make capture opt-in.

With the currently installed app, record app version, Immich version, active album counts and configured timing. Locally count total rows and image rows in the first 200 parseable rows of each selected album using a read-only version-appropriate request, then compare the distinct image counts to preview and dream `remoteCount`. Share aggregate counts only. With approved diagnostic ADB access, use a read-only `adb -s <tv-serial> logcat -v threadtime -s MyDreamService` capture while starting, stopping and restarting the installed screensaver. Review and redact before sharing since existing fallback/error messages can carry sensitive context. Capture a short sequence of observations with primary, companion and fallback noted, and repeat with normal standby and a temporary client-side disconnect. No device or server access was assumed for Build 001.

## Proposed functional design and Build 002

1. First validate the installed Immich contract. For an endpoint returning complete embedded membership, parse once per album. For a contract with real pagination, walk the documented continuation and ensure termination, including detection of repeated cursors or page content. Keep a last-good index when a refresh fails. Scope persistent asset IDs to server/library configuration and deduplicate across albums. Keep payload and failure handling under test.
2. Add diagnostics in a controlled build and compare with an emulator fixture that exceeds 200 assets and includes videos, overlapping albums and a partially failing request. Establish measured coverage before judging the live TV symptom.
3. Persist an ordered pending queue, completed membership and last visible ID per configuration in a small transactional store. Use an in-memory queue for normal operations and checkpoint presentation consistently with retries. Randomly insert new IDs into the pending portion, remove ineligible IDs after a successful refresh and reshuffle on completion with a boundary guard for collections with more than one ID. Retain the user's fixed-order option, with a stable documented order. Keep cache use and selection separate, with at most bounded lookahead into the pending queue. Count a retryable miss separately from visible completion, use backoff and allow other pending items to progress. Define when a persistently unavailable ID can be deferred into another cycle so it cannot stall playback.
4. Decide if companions consume pending IDs only when visible, or continue as supplemental displays with independent coverage. Consuming only confirmed appearances gives a true all-visible-photo guarantee but adds coordination with async loads. A primary-only cycle is simpler and preserves current composition, but companion repeats can remain obvious.

This fits the existing split between repository, service and Coil. A short-term alternative is discovery repair plus a session-only shuffle bag, which improves long-session coverage and leaves restarts incomplete. A larger history window preserves random draws but gives no durable full-cycle guarantee. Risks include contract drift, index consistency when a server changes mid-page, burst downloads when visiting previously unseen IDs, low-memory TVs, write frequency, and crash timing between display and persistence. Validate partial failures and reconciliation, cycle boundaries, restart checkpoints, companion behavior, shuffle-off, fallback and performance at 10,000 IDs. Preserve rendering, transitions, album controls and Sony Bravia/emulator compatibility.

Review decisions for Build 002 are the deployed Immich version and supported minimum contract, whether companion appearances count toward a cycle, the intended fixed order, outage/defer behavior, and authorization for physical TV diagnostics or deployment. Implementation, instrumentation changes and device deployment require approval. See [proposed requirements](../requirements/SPRINT_003_BUILD_001.md#proposed-build-002-requirements-for-review).
