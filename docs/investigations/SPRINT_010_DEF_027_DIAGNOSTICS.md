# DEF-027 investigation - existing diagnostics and proposed music-startup diagnostics

Date: 2026-12-18. Baseline: installed and source R6-R10 (51) `2.10.1-r6-r10`
(HEAD `2577d665b98cba0660ee2f16499049a057d7cc3e`, tag `v2.10.1-r6-r10`).
Method: read-only source and record review. No TV/ADB/Pi access, no code, build,
install, settings or data change was performed. Status: **investigation and
proposal only, awaiting owner approval.**

## 1. Scope and DEF-027 reference

- DEF-027 is the next unused cumulative ID after DEF-026
  (`docs/investigations/SPRINT_010_DEFECT_REGISTER.md`). No earlier DEF-027
  description, symptom time or captured evidence exists in this repository. The
  working description used in this report is the owner's: music did not start
  when the screensaver started.
- This report does not assert a root cause. It inventories existing diagnostics,
  states what they can and cannot establish, records survival across screensaver
  termination, application restart and TV reboot, identifies gaps, and proposes
  the smallest practical enhancement.
- Required owner input before a root-cause conclusion: approximate failure time,
  the installed build at the time (`2.10.1-r6-r10` / 51 or earlier), whether
  photographs and videos otherwise played, and any music overlay text seen
  during that dream. The next occurrence should be captured with the read-only
  monitor pattern described in Section 8 plus logcat tags `ScreenSaverVolume`
  and `SpotifyR4`.

## 2. Existing diagnostics inventory

### 2.1 System Health screen (`SystemHealth.kt`, `SystemHealthSettings.kt`)

