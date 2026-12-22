# R6-R13 (54): Spotify monitoring and bounded recovery

Owner-approved consolidated corrective release after the 2026-12-21 Spotify interruption investigation
([DEF-030](../investigations/DEF_030_SPOTIFY_PLAYBACK_MONITORING_20261221.md)). Baseline is the final
R6-R12 release, commit `0addefe6f42ab2858f1c4779b8d6e5e1167f00b7`, versionCode 53, versionName
`2.10.2-r6-r12`. This candidate is versionCode 54, versionName `2.10.3-r6-r13`. The new defect was
registered as DEF-030 because DEF-014 is the historical storage-health item.

## Scope

Correct the existing Spotify playback monitoring and recovery inside `SpotifyMusicSession` and the
existing bounded startup history. Do not add a separate monitoring service, do not redesign the
Spotify architecture, and do not change the Raspberry Pi, Nginx or swap configuration. The original
cause of the Spotify stop remains unconfirmed; this release improves detection, bounded recovery and
evidence.

## Functional requirements

- **SPOT-01 Continuous monitoring.** Keep the 60 s normal interval; when a potential interruption is
  detected, perform a confirmation check about 15 s later. Monitor throughout the active screensaver
  session. Do not permanently terminate monitoring because Spotify reports a different device,
  different context or no active player; distinguish monitoring activity from recovery eligibility.
  Stop cleanly when the session ends. Prevent duplicate loops and overlapping requests.
- **SPOT-02 Interruption detection.** Distinguish normal playback, normal song transitions, paused
  playback, stopped/no active player, frozen playback progress, playback on another device, different
  playlist context, authentication failure, network/API failure and rate limiting. Include playback
  progress and track duration where available. Avoid false interruptions during buffering, track
  transitions, repeat playback and normal progress resets.
- **SPOT-03 Automatic recovery.** On a confirmed unexpected interruption: verify the session still
  requests music, the intended TV device, ownership of the expected playlist context, and the absence
  of conflicting playback. Issue a command only when the evidence supports safe recovery; verify that
  playback resumed and is progressing; record the outcome. Prefer resuming existing playback. A
  context restart is only attempted after Spotify reports no active player, with recent session
  ownership and the intended TV still available and no conflicting playback. Ambiguous ownership
  means no command.
- **SPOT-04 Recovery limits.** Maximum two automatic recovery attempts per screensaver session;
  minimum five minutes between attempts; an unsuccessful or unconfirmed recovery disables further
  automatic recovery for the session while monitoring continues. No repeated playlist restarts or
  transfers; no bypass of Spotify rate limits; no recovery commands during authorization renewal,
  unresolved network failures or conflicting operations.
- **SPOT-05 Respect owner actions.** Never override an intentional ScreenSaver overlay pause, music
  switched off, an account change, session end, playback on another device or a different playlist
  context. Suspend recovery eligibility for another device/context while continuing passive
  monitoring; never reclaim playback. Document that Spotify's API may not distinguish an intentional
  external pause from an unexpected interruption on the same device and playlist; favour conservative
  recovery where evidence is ambiguous.
- **SPOT-06 Monitoring reliability.** Recoverable exceptions must not silently terminate monitoring;
  record monitoring errors; safely reschedule after recoverable failures; pending callbacks must not
  restart monitoring after session termination; a busy operation must not permanently disable
  monitoring; keep Spotify API access serialized; stale responses from another session/account must
  not trigger recovery; honour `Retry-After`. Reuse the existing session architecture.

## Diagnostics and System Health

- Persist in the existing bounded `no_backup/startup-music-history.json` (20 sessions, 24 KB, 30 days):
  monitoring status, number of playback checks, last successful check, last observed playback state,
  confirmed interruptions with timestamps and classification, recovery eligibility/suppression
  reasons, recovery attempt count, timestamps and results, monitoring exceptions, API failures and
  rate-limit events, plus a bounded recent event history (10 events, ≤96 characters each). Existing
  record fields are reused where applicable; records remain backward compatible. No credentials,
  tokens or unnecessary personal account information are stored.
- Extend the existing System Health Spotify component details (same diagram, navigation and styling):
  authorization status, playback device, current observed playback state, monitoring status, normal
  interval, last playback check, monitored session duration, interruptions detected, recovery
  attempts, last interruption, last recovery result and the reason automatic recovery is suspended.
  Owner-friendly statuses include Monitoring normally, Confirming playback interruption, Attempting
  playback recovery, Playback successfully recovered, Recovery unsuccessful, Recovery suspended —
  another device is playing, Recovery suspended — music intentionally paused, Recovery limit reached
  and Waiting for Spotify API availability. Stale values are never shown as current; an intentional
  pause is not a failure. Existing authorization/connectivity health semantics are preserved and the
  additional information is included in the diagnostic export.

## Regression protection

Automatic/manual startup, startup volume and restoration, Spotify volume controls, account and
playlist selection, authorization/renewal, overlay controls, photo rotation, Smart photo selection,
video rotation, video duration, slow-motion endings, settings, System Health navigation and
Raspberry Pi services remain unchanged. No Pi, Nginx or swap changes.

## Verification boundary

Host unit tests (synthetic Spotify readings only; no live Spotify commands), the full host
regression, compilation, APK identity/signing verification and a short isolated emulator smoke
establish development evidence. Physical Sony Bravia acceptance — including an appropriately
simulated unexpected interruption, intentional pause, playback transfer, System Health and export
checks, and extended 30–60 minute operation — requires separate owner authorization. Do not install
or change TV/Pi data during candidate preparation. This candidate awaits independent review.

## Correction R1 (2026-12-22) — owner-authorized correction of the independent review findings

