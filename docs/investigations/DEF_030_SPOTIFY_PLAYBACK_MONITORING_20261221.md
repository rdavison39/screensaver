# DEF-030 — Spotify playback interruption investigation (2026-12-21)

Registered as **DEF-030** (the owner-reported "DEF-014" name collided with the historical storage-health
DEF-014; the original diagnostic file names are preserved). This is the sanitized tracked record of the
read-only investigation; the complete working copy with event-by-event offsets is
`working_files/reports/DEF014_SPOTIFY_INTERRUPTION_20261221/INVESTIGATION_REPORT.md`. Personal track
titles and account information are omitted here.

## Verified identity

- Repository `checkpoint/SPRINT_008_BUILD_002` at `0addefe6f42ab2858f1c4779b8d6e5e1167f00b7`
  (tag `v2.10.2-r6-r12`). Installed TV application from the diagnostic: `ca.thedavisons.screensaver`
  **versionCode 53, `2.10.2-r6-r12`** — the assignment's "R6-R5 (46)" assumption was incorrect.
- Spotify TV app `com.spotify.tv.android` 9.2.10.3040 (pid 9715).
- Diagnostics inspected: `screensaver-DEF014-20261221-164850.zip` (logcat, media session, audio,
  AudioFlinger, processes, packages, dream state, filtered events) and
  `screensaver-DEF014-Pi-20261221-165324.txt`.

## Findings (all times TV local, EST)

1. **ScreenSaver session (confirmed):** automatic dream start 16:31:42.6; startup `STREAM_MUSIC`
   reduction by the app from ~59 in guarded steps (observed to index 44 at 16:31:53); Spotify start
   request reached the TV app ~16:31:55.5; Spotify requested audio focus 16:31:56.083 and played
   tracks of 197.813 s, 213.409 s and 219.493 s with normal ~3.4–3.5 s buffering transitions at
   track ends (16:35:13, 16:38:47).
2. **Stop (confirmed, Spotify-owned):** at 16:42:10.860 the Spotify MediaSession changed to
   `state=0` (NONE) at position 202.571 s of the 219.493 s track (about 17 s before the natural
   end). At 16:42:10.991–11.027 the Spotify process paused, stopped and released its AudioFlinger
   player (`piid:399`), and at 16:42:11.042 Spotify itself called `abandonAudioFocus`. No other app
   requested or held audio focus on 2026-12-21 during the session; the focus stack was empty at the
   16:48:55 capture.
3. **No ScreenSaver command (confirmed by evidence):** the app's `SpotifyR4` operation log shows only
   four READ operations (16:39:53.806, 16:40:53.771, 16:41:53.794, 16:42:53.804), all accepted, and no
   CONTROL/START/PLAY request. The dream stayed active (video/photo rotation continued every
   ~15–30 s through 16:48:51), no volume change, no media-key/remote pause, no network change, no app
   crash or kill, and the music overlay was not open (video presentation would have been suspended).
   Every app pause path requires dream exit, an open overlay with a remote OK press, a failed start,
   an account switch or "Music off".
4. **No automatic resume (confirmed):** the Spotify TV app never returned to PLAYING. It kept
   advancing its local metadata on schedule while stopped (next track at 16:42:31.321, position
   449 ms; following track at 16:45:52.314, position 394 ms; frozen at 394 ms at 16:48:55 with no
   audio focus and no active AudioFlinger track).

