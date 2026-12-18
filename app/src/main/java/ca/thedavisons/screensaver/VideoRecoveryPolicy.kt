package ca.thedavisons.screensaver

import kotlin.random.Random

internal data class VideoRecoveryDecision(val reservation: VideoReservation?, val probeNeeded: Boolean)

internal enum class VideoRecoveryAction { IGNORED, INFRASTRUCTURE, QUARANTINE, DEFER, RETRY }

/** The dream uses this decision for both selection and reservation revalidation. */
internal object VideoRecoveryPolicy {
    private const val PROOF_MS = 10*60_000L
    private const val DEFER_THRESHOLD = 3
    // Service, transport and environment-wide faults: pause automatic playback without penalising assets or committing a cycle.
    // transport_timeout is a client/transport timeout, not a confirmed server job failure reason; timeout below is the server-reported asset job reason.
    private val infrastructureFailures = setOf("service_unavailable", "service_auth", "service_endpoint",
        "redirect_rejected", "busy", "transport_timeout", "vpn_unavailable", "vpn_unverified", "vpn_route",
        "vpn_dns", "tls_unverified", "route_unavailable", "storage_unavailable", "upstream_unavailable",
        "service_protocol", "download_failed", "cancelled", "preparation_service_required",
        "preparation_service_error", "network_error", "stall")
    // Confirmed measured/asset incompatibility: persist a bounded six-hour quarantine across dream sessions.
    private val quarantineFailures = setOf("below_minimum", "shorter_than_cap", "unsupported_container",
        "video_stream_missing", "unsupported_video")
    // Asset-specific preparation/handoff/playback faults: bounded 30-minute deferral after three failures.
    // Replay-only and suite-only outcomes (saved_segment_unavailable, fixture_unavailable,
    // replay_start_unavailable, replay_speed_unavailable) never hold an automatic rotation reservation.
    private val deferredFailures = setOf("input_budget", "segment_validation_failed", "segment_changed",
        "media_process_failed", "timeout", "asset_unavailable", "range_unsupported", "range_invalid",
        "range_truncated", "source_geometry_unavailable", "segment_unavailable", "invalid_segment",
        "prepare_timeout", "handoff_timeout", "no_frame", "player_error", "prepare_error",
        "seek_unavailable", "speed_unavailable", "duration_unknown")

    fun proofRecent(proofAt: Long?, now: Long): Boolean =
        proofAt != null && proofAt > 0L && now >= proofAt && now-proofAt <= PROOF_MS

    fun infrastructureFailure(reason: String?): Boolean = reason != null && reason in infrastructureFailures

    fun quarantineFailure(reason: String?): Boolean = reason != null && reason in quarantineFailures

    fun shouldDefer(reason: String?, failures: Int): Boolean = reason != null && failures >= DEFER_THRESHOLD &&
        reason in deferredFailures

    /** Continuous/forced plans own no rotation reservation, so only automatic reservations can change recovery state. */
    fun failureAction(reason: String?, failures: Int, tracked: Boolean = true): VideoRecoveryAction = when {
        !tracked -> VideoRecoveryAction.IGNORED
        infrastructureFailure(reason) -> VideoRecoveryAction.INFRASTRUCTURE
        quarantineFailure(reason) -> VideoRecoveryAction.QUARANTINE
        shouldDefer(reason, failures) -> VideoRecoveryAction.DEFER
        else -> VideoRecoveryAction.RETRY
    }

    fun canRoll(rotation: VideoRotation, eligible: Set<String>, deferred: Set<String>,
                inventoryReady: Boolean, proofAt: Long?, now: Long): Boolean {
        if (!inventoryReady) return false
        val fresh=eligible.filterNot { it in rotation.seen }
        return fresh.isEmpty() || fresh.all { it in deferred } && proofRecent(proofAt,now)
    }

    fun select(rotation: VideoRotation, eligible: Set<String>, unavailable: Set<String>,
               held: Set<String>, deferred: Set<String>, inventoryReady: Boolean,
               proofAt: Long?, now: Long, random: Random): VideoRecoveryDecision {
        val fresh=eligible.filterNot { it in rotation.seen }
        val reservation=rotation.select(eligible,unavailable,held,random,
            canRoll(rotation,eligible,deferred,inventoryReady,proofAt,now),deferred)
        val probeNeeded=reservation==null && inventoryReady && fresh.isNotEmpty() &&
            fresh.all { it in deferred } && fresh.none { it in held } &&
            !proofRecent(proofAt,now) &&
            eligible.any { it in rotation.seen && it !in unavailable && it !in deferred }
        return VideoRecoveryDecision(reservation,probeNeeded)
    }
}

/** Applies one tracked automatic rotation failure to shared in-memory and persistent recovery state. */
internal class VideoRotationRecovery(
    private val failures: VideoFailures,
    private val store: VideoSpanStore
) {
    fun record(id: String, reason: String?, elapsedNow: Long, wallNow: Long, tracked: Boolean = true): VideoRecoveryAction {
        if (!tracked) return VideoRecoveryPolicy.failureAction(reason, 0, tracked = false)
        if (VideoRecoveryPolicy.infrastructureFailure(reason)) {
            failures.defer(elapsedNow)
            return VideoRecoveryPolicy.failureAction(reason, 0, tracked = true)
        }
        val count = failures.reject(id, elapsedNow)
        val action = VideoRecoveryPolicy.failureAction(reason, count, tracked = true)
        when (action) {
            VideoRecoveryAction.QUARANTINE -> store.markIncompatible(id, wallNow)
            VideoRecoveryAction.DEFER -> store.markDeferred(id, wallNow)
            else -> {}
        }
        return action
    }
}