The independent Codex review of the original R6-R13 candidate returned FAIL (four findings plus test
coverage gaps). Correction R1 keeps the release identity (R6-R13, versionCode 54,
`2.10.3-r6-r13`) and corrects:

1. **Stale playback ownership (HIGH).** Immediately before any automatic recovery command, revalidate
   the active screensaver session, the Spotify account, music-enabled and playback-requested states,
   and obtain fresh Spotify playback evidence; verify the intended TV device and playlist context;
   suppress recovery when ownership is ambiguous or conflicting. For paused playback confirm the same
   owned TV and playlist remain eligible; for stalled playback confirm the interruption remains valid
   and ownership is unchanged; for no-player recovery verify target-device availability and obtain a
   fresh playback read confirming no active player has appeared. Stale asynchronous responses must
   not trigger commands after session termination, account change, music-off or intentional pause.
   Mitigate local lifecycle races without blocking the main UI thread. Document the unavoidable
   residual race between an external Spotify client changing playback and Spotify accepting a
   command; do not claim atomic ownership verification.
2. **Verify actual playback recovery (HIGH).** Do not declare recovery successful from a successful
   HTTP response or a single `is_playing=true` observation. Keep the attempt pending until bounded
   follow-up observations establish the correct playback device, the correct playlist context and
   advancing playback progress or a valid track transition; use a bounded confirmation period
   appropriate to Spotify startup and buffering. If recovery cannot be confirmed, record it as
   unconfirmed, disable further automatic recovery for the session and continue passive monitoring.
   Preserve two attempts maximum and five-minute minimum spacing.
3. **Ownership validity window (MEDIUM).** Replace the 30-minute previous-ownership window with a
   maximum of 120 seconds; invalidate ownership evidence immediately following conflicting playback
   device or playlist context, account change, intentional pause, music switched off or session
   termination; retain fresh device and playback verification before any context restart.
4. **System Health freshness (MEDIUM).** Clearly distinguish current monitoring information, stale
   monitoring information, monitoring stopped, screensaver session ended and monitoring information
   unavailable, reusing existing freshness conventions; prevent late asynchronous diagnostic writes
   from overwriting a session's terminal status; preserve bounded diagnostic storage and backward
   compatibility.
5. **Testing.** Add integration-level tests using mocked Spotify responses and controlled scheduling
   that exercise the actual recovery orchestration and session lifecycle (ownership changes before a
   command, another device during no-player verification, dream termination and account change during
   outstanding requests, intentional pause and music-off while recovery is pending, stale
   asynchronous responses, 120-second ownership expiry, ownership invalidation, command without
   advancing playback, advancing-progress and track-transition confirmation, confirmation timeout,
   continued monitoring after unsuccessful recovery, late diagnostic writes and stale System Health
   information). Retain initial test-failure evidence.

Scope restrictions unchanged: no changes to startup volume, photo/video rotation, slow-motion video,
Spotify account/authorization workflows beyond lifecycle safeguards, existing settings, Raspberry Pi
infrastructure, the normal 60-second monitoring cadence or the existing 15-second interruption
confirmation policy; no unrelated enhancements or additional monitoring services. Correction record:
[R6_R13_54_CORRECTION_R1.md](../testing/R6_R13_54_CORRECTION_R1.md).

## Correction R2 (2026-12-22) — owner-authorized correction of the Correction R1 re-review findings

The independent re-review of Correction R1 returned FAIL: original findings 2, 3 and 4 were closed;
finding 1 was partially closed (a local lifecycle change could still occur between the final state
check and the automatic command); three new findings were raised. Correction R2 keeps the release
identity (R6-R13, versionCode 54, `2.10.3-r6-r13`) and corrects:

1. **Recovery command lifecycle race (finding 1 remainder / new HIGH).** Coordinate local session
   termination, account changes, intentional pauses and music-off actions with automatic recovery
   command dispatch through one synchronization and command-dispatch boundary, without blocking the
   main UI thread and without relying on an additional state check alone. Distinguish preventable
   local lifecycle races, commands already dispatched before a lifecycle change, and unavoidable
   external Spotify API races; do not claim that a dispatched network command can always be
   cancelled or that Spotify provides atomic ownership verification. Prefer the smallest reliable
   correction.
2. **Late recovery-summary persistence (new MEDIUM).** Late asynchronous recovery results must not
   modify terminal session diagnostics; legitimate historical recovery evidence is preserved without
   presenting ended sessions as active.
3. **Testing.** Add deterministic integration tests that reproduce the exact remaining race
   conditions and the late-write defect, demonstrate failure against the affected implementation and
   pass after correction where practical, exercise the actual production command-dispatch and
   diagnostic-persistence paths, and retain the initial failure evidence. Preserve progress-based
   confirmation, the 120-second ownership window, System Health freshness, two attempts maximum,
   five-minute spacing and continued passive monitoring.
4. **Manifest count reporting.** Correct the Correction R1 handover count discrepancy (the R1 root
   manifest actually had 76 entries) in the Correction R2 records; the R1 candidate files are not
   modified.

Scope restrictions unchanged (no unrelated enhancements, new services or unnecessary architectural
complexity; no TV installation, live Spotify commands, Pi changes or unauthorized Git operations).
Correction record: [R6_R13_54_CORRECTION_R2.md](../testing/R6_R13_54_CORRECTION_R2.md).

## Release status (2026-12-22)

The original R6-R13 candidate and Correction R1 both failed independent review and must not be
installed. Correction R2 passed independent review and was installed; R6-R14 (55)
`2.10.4-r6-r14` carries the same Spotify monitoring/recovery source (plus the DEF-032 diagnostic
ordering correction) and is the installed, owner-accepted operational release. Individual Spotify
acceptance scenarios were not individually tested; operational acceptance was granted by the owner.
See the [R6-R14 release record](../testing/R6_R14_55_RELEASE.md).