5. **Monitoring/recovery gap (confirmed in code and logs):** the 60 s monitor's last read was
   16:42:53.804 (about 42 s after the stop); no further READ/CONTROL or Spotify-worker activity
   occurred for the rest of the dream (Android `chatty` line drops affect 16:31–16:42, but there were
   none after 16:42:30 and the app's own logs continued to 16:48:51). `SpotifyMusicSession` has a
   silent permanent stop when `/me/player` returns a player that is not the owned device+playlist
   context, never recovers when no active player is returned, requires two consecutive owned-paused
   reads, allows one recovery per dream, has no progress/stall detection, and reschedules only at
   the end of its Runnable. The exact branch at 16:42:53 is not provable because the Web API response
   and the in-memory monitor text were not captured.
6. **Excluded or unlikely causes:** ScreenSaver-issued pause/stop (excluded); audio-focus conflict
   (excluded); playlist/queue exhaustion or Spotify API error (not supported; context metadata kept
   advancing); authorization failure (no evidence; the app's read at 16:42:53 succeeded); network
   interruption (no connectivity events; not provable for Spotify's own connections); R6-R4 overlay
   or R6-R5 intelligent slow motion (video is muted with `handleAudioFocus=false` and the audio track
   disabled; many video/photo transitions occurred without effect; R6-R12's SpotifyMusicSession
   diff vs R6-R10 is diagnostics-only). **Unverified hypothesis:** a Spotify Connect/device transfer
   (possibly involving the owner's iPhone) would also explain a stopped TV player and monitoring
   ceasing; it cannot be confirmed from TV logs and the TV app's continuing internal track clock
   argues for a local audio-output failure. Owner-side Spotify account device history around 16:42
   would settle this.
7. **Raspberry Pi:** authorization relay active since 2026-12-15 (0 restarts, no journal entries),
   mail service active, containers healthy, `screensaver-health` snapshots every minute, 4.1 GiB RAM
   available. Playback/token refresh go directly from the TV to Spotify and do not use the Pi.
   `nginx.service` is failed and swap is 507/511 MiB — neither is in the playback path; both are
   separate housekeeping observations, not a cause and not changed by R6-R13.

## Evidence caveat

Android `chatty` dropped the app's own log lines through 16:31–16:42 (including the Spotify worker
thread), so startup, volume-gate and early monitor lines are missing from the capture because of
throttling, not because the code did not run. R6-R13 persists the monitoring evidence in the bounded
startup history so future occurrences survive logcat truncation.

## Corrective work

R6-R13 (54) `2.10.3-r6-r13` candidate implements the approved SPOT-01…SPOT-06 monitoring and
bounded-recovery improvements in the existing session (no separate service, no architecture
redesign, Pi untouched). See [R6-R13 requirements](../requirements/SPRINT_013_BUILD_001_R6_R13.md)
and [R6-R13 traceability](../testing/SPRINT_013_BUILD_001_R6_R13_TRACEABILITY.md).

**Independent review outcome (2026-12-21):** the Codex independent review of the original R6-R13
candidate `R6_R13_CANDIDATE-20261221-182436` returned **FAIL — do not install** (candidate integrity
passed; implementation correctness did not). Four findings remained: stale playback ownership before
an automatic recovery command, recovery declared successful without observed progress, a 30-minute
no-player ownership window, and System Health freshness/late-write handling; plus insufficient
integration-level test coverage. **Correction R1** (same release R6-R13/54, versionCode 54,
`2.10.3-r6-r13`) corrects those findings: fresh revalidation before every recovery command, bounded
progress-confirmed recovery verification, a 120-second ownership validity window with invalidation,
explicit System Health freshness/terminal-status handling, and integration-level orchestration tests
with mocked Spotify responses and controlled scheduling. Record:
[`R6_R13_54_CORRECTION_R1.md`](../testing/R6_R13_54_CORRECTION_R1.md). The original candidate remains
preserved and must not be installed; the production TV remains R6-R12 (53).

**Correction R1 re-review outcome (2026-12-22):** the independent re-review of Correction R1 returned
**FAIL — do not install Correction R1** as well. Original findings 2, 3 and 4 were closed; finding 1
was partially closed (a local lifecycle change could still interleave between the final state check
and the automatic command, with the attempt record written in that interval); a new MEDIUM finding
showed late recovery-summary writes could still mutate a terminal session; a LOW documentation count
mismatch was noted. **Correction R2** (same release R6-R13/54, versionCode 54, `2.10.3-r6-r13`)
adds a local lifecycle / command-dispatch gate in `SpotifyPlaybackMonitor` used by every session
lifecycle transition, moves the committed attempt/monitor record inside that gate, orders the
session-end marker after the gate-protected `stopped` transition, adds terminal guards to the
persisted recovery summary, qualifies an ended session's pending recovery request, corrects the
manifest count reporting and adds 12 integration tests (including four real two-thread boundary
races and late-write tests with retained initial failures). Record:
[`R6_R13_54_CORRECTION_R2.md`](../testing/R6_R13_54_CORRECTION_R2.md). The original candidate and
Correction R1 candidate remain preserved and must not be installed; the production TV remains
R6-R12 (53).

**Release and acceptance outcome (2026-12-22):** Correction R2 was independently reviewed PASS, was
installed on the Sony Bravia, and was superseded as the installed build by R6-R14 (55)
`2.10.4-r6-r14`, which carries the same Spotify monitoring/recovery source plus the DEF-032
diagnostic-ordering correction and is the installed, owner-accepted operational release. The owner
confirmed sound and volume control working and granted operational acceptance at release closeout.
Individual Spotify acceptance scenarios (startup playback, recovery on interruption, owner pause
suppression, System Health Spotify rows) were not individually tested or reported and are recorded as
unmeasured under owner operational acceptance. See the
[R6-R14 release record](../testing/R6_R14_55_RELEASE.md).