- Settings category 9 ("Check the separate paths for photos, video preparation,
  storage and music"). A native seven-node map shows TV, configured VPN,
  Raspberry Pi/host, Immich, video preparation, Spotify and storage/NAS. Each
  node has an in-memory `HealthHistory` (state, detail, lastChecked, lastSuccess,
  lastError). A measured reading becomes `Stale` after 150 s without a refresh.
- Refresh performs independent checks: `tvHealth()`, `immichHealth()`,
  `spotifyHealth()` and `VideoPrepClient.status()` for the host collector.
- Spotify health (`SystemHealth.kt:112-146`): not paired -> Not configured; an
  evidence reading newer than 75 s is used directly (AUTH issue -> Degraded,
  authenticated reading -> Healthy); an active rate limit -> Degraded; otherwise
  one live `GET https://api.spotify.com/v1/me/player` using a cached access
  token if one exists in process memory, mapped by `spotifyResponse`
  (`SystemHealth.kt:100-110`). Healthy states "Spotify accepted the current
  authorization. Playback remains independent."
- Spotify detail rows (`SystemHealthSettings.kt:252-260`): Active account
  (display name), Selected playlist, Configured player, Authorization /
  renewal, Playback observation and Track controls (each `SpotifyEvidence`
  reading, prefixed `Stale · ` after 75 s), plus Status, Reason, Impact, Next
  action, Last check, Last success and Observed at.
- Media rotation detail reads persisted photo/video rotation counts on demand
  (`refreshRotationData`, `SystemHealthSettings.kt:347-381`) and shows live
  in-process video stats when present.
- Not present on this screen: screensaver start time, start trigger, startup
  volume result, playback-gate release, autostart state at startup, playback
  device availability, request/response outcome, retry counts, a specific
  music failure reason, or any history of previous startups.

### 2.2 Background Music and Spotify diagnostics

(`SpotifyMusicSettings.kt`, `SpotifyAudio.kt`, `SpotifySessionStatus.kt`,
`SpotifyEvidence.kt`, `SpotifyMusicSession.kt`)

- Persisted settings in `shared_prefs/spotify_music.xml`: account id and
  display name, playlist id and name, configured device name, `enabled`,
  `shuffle`, `authorized_date`, `renew_required` and the saved-account id set.
  The refresh token is encrypted with an Android Keystore AES-GCM key in
  `no_backup/spotify_account_<sha256(accountId)>.enc` (or legacy
  `spotify_refresh.enc`) and is never written to preferences
  (`SpotifyAudio.kt:34,50-59,162-172,183-201`).
- The Background Music page (category 7) shows the connected account name,
  selected playlist, a status note, the autostart checkbox, "Selected device"
  plus `SpotifyRules.targetError(devices, name)`, playlist count plus
  `lastPlaylistDiscovery`, an authorization renewal summary and a device list.
  Live `devices`, `playlists` and the pending pairing are Activity memory.
- Process-scoped diagnostics (`SpotifyAudio.kt:46-49,134-136`): `lastMonitor`,
  `lastPlaylistDiscovery`, `lastDeviceDiscovery` (initial "Not yet retrieved"),
  `lastStatus` (message of the last completed worker request, or "Successful
  request"; initial "No requests this process"), a 75-second-fresh
  `SpotifyEvidence` for PLAYBACK and CONTROLS, and `waitingForRateLimit()`.
- Per-dream `SpotifyMusicSession`: overlay controls show account, playlist,
  track/artist and playing state; operation problems are collected in
  `SpotifySessionStatus` and rendered only while that overlay is open. The
  session calls `end()` at dream close; nothing is persisted.
- Sanitized operation log: `SpotifyOperationDiagnostics.emit`
  (`SpotifySessionStatus.kt:82-103`) emits
  `Log.i("SpotifyR4", "operation=<OP> outcome=accepted|failed issue=<SpotifyIssue> class=<safe class>")`.
  Throttled to at most one event per operation per 30 s, with a changed outcome
  allowed every 5 s. No message text, HTTP status, identifier or URL is logged.
- Automatic start decision (`MyDreamService.kt:1556-1577`):
  `musicSession.begin()` is called only when `startupGate.allowsAutomaticAudio()`;
  `begin()` calls `start()` only when `enabled && selected != null &&
  SpotifyAudio.connected(c)` (`SpotifyMusicSession.kt:124-127`). If any of these
  is false, nothing is logged or recorded.

### 2.3 Startup volume and playback-gate logs

(`StartupVolumeController.kt`, `SpotifyVolumeController.kt`,
`StartupVolumeFlow.kt`, `MyDreamService.kt`)

- All output uses `Log.i("ScreenSaverVolume", ...)` through
  `AndroidStartupVolumePort.report` (`SpotifyVolumeController.kt:85`). Lines
  include `Route: outputs=... systemAudio=...`, `Prepare: configuredMaximum=...
  current=... muted=... min=... max=... target=...`, `No reduction required`,
  `Mute preserved`, `InitialAdjustment`, `ReceiverOverrideDetected`, `Step`,
  `StepRetry`, `FinalVerification`,
  `Settled: configuredMaximum=... target=... actual=... steps=...
  receiverOverride=... durationMs=...`, `Prepared: ...`,
  `Aborted: reason=... outcome=...`, and the restore/manual-change lines.
- Playback gate (`MyDreamService.kt:1556-1565`):
  `PlaybackGate: musicAutostart=<bool> videoAutostart=<bool> outcome=<StartupVolumeOutcome>`
  or, when automatic audio is withheld,
  `PlaybackGate: musicAutostart=false videoAutostart=false diagnostic=<text>`.
- Persisted: only `shared_prefs/spotify_startup_volume.xml` (`maximum`,
  `single_maximum_migrated`). `StartupVolumeResult`, `StartupAudioGate` and the
  gate notice exist only in the service instance.

### 2.4 Video rotation diagnostics

(`VideoSpanStore.kt`, `VideoRotation.kt`, `VideoSettings.kt`)

- Persisted `shared_prefs/video_rotation_v3.xml`: per-scope cycle (`seen`,
  `recent`, `last`, `number`), `deferred:*` (30 minutes), `quarantine:*`
  (six hours), span/footage history, `opportunity:*` and a capability marker.
  Bounded by `MAX_ROTATION_ASSETS = 12_000` and per-prefix key caps
  (`VideoSpanStore.kt:89-148`). The file was about 235 KB on 2026-12-18. It
  survives dream end, process restart and TV reboot. A legacy
  `video_span_history_v1.xml` is still present in app data; current source has
  no writer for it.
- `VideoRotationDiagnostics.latest` (`RotationStats`) is process memory.
  System Health rotation mode reads the persisted counts on demand.
- `VideoDiagnostics` (`VideoSettings.kt:55-84`): per-dream counters
  (attempts/plays/skips, surface), the last 16 stage lines in memory, reset at
  dream attach, plus `Log.i("ScreenSaverVideo", ...)`.

### 2.5 Persistent application logs and exports

- There is no general rolling file log in the application.
- logcat tags emitted by production code: `ScreenSaverDiscovery` (dream startup
  `event=startup appVersion=... buildCode=... fallbackCount=...`, inventory
  refresh lifecycle, settings setup startup), `MyDreamService` (mostly debug
  lifecycle, tick, fallback and failure lines), `ScreenSaverVolume`,
  `ScreenSaverVideo`, `SpotifyR4`, `SmartRotation`, `ScreenSaverMail`.
- Diagnostics page (category 6) "Export diagnostics" builds `DiagnosticReport`
  plus `VideoDiagnostics.report()`, writes `no_backup/screensaver-diagnostics.txt`
  and opens the Save picker or writes a Downloads copy
  (`MainActivity.kt:1061-1111`, `DIAGNOSTIC_FILE` at 1128). The private file is
  written only by that button and is overwritten on every export. This is the
  documented ADB retrieval path
  (`docs/deployment/SONY_BRAVIA_INSTALLATION.md`, lines 65-74).
- Diagnostic report Spotify lines (`DiagnosticReport.kt:32-39`): background
  music enabled, authorization stored, playlist selected, account (last
  verified), playlist discovery, device discovery, playback monitor and last
  operation. The last four are process-memory values.
- Other persisted state: `photo_inventory.db`, `photo_rotation.db`,
  `smart_rotation.db`, `server_contact_history` (scope-keyed last photo server
  contact), `interactive_private` and `immich_prefs` (contains the Immich API
  key and must never be collected). Backup rules exclude `spotify_music`,
  `immich_prefs`, `interactive_private`, `server_contact_history` and
  `smart_rotation.db`; `no_backup/` is not backed up.
- Read-only retrieval helpers exist only under untracked `working_files`:
  `working_files/reports/R6_R10_INSTALL_20261218/Monitor-R6R10VideoRecovery.ps1`
  (read-only; does not clear logcat) and
  `working_files/reports/R6_R9_INSTALL_20261217/Capture-R6R9VolumeSession.ps1`
  (runs `logcat -c` before capture, which destroys earlier evidence).

## 3. What the existing diagnostics can establish

Legend: "Process" means the single application process, which may or may not
still be alive after a dream ends. Values marked process-only are lost when
Android kills the process and are always lost at reboot.

| # | Question | Existing evidence (source) | Available now | After dream end | After process restart | After TV reboot | Limitation |
|---|---|---|---|---|---|---|---|
| 1 | When the screensaver last started | `Log.i(ScreenSaverDiscovery, "event=startup ...")` (`MyDreamService.kt:1549`) and `Log.d(MyDreamService, "onAttachedToWindow")`; logcat carries the timestamp | Yes, if the logcat entry is still buffered | Yes (logcat) | Yes, while the buffer is retained | No | Not in app data; no timestamp in the message; no history; lost on buffer rotation or `logcat -c` |
| 2 | Automatic or manual start | Nothing recorded. Only `videoTestRequest` distinguishes Settings test/continuous video modes (`MyDreamService.kt:1452-1454`); `MainActivity.launchScreenSaver` starts the system Somnambulator without a marker (`MainActivity.kt:136-150`) | No | No | No | No | `DreamService` exposes no standard start reason; currently not detectable or recorded |
| 3 | Whether Spotify autostart was enabled | `spotify_music.xml` key `enabled`; report line "Background music: Enabled/Off" | Yes (current setting) | Yes (settings) | Yes | Yes | Current value only; not the value in force during an earlier session if changed since |
| 4 | Which Spotify account was selected, without credentials | `account_name` in preferences; System Health "Active account"; report "Spotify account (last verified)". Refresh token is encrypted in `no_backup` and never shown | Yes, display name | Yes | Yes | Yes | Current selection; no per-session snapshot; the account id is a personal identifier and is deliberately excluded from proposals below |
| 5 | Whether startup volume adjustment completed successfully | `ScreenSaverVolume` lines `Settled: ...` / `Prepared: ...` / `Aborted: ...`; `PlaybackGate ... outcome=...`; prefs store only maximum and migration flag | Only in logcat or during the live session | Logcat only | Logcat only | No | Result object is never stored; not shown on System Health |
| 6 | Whether the playback gate was released | `PlaybackGate: musicAutostart=...` line; `StartupAudioGate` memory; inline notice during the dream | Only in logcat or during the dream | Logcat only | Logcat only | No | Not stored; "music skipped" is not recorded as a session outcome |
| 7 | Whether the Spotify playback device was available | `SpotifyAudio.lastDeviceDiscovery` ("N devices; TV available" or `SpotifyRules.targetError` text), set only when `devices()` runs (Settings refresh or `resolveTarget` during start); report line; overlay text for a TARGET failure. The System Health live check is `GET /me/player` and does not evaluate the configured device list | Partially, while the process lives | Process only | No | No | In-memory; overwritten by later Spotify work; cannot be recovered after process death |
| 8 | Whether a playback request was sent, and its response | `SpotifyAudio.lastStatus` (failure message or "Successful request"); `SpotifyR4` line `operation=START outcome=accepted` or `outcome=failed` with `issue=`; `SpotifyEvidence` PLAYBACK/CONTROLS | Partially, while the process lives or logcat is buffered | Process or logcat | Logcat only | No | HTTP status is mapped to a category (401 AUTH, 403 PERMISSION, 404 NO_DEVICE, 429 RATE_LIMIT, other RESPONSE); `START` covers profile verification, playlist fetch/validation and the play PUT, so the line cannot prove the PUT was issued; a 401 is silently retried after token refresh; OkHttp may retry connection failures without an event |
| 9 | Whether playback actually started | Post-start reads of `SpotifyAudio.playback()` up to three times, 500 ms apart, feeding PLAYBACK evidence ("active playback" / "paused" / "no active player"); overlay state; 60 s monitor while the session lives and `device`/`ownedUri` are known | During the dream and for 75 s in the same process | Monitor stops; evidence becomes stale, then process-only | No | No | First verification result is not stored; a failed start before target assignment leaves `device` null, so the monitor never runs |
| 10 | Whether retries occurred, and their outcomes | No retry record. Present behaviours: three post-start verification reads; one monitor resume after two paused checks, at most once per 300 s (`SpotifyMusicSession.kt:148-161`); token refresh retry; OkHttp connection retry; rate-limit blocking (`waitingForRateLimit`). A failed automatic start is not retried at all (`wantsPlayback=false`, no device) | No | No | No | No | Counts and outcomes are not recorded anywhere |
| 11 | The specific reason music failed to start | Overlay problem text (visible only while the panel is open in that dream); `lastStatus` (process memory, may be replaced by later Spotify requests, including a successful 60 s monitor read); `SpotifyR4` category line; gate notice during the dream | Partially and transiently | Usually lost | Lost | Lost | No durable reason; cannot distinguish "not attempted" (music off, no playlist, not paired, gate blocked) from "attempted and failed" after the fact |

Consequence for DEF-027: with existing diagnostics, the failure can only be
reconstructed if the logcat buffer still contains the dream's `ScreenSaverVolume`
and `SpotifyR4` lines and the application process has not been restarted, or if
the owner opens the music overlay during the same dream (or exports diagnostics
before the process dies). After the dream ends, the app process is later
replaced, or the TV reboots, the information needed to distinguish the failure
branches listed in Section 5 is not recoverable.

## 4. Survival of diagnostic information

| Mechanism | Dream ends | App process restarts | TV reboots | Overwrite / limits |
|---|---|---|---|---|
| logcat ring buffer (all tags above) | Survives | Survives (system-wide buffer) | Not retained | Fixed system buffer; heavy logging rotates old entries; `logcat -c` clears everything |
| `no_backup/screensaver-diagnostics.txt` (existing export) | Survives | Survives | Survives | Written only by the manual Export action; overwritten on each export; contains process-memory values that read "No requests this process" / "Not yet retrieved" if the process restarted first |
| Downloads export copy | Survives | Survives | Survives | Manual; not managed by the app |
| `shared_prefs/spotify_music.xml` | Survives | Survives | Survives | Current settings only (account name, playlist name/id, device name, enabled, shuffle, authorization date, renewal flag) |
| `shared_prefs/spotify_startup_volume.xml` | Survives | Survives | Survives | Only `maximum` and migration flag |
| `shared_prefs/video_rotation_v3.xml` | Survives | Survives | Survives | Bounded rotation/deferred/quarantine/span state (about 235 KB) |
| `server_contact_history`, SQLite rotation/inventory stores | Survives | Survives | Survives | Last contact time and rotation/smart/shuffle progress; not startup diagnostics |
| Process memory: `SpotifyAudio.lastStatus`, `lastMonitor`, `lastPlaylistDiscovery`, `lastDeviceDiscovery`, `SpotifyEvidence`, `SpotifySessionStatus`, `StartupAudioGate`, `StartupVolumeResult`, `VideoDiagnostics`, `VideoRotationDiagnostics.latest`, `PlaybackDiagnostics`, System Health `HealthHistory` | Service-scoped values lost; process statics remain only while the process lives | Lost | Lost | Evidence freshness 75 s; health check times are per Activity; `VideoDiagnostics` resets at each dream |

The app process was observed to remain alive between some dream sessions on the
Bravia, but that is not guaranteed and cannot be relied on for diagnosis.

## 5. Diagnostic gaps

G-1 **No persisted screensaver start record.** Start time exists only as a
logcat line without a timestamp in the message. There is no history of recent
startups and nothing survives a reboot.

G-2 **Start trigger is not recorded.** Test/continuous video modes are
identifiable through `VideoTestRequest`; an ordinary dream gives no signal. A
manual start from the app's "Start now" path, a TV-settings start and an
automatic idle start are indistinguishable to the service.

G-3 **Startup volume and playback-gate outcome are logcat-only.** The
`StartupVolumeResult` (outcome, original, target, settled, steps, receiver
override) and the gate decision are discarded at dream end. The startup-volume
preferences store only the configured maximum.

G-4 **Silent non-attempts.** If music is off, no playlist is selected or Spotify
is not paired, `begin()` does nothing and no line or record shows that music was
intentionally not attempted. Only the volume-gate refusal logs
(`PlaybackGate ... diagnostic=...`), and it is not stored.

G-5 **Failed automatic start leaves almost no durable evidence.** A failed
`START` records one throttled `SpotifyR4` category line; the human reason is
held only in memory and the on-screen panel is normally closed. There is no
retry after a failed start, so no later event will clarify it.

G-6 **Device availability is in-memory.** `lastDeviceDiscovery` is overwritten
by later operations and lost with the process. The System Health Spotify check
tests `/me/player` authorization, not whether the configured TV device is
present and controllable.

G-7 **Request and response are not separable.** `operation=START` covers profile
verification, playlist fetch/validation and the play request. HTTP status is
mapped to a category only; a 401 refresh retry and OkHttp connection retries are
invisible. The line cannot prove a `PUT /me/player/play` was actually sent.

G-8 **"Playback started" expires.** The first verification read is not stored;
evidence expires after 75 s; the 60 s monitor stops at dream end (and never
starts if target resolution or the request failed before `device`/`ownedUri`
were assigned).

G-9 **No retry history.** Verification reads, monitor recovery, token refresh
and rate-limit blocking are not counted or recorded.

G-10 **The exported diagnostic report is a single manual snapshot.** It is
overwritten on each export, requires a person to press the button at the right
moment, and mixes persistent settings with process-memory values that reset to
"No requests this process" / "Not yet retrieved".

G-11 **System Health has no startup record.** Its per-component history is
per-Activity memory; "Last check" and "Last success" are lost when the screen is
reopened and it never shows what happened at the last screensaver start.

G-12 **Retrieval is ad hoc.** The two existing PowerShell helpers live under
untracked `working_files` tied to specific builds, and one of them clears logcat
before capture, destroying the evidence DEF-027 needs.

Branches the diagnostics must eventually distinguish for DEF-027 (all exist in
current source): music disabled; no playlist selected; no stored authorization
or renewal required; startup-volume gate withheld automatic audio; device not
found, ambiguous or not controllable; selected playlist no longer available;
account identity changed; authorization rejected; rate limited; network/TLS/HTTP
failure; request accepted but playback paused, transferred or absent; manual or
external volume interference aborting startup volume.

## 6. Proposed smallest practical enhancement (for approval, not implemented)

Principle: one small, bounded, sanitized record written by the existing
dream/volume/Spotify flow at decision points that already exist, surfaced in the
existing System Health Spotify pane and the existing exported diagnostic report.
No new screen, no new logging pipeline, no second error taxonomy, no background
service, no cloud component.

### D1 - Bounded music-startup session history

- **Store:** one JSON array in `no_backup/startup-music-history.json`, written
  with `AtomicFile` (same pattern as `SpotifyAudio`). Maximum 20 sessions and
  24 KB; entries older than 30 days pruned; schema version field. Kept out of
  `shared_prefs` so settings and credential-adjacent files are untouched and
  `restore`/backup behaviour is unchanged (`no_backup/` is not backed up).
- **Record fields (fixed, sanitized, truncated; display names only):**
  `startedAt`, `endedAt`, `appVersion`, `buildCode`, `trigger`, `autostartEnabled`,
  `accountName`, `playlistName`, `renewalRequired`, `configuredPlayer`, volume
  `outcome`/`original`/`target`/`settled`/`steps`/`receiverOverride`/
  `allowAutomaticAudio`, gate `released`/`reason`, `target` (resolved device
  display name or the existing target-error text), `request` (phase, accepted or
  failed, `SpotifyIssue`, existing message), `verificationAttempts`,
  `monitorRecoveryAttempts`, `playbackObserved` (`playing`/`paused`/`no player`/
  `transferred`, time), `reason` (final existing message), `schemaVersion`.
  Each entry renders to roughly 400-600 bytes.
- **Write points (at most five per dream, no polling writes):** dream attach
  (create the entry); gate resolved; music start result; first meaningful
  playback observation; dream end (`endedAt` only). Writes are best-effort: any
  failure is swallowed and must never delay or block photographs, video, music
  or startup volume. No new periodic logging.
- **Reuse, do not duplicate:** `StartupVolumeOutcome`/`StartupVolumeResult`,
  `SpotifyOperation`, `SpotifyIssue`, `SpotifyRules.targetError` text, the
  existing `operationProblem` messages and the existing `SpotifyR4` category
  line. No second set of reason codes and no exception text or stack traces.
- **Privacy and safety:** never store access/refresh tokens, the relay key, the
  Immich key, pairing files, account id, device id, playlist id, URLs, request or
  response bodies, or the `spotify_music`/`immich_prefs`/`interactive_private`
  files. Messages are single-line, length-capped, and taken only from existing
  sanitized messages. The account is identified by display name only, matching
  what System Health already shows.
- **Detail added only where it resolves DEF-027:** the record separates a
  request that was not attempted from one that failed, and names the pipeline
  phase (profile, playlists/selection, target, play request, verification). That
  is the only new instrumentation the current code lacks; the values themselves
  already exist at those points.

### D1a - Start trigger, honestly bounded

- Values: `Test/continuous` (existing `VideoTestRequest`), `Settings Start now`
  (an in-memory marker with a short expiry, at most 60 s, set when
  `MainActivity.launchScreenSaver` launches the system Somnambulator and cleared
  when consumed), and `Normal (source not detectable)` otherwise.
- Do not infer "automatic" from TV idle: a remote or TV-settings manual start is
  indistinguishable from the idle start. `DreamService` exposes no start reason.
  If stronger evidence is later required, it can only come from read-only system
  logcat/`dumpsys dream` inspection outside the app; that is not proposed now.

### D2 - Surface in the existing interfaces (no new screen)

- **System Health -> Spotify details**: add rows for the most recent record:
  "Last screensaver start" (time, app version, trigger), "Startup volume"
  (outcome, settled, steps, receiver override), "Playback gate" (released or
  blocked, reason), "Music autostart at that start", "Account / playlist at
  that start", "Playback device", "Playback request" (phase and result),
  "Playback observed", "Reason", plus "Recent music startups" showing the last
  three to five entries compactly. Unrecorded values show "Not recorded"; a
  value inferred rather than observed is labelled as such. Live evidence rows
  keep their existing 75 s freshness behaviour.
- **Existing diagnostic report**: append the most recent record and the short
  history to `DiagnosticReport.create`, so "Full diagnostic report",
  "Export diagnostics", `no_backup/screensaver-diagnostics.txt` and the
  documented ADB retrieval path carry the same information without a new export
  mechanism.
- No change to the Spotify health check, `SpotifyR4` throttling, startup-volume
  behaviour or rotation stores.

### D3 - One read-only PowerShell retrieval script (optional, recommended)

- One maintained script, for example `tools/diagnostics/Get-ScreenSaverDiagnostics.ps1`,
  printing its own name/version; Windows PowerShell 5.1; starts with
  `Clear-Host`; parameters `-Tv '192.168.0.38:5555'` and `-OutputDirectory`.
- Reads only: package version from `dumpsys package`; the whitelisted
  `no_backup/startup-music-history.json` and `no_backup/screensaver-diagnostics.txt`
  through `run-as`; `logcat -d -v time -s ScreenSaverVolume SpotifyR4 ScreenSaverVideo ScreenSaverDiscovery`
  (never `-c`); the `STREAM_MUSIC` excerpt of `dumpsys audio`. Writes a
  timestamped local report; checks exit codes; makes no TV, Pi or settings
  change and never starts or stops the screensaver.
- Never reads or prints: `no_backup/spotify_account_*.enc`, `spotify_refresh.enc`,
  `spotify_relay.key`, `spotify_pair_*.json`, `shared_prefs/immich_prefs.xml`,
  `shared_prefs/interactive_private.xml`.

### Alternatives considered and not recommended

| Alternative | Why not the smallest practical option |
|---|---|
| Add logcat lines only | Lost at reboot, rotates, requires ADB; no on-TV answer; does not survive termination reliably |
| New rolling text log file | Duplicates logcat; unbounded growth risk; no consumer on the TV |
| New database or table | Overkill for a few hundred bytes per session; adds schema/migration risk |
| New diagnostics screen | Duplicates System Health and the existing export page |
| Store in `spotify_music` preferences | Mixes diagnostic history with account/settings data; a failure could disturb settings; backup rules would need review |
| Record every 60 s monitor poll | Storage growth without diagnostic value; bounded session outcomes are sufficient |
| Read `spotify_music.xml` directly from the retrieval script | Unnecessary if the sanitized record snapshots display names; avoids touching account identifiers |

## 7. How each DEF-027 question would be answered

| Question | Proposed source after approval |
|---|---|
| When the screensaver last started | `startedAt`, `appVersion`, `buildCode` in the latest record |
| Automatic or manual | `trigger` (`Test/continuous`, `Settings Start now`, or `Normal (source not detectable)`) |
| Spotify autostart enabled | `autostartEnabled` snapshot; current setting remains in Background Music |
| Spotify account selected, no credentials | `accountName` snapshot (display name only); no token or account id stored |
| Startup volume adjustment completed | `outcome` (`COMPLETE`, `MUTED`, `FIXED`, `ABORTED_*`, `FAILED`), `settled`, `steps`, `receiverOverride` |
| Playback gate released | `gate.released` and `gate.reason` |
| Playback device available | `target` (resolved device name or existing target-error text) |
| Request sent and response | `request.phase`, accepted/failed, `SpotifyIssue`, existing message |
| Playback actually started | `playbackObserved` plus time; first verification result retained |
| Retries and outcomes | `verificationAttempts`, `monitorRecoveryAttempts` (zero when a failed start was not retried) |
| Specific reason music failed | `reason` and `request`; "not attempted" states are explicit |

## 8. Capturing the next natural occurrence before any change

Read-only and without new code, the next occurrence can be captured as follows
(no step changes the TV, clears logcat or resets rotation history):

1. After music fails to start and the dream has been left, retrieve the buffered
   lines: `adb -s '192.168.0.38:5555' logcat -d -v time -s ScreenSaverVolume SpotifyR4 ScreenSaverDiscovery MyDreamService`
   (use a time-bounded window; do not run `logcat -c` first).
2. Note whether the Spotify overlay showed an error ("TV ... not found",
   "authorization expired or revoked", "unexpected response", "ask to wait", or
   the startup-volume notice) and the approximate wall-clock time.
3. Export diagnostics from Settings while the same app process is still alive;
   the report then still contains the process-memory Spotify lines.
4. Record the installed version/build and whether photographs and videos played.

The existing monitor script pattern
(`working_files/reports/R6_R10_INSTALL_20261218/Monitor-R6R10VideoRecovery.ps1`)
can be reused for a passive log capture without clearing buffers.

## 9. Owner decisions requested

1. **DEF-027 original report:** confirm the observed symptom, approximate date
   and installed build, and whether the next occurrence should be captured
   before any diagnostic change is implemented (recommended: yes; root cause is
   not yet established).
2. **D1 scope:** approve one bounded `no_backup/startup-music-history.json`
   store (20 sessions / 24 KB / 30 days) with the listed fields and at most five
   best-effort writes per dream. (Recommended.)
3. **D1a trigger values:** approve the honest three-value trigger (`Test/continuous`,
   `Settings Start now`, `Normal (source not detectable)`) rather than claiming
   automatic versus manual.
4. **D2 placement:** approve adding the rows to the existing System Health
   Spotify pane and the existing diagnostic report/export, with no new screen.
   (Recommended.)
5. **D3 script:** approve one maintained read-only PowerShell retrieval script
   under `tools/diagnostics/` with the stated whitelist. (Recommended; optional.)
6. **Build assignment:** if approved, state whether this is a new numbered build
   (for example R6-R11) or bundled with another approved change. No build or
   install is authorized by this report.

## 10. Acceptance criteria for the eventual implementation (proposed)

- After a normal startup, a failed startup (each testable branch), a dream end,
  an app process kill and a TV reboot, the System Health Spotify pane, the
  exported diagnostics and the retrieval script all answer the eleven questions
  for the most recent session, with explicit "Not recorded" where no observation
  existed.
- The history remains bounded (entries, bytes, age) and survives restart and
  reboot.
- No credential, token, relay key, API key, account id or device id appears in
  the store, the report, System Health or the script output.
- A storage-write failure never delays or blocks photographs, video, music,
  startup volume or the dream lifecycle.
- Existing host tests, Spotify rules/evidence tests, startup-volume/CEC tests and
  the video recovery suites continue to pass; new host tests cover record
  bounds, sanitization, credential exclusion, write-failure tolerance and
  answering each question from a synthetic record.
- Physical verification on the Sony Bravia is reported separately from host
  tests; nothing is claimed as accepted until the owner observes it.

## 11. Status

This document is the DEF-027 diagnostics investigation and proposal only. No
source, build, candidate, installation, device, Pi, settings or data change was
made. `docs/investigations/SPRINT_010_DEFECT_REGISTER.md` records DEF-027 as open
with this report as its current evidence. No commit or push was performed.

