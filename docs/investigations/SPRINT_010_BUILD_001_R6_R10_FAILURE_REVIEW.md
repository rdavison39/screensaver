# R6-R10 video preparation and handoff failure-reason review (DEF-025)

Date: 2026-12-17. Scope: every preparation, handoff and playback failure reason that can
reach `MyDreamService.noteRotationFailure` for an automatic rotation reservation (or its
prefetch). Baseline: R6-R9 (50). Policy: `VideoRecoveryPolicy.kt`; wiring:
`MyDreamService.kt:874-898`; store: `VideoSpanStore.kt` (`markIncompatible`/`markDeferred`).

Existing recovery architecture preserved:
- **Infrastructure** (`infrastructureFailure`): global 5 s `VideoFailures.defer`, no asset
  failure count, no quarantine/deferral, no cycle proof or rollover.
- **Quarantine** (`quarantineFailure`): immediate persistent six-hour `markIncompatible`;
  excluded from `baseVideoCandidate`/eligible across sessions; expires for re-evaluation.
- **Bounded deferral** (`shouldDefer`, threshold 3): persistent 30-minute `markDeferred`
  after three asset failures; cycle rollover still requires every remaining fresh asset
  deferred plus a recent (10-minute) capability proof.
- **Replay/suite-only** outcomes never own an automatic rotation reservation and are
  excluded from automatic recovery state.
- **Untracked plans** (`failureAction(..., tracked = false)`; continuous/forced test plans
  have no rotation reservation) cannot alter rotation recovery state. `noteRotationFailure`
  also returns immediately when `plan.reservation == null` or the scope differs.

## Classification

### Infrastructure / service / transport / environment (global hold)

`service_unavailable`, `service_auth`, `service_endpoint`, `redirect_rejected`, `busy`,
`transport_timeout`, `vpn_unavailable`, `vpn_unverified`, `vpn_route`, `vpn_dns`,
`tls_unverified`, `route_unavailable`, `storage_unavailable`, `upstream_unavailable`,
`service_protocol`, `download_failed`, `cancelled`, `preparation_service_required`,
`preparation_service_error`, `network_error`, `stall`.

Sources and DEF-026 correction: `VideoPrepClient.transportFailureReason` maps socket/read/
call timeouts (`SocketTimeoutException`, `InterruptedIOException`) to `transport_timeout`,
not asset `timeout`; `responseFailureReason` maps HTTP 5xx (and 408) to infrastructure,
not `service_protocol`; `jobFailureReason` maps an unrecognised server job reason to
`service_protocol` (service-wide); `preparationWaitTimeoutReason` maps the client's bounded
preparation wait expiry to `transport_timeout`; `unexpectedFailureReason` maps clip I/O
exceptions to `download_failed` or transport infrastructure reasons. Clip HTTP failures
use `responseFailureReason`. `download_failed`, `service_protocol`, `cancelled`,
`network_error` (`VideoEnd.NETWORK`) and `stall` (`VideoEnd.STALL`) are service/connection
faults and hold globally without asset penalties. Server-reported job reason `timeout`
remains a confirmed asset-specific preparation timeout (bounded deferral, see below).
The exact asset/server origin of playback `network_error` and `stall` could not be
established statically; both now use the existing global hold rather than penalising
healthy assets.

Sources: `VideoPrepClient.kt` reasons/response/transport mappings (`vpn_*`, `tls_unverified`,
`route_unavailable`, `service_*`, `busy`, `storage_unavailable`, `upstream_unavailable`),
`VideoEnd.PREPARATION_REQUIRED`/`PREPARATION_SERVICE` codes. Newly classified gaps:
`service_endpoint`, `redirect_rejected`, `upstream_unavailable`, `preparation_service_error`
(previously could count asset failures without ever deferring or rolling safely), plus
DEF-026 transport/HTTP/service/protocol/connection paths above.

### Persistent quarantine (six hours) — confirmed measured/asset incompatibility

`below_minimum`, `shorter_than_cap`, `unsupported_container`, `video_stream_missing`,
`unsupported_video`.

Sources: measured handoff (`MyDreamService.openPreparedVideo` below-minimum),
`VideoShortPolicy.exclusion`/`VideoPlayback.selectStart` (short clip / duration),
`VideoPrepClient` unsupported container/stream reasons, ExoPlayer unsupported error
(`VideoEnd.UNSUPPORTED` after the existing normalization retry). Newly classified gaps:
`below_minimum` (DEF-025), `shorter_than_cap`, `unsupported_video`.

### Bounded deferral after three asset failures (30 minutes)

`input_budget`, `segment_validation_failed`, `segment_changed`, `media_process_failed`,
`timeout`, `asset_unavailable`, `range_unsupported`, `range_invalid`, `range_truncated`,
`source_geometry_unavailable`, `segment_unavailable`, `invalid_segment`, `prepare_timeout`,
`handoff_timeout`, `no_frame`, `player_error`, `prepare_error`, `seek_unavailable`,
`speed_unavailable`, `duration_unknown`.

Sources: server job failure reasons from `VideoPrepClient.jobFailureReason` (confirmed
asset-specific, including `timeout`/`input_budget`) and asset-specific handoff/playback
codes from `VideoEnd`. Previously only `segment_validation_failed`, `segment_changed`,
`media_process_failed` and `timeout` were deferrable. Newly classified gaps:
`input_budget` (DEF-025) plus the remaining asset-specific preparation/handoff/playback
reasons that could otherwise hold a fresh cycle-tail slot indefinitely. DEF-026 removed
`cancelled`, `service_protocol`, `download_failed`, `network_error` and `stall` from this
set because their production origins are service/connection-wide rather than asset-specific;
`transport_timeout` is distinct from the confirmed server job reason `timeout`.

### Replay / suite-only (never automatic rotation reservations)

`saved_segment_unavailable`, `fixture_unavailable`, `replay_start_unavailable`,
`replay_speed_unavailable`.

## Stall and circularity properties

- A repeated asset-specific failure after three attempts becomes deferred, so
  `fresh.all { it in deferred }` can be satisfied.
- A measured incompatible/short asset is excluded from eligible immediately for six hours,
  so it cannot hold a fresh slot; after expiry one further failure quarantines it again.
- Deferred/quarantined assets never enter `seen`; only measured presentation commits history.
- Stale or missing proof blocks rollover and requests the existing bounded background probe
  of an already-presented asset. A successful preparation (not presentation) supplies a
  fresh proof and allows rollover; a service outage leaves the cycle untouched.
- Continuous/forced testing bypasses rotation selection (no reservation) and therefore
  cannot quarantine, defer or advance automatic rotation history.
