package ca.thedavisons.screensaver

import android.content.SharedPreferences
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.VideoScope
import java.io.IOException
import java.io.InterruptedIOException
import java.lang.reflect.Proxy
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class R6R10VideoRecoveryTest {
    private fun key(n: Int) = n.toString(16).padStart(64, '0')

    private val syntheticScope = VideoScope(ImmichAuthConfig("https://example.invalid", "synthetic"), null, false)

    private fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        val loader = SharedPreferences::class.java.classLoader
        editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
            when (method.name) {
                "putString" -> { values[args!![0] as String] = args[1]!!; editor }
                "remove" -> { values.remove(args!![0] as String); editor }
                "apply" -> null
                "commit" -> true
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString", "getLong" -> values[args!![0] as String] ?: args[1]
                "contains" -> values.containsKey(args!![0] as String)
                "edit" -> editor
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences
    }

    /** Mirrors MyDreamService.noteRotationFailure: same policy actions and persistent stores. */
    private inner class Harness(
        val values: MutableMap<String, Any>,
        val failures: VideoFailures = VideoFailures()
    ) {
        val store = VideoSpanStore(preferences(values)).also { it.activate(syntheticScope) }

        private val recovery = VideoRotationRecovery(failures, store)

        fun eligible(rawIds: Collection<String>, now: Long): Set<String> =
            rawIds.filterNot { store.incompatible(it, now) }.map(store::asset).toSet()

        fun fail(rawId: String, reason: String?, elapsed: Long, wall: Long, tracked: Boolean = true): VideoRecoveryAction =
            recovery.record(rawId, reason, elapsed, wall, tracked)
    }

    @Test fun allSevenCurrentCycleTailAssetsResolveWithoutPrematureHistory() {
        val h = Harness(mutableMapOf())
        val seen = (0 until 1107).map(::key)
        val tailIds = listOf("short-a", "short-b", "short-c", "short-d",
            "input-budget", "segment-invalid", "timeout-asset")
        val tail = tailIds.associateWith(h.store::asset)
        val all = seen.toSet() + tail.values
        assertEquals(1114, all.size)
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        var elapsed = 1_000L
        var wall = System.currentTimeMillis()
        fun failThree(id: String, reason: String) {
            repeat(3) { index ->
                val action = h.fail(id, reason, elapsed, wall)
                elapsed += 30_000L
                wall += 30_000L
                assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
            }
        }
        val belowReason = VideoEnd.BELOW_MINIMUM.code
        val budgetReason = VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"input_budget"}"""))
        val segmentReason = VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"segment_validation_failed"}"""))
        val timeoutReason = VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"timeout"}"""))
        assertEquals("below_minimum", belowReason)
        assertEquals("input_budget", budgetReason)
        assertEquals("segment_validation_failed", segmentReason)
        assertEquals("timeout", timeoutReason)
        for (id in tailIds.take(4)) {
            assertEquals(VideoRecoveryAction.QUARANTINE, h.fail(id, belowReason, elapsed, wall))
            elapsed += 30_000L
            wall += 30_000L
            assertTrue(h.store.incompatible(id, wall))
        }
        failThree("input-budget", budgetReason)
        failThree("segment-invalid", segmentReason)
        failThree("timeout-asset", timeoutReason)

        // Failures and reservations never record presentations or alter existing history.
        assertEquals(2, rotation.cycle)
        assertEquals(1107, rotation.seen.size)
        assertEquals(seen.toSet(), rotation.seen.toSet())
        assertTrue(tail.values.none { it in rotation.seen })

        val quarantined = tailIds.take(4).map { tail.getValue(it) }.toSet()
        val eligible = all - quarantined
        val deferred = h.store.deferredAssets(wall)
        val remainingFresh = eligible - rotation.seen
        assertEquals(setOf(tail.getValue("input-budget"), tail.getValue("segment-invalid"),
            tail.getValue("timeout-asset")), remainingFresh)
        assertTrue(remainingFresh.all { it in deferred })

        val stale = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, null, elapsed, Random(1))
        assertNull(stale.reservation)
        assertTrue(stale.probeNeeded)
        assertEquals(1107, rotation.seen.size)
        assertEquals(2, rotation.cycle)

        val proofAt = elapsed - 500L
        val rollover = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, proofAt, elapsed + 1, Random(2))
        assertNotNull(rollover.reservation)
        assertTrue(rollover.reservation!!.newCycle)
        assertTrue(rollover.reservation!!.asset in seen.toSet())
        assertFalse(rollover.probeNeeded)
        assertEquals(1107, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        assertTrue(rotation.valid(rollover.reservation!!, eligible, true, deferred))

        rotation.present(rollover.reservation!!)
        assertEquals(3, rotation.cycle)
        assertEquals(setOf(rollover.reservation!!.asset), rotation.seen)
        assertTrue(tail.values.none { it in rotation.seen })

        val next = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, proofAt, elapsed + 2, Random(3)).reservation
        assertNotNull(next)
        assertFalse(next!!.newCycle)
        assertNotEquals(rollover.reservation!!.asset, next.asset)
        assertFalse(next.asset in deferred)
    }

    @Test fun belowMinimumQuarantinePersistsAcrossDreamSessionsAndDoesNotResetHistory() {
        val values = mutableMapOf<String, Any>()
        val first = Harness(values)
        first.store.recheckCompatibility("2.10.0-dev1-r6-r7")
        first.store.present(VideoReservation(first.store.asset("seen-1"), false, false))
        first.store.present(VideoReservation(first.store.asset("seen-2"), false, false))
        val historySeen = first.store.rotation().seen.toSet()
        val historyCycle = first.store.rotation().cycle
        val historyLast = first.store.rotation().last
        val cycleKey = values.keys.first { it.startsWith("cycle:") }
        val cycleBefore = values[cycleKey]
        val wall = System.currentTimeMillis() - 1_000L
        assertEquals(VideoRecoveryAction.QUARANTINE, first.fail("short-tail", "below_minimum", 1_000L, wall))
        assertEquals(cycleBefore, values[cycleKey])

        val second = Harness(values)
        assertEquals(historySeen, second.store.rotation().seen)
        assertEquals(historyCycle, second.store.rotation().cycle)
        assertEquals(historyLast, second.store.rotation().last)
        assertTrue(second.store.incompatible("short-tail", wall + 1))
        val eligible = second.eligible(listOf("seen-1", "seen-2", "short-tail", "other-fresh"), wall + 1)
        assertFalse(second.store.asset("short-tail") in eligible)
        assertTrue(second.store.asset("other-fresh") in eligible)
        val choice = second.store.rotation().select(eligible, emptySet(), emptySet(), Random(1), true, emptySet())
        assertNotNull(choice)
        assertEquals(second.store.asset("other-fresh"), choice!!.asset)
        assertFalse(choice.newCycle)

        second.store.recheckCompatibility("2.10.0-dev1-r6-r7")
        assertTrue(second.store.incompatible("short-tail", wall + 1))
        val expiredAt = wall + 6 * 60 * 60_000L
        assertFalse(second.store.incompatible("short-tail", expiredAt))
        val eligibleAfter = second.eligible(listOf("seen-1", "seen-2", "short-tail", "other-fresh"), expiredAt)
        assertTrue(second.store.asset("short-tail") in eligibleAfter)

        val third = Harness(values)
        assertEquals(VideoRecoveryAction.QUARANTINE, third.fail("short-tail", "below_minimum", 1_000L, expiredAt))
        assertTrue(third.store.incompatible("short-tail", expiredAt + 1))
    }

    @Test fun inputBudgetDefersOnlyAfterThreeFailuresAndExpires() {
        assertFalse(VideoRecoveryPolicy.infrastructureFailure("input_budget"))
        assertFalse(VideoRecoveryPolicy.quarantineFailure("input_budget"))
        for (failures in 0..2) assertFalse(VideoRecoveryPolicy.shouldDefer("input_budget", failures))
        assertTrue(VideoRecoveryPolicy.shouldDefer("input_budget", 3))
        assertEquals(VideoRecoveryAction.RETRY, VideoRecoveryPolicy.failureAction("input_budget", 2))
        assertEquals(VideoRecoveryAction.DEFER, VideoRecoveryPolicy.failureAction("input_budget", 3))

        val values = mutableMapOf<String, Any>()
        val h = Harness(values)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 1_000L
        for (index in 1..3) {
            val action = h.fail("budget-tail", "input_budget", elapsed, wall + index)
            elapsed += 30_000L
            assertEquals(if (index < 3) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
            assertEquals(index == 3, h.store.asset("budget-tail") in h.store.deferredAssets(wall + index + 1))
        }
        val markedAt = wall + 3
        val reopened = Harness(values)
        assertTrue(reopened.store.asset("budget-tail") in reopened.store.deferredAssets(markedAt + 1))
        assertTrue(reopened.store.deferredAssets(markedAt + 30 * 60_000L + 1).isEmpty())
        assertFalse(VideoRecoveryPolicy.shouldDefer("input_budget", 2))
    }

    @Test fun mixedQuarantinedAndDeferredTailRollsOverOnlyWithRecentProof() {
        val h = Harness(mutableMapOf())
        val seen = (0 until 12).map(::key)
        val tailIds = listOf("short-tail", "unsupported-tail", "budget-tail", "timeout-tail")
        val tail = tailIds.associateWith(h.store::asset)
        val all = seen.toSet() + tail.values
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        var elapsed = 5_000_000L
        var wall = System.currentTimeMillis()
        assertEquals(VideoRecoveryAction.QUARANTINE, h.fail("short-tail", "below_minimum", elapsed, wall))
        elapsed += 20_000L; wall += 20_000L
        assertEquals(VideoRecoveryAction.QUARANTINE, h.fail("unsupported-tail", "unsupported_video", elapsed, wall))
        elapsed += 20_000L; wall += 20_000L
        repeat(3) { index ->
            val action = h.fail("budget-tail", "input_budget", elapsed, wall)
            elapsed += 20_000L; wall += 20_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        repeat(3) { index ->
            val action = h.fail("timeout-tail", "timeout", elapsed, wall)
            elapsed += 20_000L; wall += 20_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        val quarantined = setOf(tail.getValue("short-tail"), tail.getValue("unsupported-tail"))
        val eligible = all - quarantined
        val deferred = h.store.deferredAssets(wall)
        assertEquals(setOf(tail.getValue("budget-tail"), tail.getValue("timeout-tail")), deferred)
        assertEquals(12, rotation.seen.size)
        assertEquals(2, rotation.cycle)

        for (proof in listOf(null, elapsed - 10 * 60_000L - 1L)) {
            val held = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
                true, proof, elapsed, Random(1))
            assertNull(held.reservation)
            assertTrue(held.probeNeeded)
            assertEquals(12, rotation.seen.size)
            assertEquals(2, rotation.cycle)
        }
        val rollover = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, elapsed - 10 * 60_000L, elapsed, Random(2)).reservation
        assertNotNull(rollover)
        assertTrue(rollover!!.newCycle)
        assertTrue(rollover.asset in seen.toSet())
        assertEquals(12, rotation.seen.size)
        rotation.present(rollover)
        assertEquals(3, rotation.cycle)
        assertEquals(setOf(rollover.asset), rotation.seen)
        assertTrue(tail.values.none { it in rotation.seen })
    }

    @Test fun quarantineAndDeferralExpiryReEvaluatesWithoutIndefiniteStall() {
        val values = mutableMapOf<String, Any>()
        val h1 = Harness(values)
        val seen = (0 until 6).map(::key)
        val shortAsset = h1.store.asset("short-tail")
        val budgetAsset = h1.store.asset("budget-tail")
        val all = seen.toSet() + setOf(shortAsset, budgetAsset)
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 1_000L
        assertEquals(VideoRecoveryAction.QUARANTINE, h1.fail("short-tail", "below_minimum", elapsed, wall))
        elapsed += 20_000L
        repeat(3) { index ->
            val action = h1.fail("budget-tail", "input_budget", elapsed, wall + 10 + index)
            elapsed += 20_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        val markedDeferral = wall + 12
        assertEquals(setOf(budgetAsset), h1.eligible(listOf("short-tail", "budget-tail"), wall + 20))
        assertEquals(setOf(budgetAsset), h1.store.deferredAssets(markedDeferral + 1))

        // After both bounded expiries, the same fresh assets are tried again rather than stalling.
        val expiredWall = markedDeferral + 6 * 60 * 60_000L
        val h2 = Harness(values)
        assertFalse(h2.store.incompatible("short-tail", expiredWall))
        assertTrue(h2.store.deferredAssets(expiredWall).isEmpty())
        val eligibleAgain = h2.eligible(listOf("short-tail", "budget-tail"), expiredWall)
        assertEquals(setOf(shortAsset, budgetAsset), eligibleAgain)
        assertEquals(setOf(shortAsset, budgetAsset), eligibleAgain - rotation.seen)
        assertEquals(VideoRecoveryAction.QUARANTINE,
            h2.fail("short-tail", "below_minimum", 5_000L, expiredWall + 1))
        var retryElapsed = 50_000L
        repeat(3) { index ->
            val action = h2.fail("budget-tail", "input_budget", retryElapsed, expiredWall + 10 + index)
            retryElapsed += 20_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        val reEligible = seen.toSet() + h2.eligible(listOf("short-tail", "budget-tail"), expiredWall + 20)
        val reDeferred = h2.store.deferredAssets(expiredWall + 20)
        assertEquals(setOf(budgetAsset), reEligible - rotation.seen)
        assertEquals(setOf(budgetAsset), reDeferred)
        val rolled = VideoRecoveryPolicy.select(rotation, reEligible, emptySet(), emptySet(), reDeferred,
            true, retryElapsed, retryElapsed + 1, Random(4)).reservation
        assertNotNull(rolled)
        assertTrue(rolled!!.newCycle)
        assertEquals(6, rotation.seen.size)
        assertEquals(2, rotation.cycle)
    }

    @Test fun recentAndStaleCapabilityProofBreaksCircularDependencyWithoutPlayback() {
        val now = 5_000_000L
        assertFalse(VideoRecoveryPolicy.proofRecent(null, now))
        assertFalse(VideoRecoveryPolicy.proofRecent(0L, now))
        assertFalse(VideoRecoveryPolicy.proofRecent(now + 1L, now))
        assertFalse(VideoRecoveryPolicy.proofRecent(now - 10 * 60_000L - 1L, now))
        assertTrue(VideoRecoveryPolicy.proofRecent(now - 10 * 60_000L, now))
        assertTrue(VideoRecoveryPolicy.proofRecent(now - 1L, now))

        val seen = (0 until 20).map(::key)
        val fresh = (20 until 23).map(::key).toSet()
        val eligible = seen.toSet() + fresh
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val deferred = fresh
        for (proof in listOf(null, now - 10 * 60_000L - 1L)) {
            val held = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
                true, proof, now, Random(1))
            assertNull(held.reservation)
            assertTrue(held.probeNeeded)
            assertEquals(20, rotation.seen.size)
            assertEquals(2, rotation.cycle)
        }
        // A successful background preparation of an already-seen asset supplies proof; playback/presentation is not required first.
        val proved = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, now + 10L, now + 11L, Random(2))
        assertNotNull(proved.reservation)
        assertTrue(proved.reservation!!.newCycle)
        assertTrue(proved.reservation!!.asset in seen.toSet())
        assertFalse(proved.probeNeeded)
        assertEquals(20, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        rotation.present(proved.reservation!!)
        assertEquals(3, rotation.cycle)
        assertEquals(setOf(proved.reservation!!.asset), rotation.seen)
    }

    @Test fun unavailablePreparationServiceHoldsRotationAndRecovers() {
        val infrastructure = listOf("service_unavailable", "service_auth", "service_endpoint",
            "redirect_rejected", "busy", "transport_timeout", "vpn_unavailable", "vpn_unverified", "vpn_route",
            "vpn_dns", "tls_unverified", "route_unavailable", "storage_unavailable", "upstream_unavailable",
            "service_protocol", "download_failed", "cancelled", "preparation_service_required",
            "preparation_service_error", "network_error", "stall")
        for (reason in infrastructure) {
            assertTrue(VideoRecoveryPolicy.infrastructureFailure(reason))
            assertFalse(VideoRecoveryPolicy.quarantineFailure(reason))
            assertFalse(VideoRecoveryPolicy.shouldDefer(reason, 5))
            assertEquals(VideoRecoveryAction.INFRASTRUCTURE, VideoRecoveryPolicy.failureAction(reason, 5))
            assertEquals(VideoRecoveryAction.IGNORED, VideoRecoveryPolicy.failureAction(reason, 5, tracked = false))
        }
        val h = Harness(mutableMapOf())
        val seen = (0 until 8).map(::key)
        val freshIds = listOf("fresh-a", "fresh-b")
        val fresh = freshIds.map(h.store::asset).toSet()
        val all = seen.toSet() + fresh
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 1_000L
        for (id in freshIds) {
            assertEquals(VideoRecoveryAction.INFRASTRUCTURE, h.fail(id, "service_unavailable", elapsed, wall))
            elapsed += 1_000L
        }
        assertTrue(h.store.deferredAssets(wall).isEmpty())
        assertTrue(freshIds.none { h.store.incompatible(it, wall + 100) })
        assertFalse(h.failures.automaticAllowed(elapsed))
        assertTrue(h.failures.automaticAllowed(elapsed + 5_000L))
        val held = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(), emptySet(),
            true, null, wall, Random(1))
        assertNotNull(held.reservation)
        assertFalse(held.reservation!!.newCycle)
        assertTrue(held.reservation!!.asset in fresh)
        assertFalse(held.probeNeeded)
        assertEquals(8, rotation.seen.size)
        assertEquals(2, rotation.cycle)

        // Outage during a deferred tail and stale proof cannot commit a cycle or advance history.
        val stale = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(), fresh,
            true, null, wall, Random(2))
        assertNull(stale.reservation)
        assertTrue(stale.probeNeeded)
        assertEquals(VideoRecoveryAction.INFRASTRUCTURE,
            h.fail("fresh-a", "upstream_unavailable", elapsed + 6_000L, wall + 5_000L))
        assertEquals(8, rotation.seen.size)
        assertEquals(2, rotation.cycle)

        // Service recovery supplies preparation proof; rollover uses a seen asset and only commits on presentation.
        val recovered = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(), fresh,
            true, wall + 10_000L, wall + 10_001L, Random(3))
        assertNotNull(recovered.reservation)
        assertTrue(recovered.reservation!!.newCycle)
        assertTrue(recovered.reservation!!.asset in seen.toSet())
        assertEquals(8, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        rotation.present(recovered.reservation!!)
        assertEquals(3, rotation.cycle)
        assertEquals(setOf(recovered.reservation!!.asset), rotation.seen)
    }

    @Test fun reviewedFailureReasonsHaveCompleteRotationRecoveryClassification() {
        val infrastructure = listOf("service_unavailable", "service_auth", "service_endpoint",
            "redirect_rejected", "busy", "transport_timeout", "vpn_unavailable", "vpn_unverified", "vpn_route",
            "vpn_dns", "tls_unverified", "route_unavailable", "storage_unavailable", "upstream_unavailable",
            "service_protocol", "download_failed", "cancelled", "preparation_service_required",
            "preparation_service_error", "network_error", "stall")
        val quarantine = listOf("below_minimum", "shorter_than_cap", "unsupported_container",
            "video_stream_missing", "unsupported_video")
        val deferrable = listOf("input_budget", "segment_validation_failed", "segment_changed",
            "media_process_failed", "timeout", "asset_unavailable", "range_unsupported", "range_invalid",
            "range_truncated", "source_geometry_unavailable", "segment_unavailable", "invalid_segment",
            "prepare_timeout", "handoff_timeout", "no_frame", "player_error", "prepare_error",
            "seek_unavailable", "speed_unavailable", "duration_unknown")
        val replayOnly = listOf("saved_segment_unavailable", "fixture_unavailable",
            "replay_start_unavailable", "replay_speed_unavailable")
        assertTrue(infrastructure.toSet().intersect(quarantine.toSet()).isEmpty())
        assertTrue(infrastructure.toSet().intersect(deferrable.toSet()).isEmpty())
        assertTrue(quarantine.toSet().intersect(deferrable.toSet()).isEmpty())
        for (reason in infrastructure) {
            assertTrue(reason, VideoRecoveryPolicy.infrastructureFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.quarantineFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.shouldDefer(reason, 5))
            assertEquals(reason, VideoRecoveryAction.INFRASTRUCTURE, VideoRecoveryPolicy.failureAction(reason, 5))
        }
        for (reason in quarantine) {
            assertFalse(reason, VideoRecoveryPolicy.infrastructureFailure(reason))
            assertTrue(reason, VideoRecoveryPolicy.quarantineFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.shouldDefer(reason, 5))
            assertEquals(reason, VideoRecoveryAction.QUARANTINE, VideoRecoveryPolicy.failureAction(reason, 0))
            assertEquals(reason, VideoRecoveryAction.QUARANTINE, VideoRecoveryPolicy.failureAction(reason, 5))
        }
        for (reason in deferrable) {
            assertFalse(reason, VideoRecoveryPolicy.infrastructureFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.quarantineFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.shouldDefer(reason, 2))
            assertTrue(reason, VideoRecoveryPolicy.shouldDefer(reason, 3))
            assertEquals(reason, VideoRecoveryAction.RETRY, VideoRecoveryPolicy.failureAction(reason, 2))
            assertEquals(reason, VideoRecoveryAction.DEFER, VideoRecoveryPolicy.failureAction(reason, 3))
        }
        for (reason in replayOnly) {
            assertFalse(reason, VideoRecoveryPolicy.infrastructureFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.quarantineFailure(reason))
            assertFalse(reason, VideoRecoveryPolicy.shouldDefer(reason, 5))
            assertEquals(reason, VideoRecoveryAction.RETRY, VideoRecoveryPolicy.failureAction(reason, 5))
        }
        for (reason in infrastructure + quarantine + deferrable + replayOnly) {
            assertEquals(reason, VideoRecoveryAction.IGNORED, VideoRecoveryPolicy.failureAction(reason, 5, tracked = false))
        }
    }

    @Test fun continuousAndForcedTestPlansNeverAlterAutomaticRotationState() {
        val values = mutableMapOf<String, Any>()
        val h = Harness(values)
        h.store.present(VideoReservation(h.store.asset("auto-seen"), false, false))
        val historyBefore = h.store.rotation().seen.toSet()
        val valuesBefore = values.toMap()
        val reasons = listOf("below_minimum", "unsupported_video", "shorter_than_cap", "input_budget",
            "timeout", "segment_validation_failed", "player_error", "service_unavailable",
            "transport_timeout", "service_protocol", "download_failed", "network_error", "stall")
        val wall = System.currentTimeMillis() - 1_000L
        reasons.forEachIndexed { index, reason ->
            val action = h.fail("forced-$index", reason, 1_000L + index * 1_000L, wall, tracked = false)
            assertEquals(reason, VideoRecoveryAction.IGNORED, action)
            assertFalse(reason, h.store.incompatible("forced-$index", wall + 1))
        }
        assertEquals(valuesBefore, values.toMap())
        assertTrue(h.store.deferredAssets(wall).isEmpty())
        assertEquals(historyBefore, h.store.rotation().seen.toSet())
        // The same failure on a tracked automatic reservation is classified normally.
        assertEquals(VideoRecoveryAction.QUARANTINE, h.fail("auto-tail", "below_minimum", 20_000L, wall))
        assertTrue(h.store.incompatible("auto-tail", wall + 1))
    }

    @Test fun startupPlaybackGateAllowsAutomaticVideoOnlyAfterSafeResolution() {
        val gate = StartupAudioGate()
        assertTrue(gate.isPending())
        assertFalse(gate.allowsPresentation())
        assertFalse(gate.allowsAutomaticAudio())
        assertNull(gate.diagnosticMessage())
        gate.resolve(StartupVolumeResult(StartupVolumeOutcome.COMPLETE, 50, 35, 35, 35, 14, 10_000L,
            true, true, ""))
        assertFalse(gate.isPending())
        assertTrue(gate.allowsPresentation())
        assertTrue(gate.allowsAutomaticAudio())
        assertNull(gate.diagnosticMessage())

        val denied = StartupVolumeResult(StartupVolumeOutcome.ABORTED_UNEXPECTED, 50, 35, 35, 50, 1, 700L,
            false, false, "Startup volume remains above the configured maximum 35 (current 50); automatic music and video playback skipped.")
        gate.reset()
        assertTrue(gate.isPending())
        assertFalse(gate.allowsPresentation())
        assertFalse(gate.allowsAutomaticAudio())
        gate.resolve(denied)
        assertTrue(gate.allowsPresentation())
        assertFalse(gate.allowsAutomaticAudio())
        assertNotNull(gate.diagnosticMessage())
        assertTrue(gate.diagnosticMessage()!!.contains("automatic music and video playback skipped"))
    }

    @Test fun rotationHistoryRoundTripsAcrossFailureMarksAndRestarts() {
        val values = mutableMapOf<String, Any>()
        val h = Harness(values)
        val a = h.store.asset("a")
        val b = h.store.asset("b")
        val c = h.store.asset("c")
        h.store.present(VideoReservation(a, false, false))
        h.store.present(VideoReservation(b, false, false))
        h.store.present(VideoReservation(c, true, false))
        val before = h.store.rotation().let {
            listOf(it.cycle, it.last, it.seen.toList(), it.recent.toList())
        }
        val cycleKey = values.keys.first { it.startsWith("cycle:") }
        val cycleBefore = values[cycleKey]
        val wall = System.currentTimeMillis() - 1_000L
        assertEquals(VideoRecoveryAction.QUARANTINE, h.fail("short-history", "below_minimum", 1_000L, wall))
        repeat(3) { index ->
            val action = h.fail("budget-history", "input_budget", 10_000L + index * 30_000L, wall + index)
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        assertEquals(cycleBefore, values[cycleKey])

        val reopened = Harness(values)
        val after = reopened.store.rotation().let {
            listOf(it.cycle, it.last, it.seen.toList(), it.recent.toList())
        }
        assertEquals(before, after)
        assertEquals(2, reopened.store.rotation().cycle)
        assertEquals(setOf(c), reopened.store.rotation().seen)
        assertTrue(a in reopened.store.rotation().recent)
        assertTrue(b in reopened.store.rotation().recent)
        assertTrue(reopened.store.incompatible("short-history", wall + 1))
        assertTrue(reopened.store.asset("budget-history") in reopened.store.deferredAssets(wall + 3))
    }

    @Test fun productionTransportResponseAndJobMappingDistinguishesInfrastructureFromAssetFailures() {
        assertEquals(VideoPrepClient.TRANSPORT_TIMEOUT,
            VideoPrepClient.transportFailureReason(SocketTimeoutException("connect timed out")))
        assertEquals("transport_timeout", VideoPrepClient.transportFailureReason(InterruptedIOException("call timeout")))
        assertEquals("transport_timeout", VideoPrepClient.unexpectedFailureReason(SocketTimeoutException("body read timeout")))
        assertEquals("transport_timeout", VideoPrepClient.preparationWaitTimeoutReason())
        assertEquals("transport_timeout", VideoPrepClient.responseFailureReason(408, JSONObject()))
        assertEquals("tls_unverified", VideoPrepClient.transportFailureReason(SSLHandshakeException("tls")))
        assertEquals("tls_unverified", VideoPrepClient.unexpectedFailureReason(SSLHandshakeException("tls")))
        assertEquals("route_unavailable", VideoPrepClient.transportFailureReason(UnknownHostException("dns")))
        assertEquals("route_unavailable", VideoPrepClient.transportFailureReason(NoRouteToHostException("route")))
        assertEquals("route_unavailable", VideoPrepClient.unexpectedFailureReason(UnknownHostException("dns")))
        assertEquals("service_unavailable", VideoPrepClient.transportFailureReason(IOException("reset")))
        assertEquals("vpn_unavailable", VideoPrepClient.transportFailureReason(VideoPrepException("vpn_unavailable")))
        assertEquals("download_failed", VideoPrepClient.unexpectedFailureReason(IOException("clip read")))
        assertEquals("download_failed", VideoPrepClient.unexpectedFailureReason(RuntimeException("unexpected")))
        for (status in listOf(500, 501, 502, 503, 504)) {
            assertEquals("service_unavailable", VideoPrepClient.responseFailureReason(status, JSONObject()))
            assertEquals("service_unavailable",
                VideoPrepClient.responseFailureReason(status, JSONObject("""{"reason":"unknown_body"}""")))
        }
        assertEquals("service_auth", VideoPrepClient.responseFailureReason(401, JSONObject()))
        assertEquals("service_auth", VideoPrepClient.responseFailureReason(403, JSONObject()))
        assertEquals("service_endpoint", VideoPrepClient.responseFailureReason(404, JSONObject()))
        assertEquals("redirect_rejected", VideoPrepClient.responseFailureReason(302, JSONObject()))
        assertEquals("busy", VideoPrepClient.responseFailureReason(429, JSONObject()))
        assertEquals("asset_unavailable",
            VideoPrepClient.responseFailureReason(400, JSONObject("""{"reason":"asset_unavailable"}""")))
        assertEquals("timeout", VideoPrepClient.responseFailureReason(400, JSONObject("""{"reason":"timeout"}""")))
        assertEquals("service_protocol", VideoPrepClient.responseFailureReason(400, JSONObject("""{"reason":"unknown"}""")))

        val jobTimeout = VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"timeout"}"""))
        assertEquals("timeout", jobTimeout)
        assertEquals("input_budget",
            VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"input_budget"}""")))
        assertEquals("segment_validation_failed",
            VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"segment_validation_failed"}""")))
        assertEquals("service_protocol",
            VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"future_unknown"}""")))

        val infrastructure = listOf(
            VideoPrepClient.transportFailureReason(SocketTimeoutException()),
            VideoPrepClient.transportFailureReason(InterruptedIOException()),
            VideoPrepClient.unexpectedFailureReason(IOException("clip read failed")),
            VideoPrepClient.preparationWaitTimeoutReason(),
            VideoPrepClient.responseFailureReason(500, JSONObject()),
            VideoPrepClient.responseFailureReason(503, JSONObject()),
            VideoPrepClient.responseFailureReason(408, JSONObject()),
            VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"future_unknown"}""")),
            VideoPrepClient.jobFailureReason(JSONObject("""{"state":"failed","reason":"cancelled"}""")),
            VideoEnd.NETWORK.code,
            VideoEnd.STALL.code
        )
        assertTrue(infrastructure.all { VideoRecoveryPolicy.infrastructureFailure(it) })
        assertTrue(infrastructure.none {
            VideoRecoveryPolicy.quarantineFailure(it) || VideoRecoveryPolicy.shouldDefer(it, 5)
        })
        assertFalse(VideoRecoveryPolicy.infrastructureFailure(jobTimeout))
        assertTrue(VideoRecoveryPolicy.shouldDefer(jobTimeout, 3))
        assertTrue(VideoRecoveryPolicy.shouldDefer(
            VideoPrepClient.responseFailureReason(400, JSONObject("""{"reason":"timeout"}""")), 3))
    }

    @Test fun repeatedTransportAndHttpFailuresUseGlobalHoldWithoutAssetPenalty() {
        val h = Harness(mutableMapOf())
        val seen = (0 until 20).map(::key)
        val freshIds = listOf("healthy-a", "healthy-b")
        val fresh = freshIds.map(h.store::asset).toSet()
        val all = seen.toSet() + fresh
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 5_000_000L
        val reasons = listOf(
            VideoPrepClient.transportFailureReason(SocketTimeoutException("connect timed out")),
            VideoPrepClient.responseFailureReason(500, JSONObject()),
            VideoPrepClient.unexpectedFailureReason(IOException("clip download failed")),
            VideoEnd.NETWORK.code,
            VideoEnd.STALL.code
        )
        assertTrue(reasons.all { it in setOf("transport_timeout", "service_unavailable",
            "download_failed", "network_error", "stall") })
        for (reason in reasons) {
            repeat(4) { index ->
                val id = freshIds[index % 2]
                val failAt = elapsed
                assertEquals(VideoRecoveryAction.INFRASTRUCTURE, h.fail(id, reason, failAt, wall + index))
                assertFalse(h.failures.automaticAllowed(failAt + 4_999L))
                assertTrue(h.failures.automaticAllowed(failAt + 5_000L))
                assertTrue(h.failures.playable(id, failAt + 1L))
                elapsed += 10_000L
            }
        }
        assertTrue(h.store.deferredAssets(wall + 100).isEmpty())
        assertTrue(freshIds.none { h.store.incompatible(it, wall + 100) })
        assertTrue(h.store.rotation().seen.isEmpty())
        assertEquals(2, rotation.cycle)
        assertEquals(20, rotation.seen.size)
        val selection = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(),
            h.store.deferredAssets(wall + 100), true, elapsed - 100L, elapsed, Random(1))
        assertNotNull(selection.reservation)
        assertFalse(selection.reservation!!.newCycle)
        assertTrue(selection.reservation!!.asset in fresh)
        assertFalse(selection.probeNeeded)
        rotation.present(selection.reservation!!)
        assertEquals(2, rotation.cycle)
        assertEquals(21, rotation.seen.size)
        assertTrue(selection.reservation!!.asset in rotation.seen)
        assertTrue(freshIds.none { h.store.incompatible(it, wall + 101) })
        assertTrue(h.store.deferredAssets(wall + 101).isEmpty())
    }

    @Test fun mixedInfrastructureAndAssetFailuresPreserveStrictRotationAndRecover() {
        val h = Harness(mutableMapOf())
        val seen = (0 until 30).map(::key)
        val ids = listOf("healthy-a", "healthy-b", "budget-tail", "segment-tail", "short-tail")
        val assets = ids.associateWith(h.store::asset)
        val all = seen.toSet() + assets.values
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 5_000_000L
        val outage = listOf(
            VideoPrepClient.transportFailureReason(SocketTimeoutException("read timed out")),
            VideoPrepClient.responseFailureReason(500, JSONObject()),
            VideoEnd.NETWORK.code,
            VideoEnd.STALL.code
        )
        for (reason in outage) {
            repeat(3) { index ->
                assertEquals(VideoRecoveryAction.INFRASTRUCTURE,
                    h.fail("healthy-a", reason, elapsed, wall + index))
                elapsed += 10_000L
            }
        }
        assertEquals(2, rotation.cycle)
        assertEquals(30, rotation.seen.size)
        assertTrue(h.store.deferredAssets(wall + 100).isEmpty())
        assertTrue(ids.none { h.store.incompatible(it, wall + 100) })

        val belowReason = VideoEnd.BELOW_MINIMUM.code
        val budgetReason = VideoPrepClient.jobFailureReason(JSONObject("""{"reason":"input_budget"}"""))
        val segmentReason = VideoPrepClient.jobFailureReason(JSONObject("""{"reason":"segment_validation_failed"}"""))
        assertEquals(VideoRecoveryAction.QUARANTINE, h.fail("short-tail", belowReason, elapsed, wall))
        repeat(3) { index ->
            val action = h.fail("budget-tail", budgetReason, elapsed, wall)
            elapsed += 10_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        repeat(3) { index ->
            val action = h.fail("segment-tail", segmentReason, elapsed, wall)
            elapsed += 10_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        assertTrue(h.store.incompatible("short-tail", wall + 1))
        val quarantined = setOf(assets.getValue("short-tail"))
        val eligible = all - quarantined
        val deferred = h.store.deferredAssets(wall + 100)
        assertEquals(setOf(assets.getValue("budget-tail"), assets.getValue("segment-tail")), deferred)
        val now = elapsed + 5_000L
        assertTrue(h.failures.automaticAllowed(now))
        val decision = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, now - 100L, now, Random(4))
        assertNotNull(decision.reservation)
        assertFalse(decision.reservation!!.newCycle)
        assertTrue(decision.reservation!!.asset in setOf(assets.getValue("healthy-a"), assets.getValue("healthy-b")))
        assertFalse(decision.probeNeeded)
        assertEquals(30, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        rotation.present(decision.reservation!!)
        assertEquals(2, rotation.cycle)
        assertEquals(31, rotation.seen.size)
        assertTrue(decision.reservation!!.asset in rotation.seen)
        assertTrue(assets.getValue("healthy-a") !in deferred && assets.getValue("healthy-b") !in deferred)
        val next = VideoRecoveryPolicy.select(rotation, eligible, emptySet(), emptySet(), deferred,
            true, now, now + 1, Random(5)).reservation
        assertNotNull(next)
        assertFalse(next!!.newCycle)
        assertTrue(next.asset in setOf(assets.getValue("healthy-a"), assets.getValue("healthy-b")))
        assertNotEquals(decision.reservation!!.asset, next.asset)
    }

    @Test fun infrastructureOutageWithDeferredTailCannotRollUntilRecoveryProof() {
        val h = Harness(mutableMapOf())
        val seen = (0 until 12).map(::key)
        val freshIds = listOf("budget-tail", "segment-tail")
        val fresh = freshIds.map(h.store::asset).toSet()
        val all = seen.toSet() + fresh
        val rotation = VideoRotation(seen, seen.last(), emptyList(), 2)
        val wall = System.currentTimeMillis() - 1_000L
        var elapsed = 5_000_000L
        val budget = VideoPrepClient.jobFailureReason(JSONObject("""{"reason":"input_budget"}"""))
        val segment = VideoPrepClient.jobFailureReason(JSONObject("""{"reason":"segment_validation_failed"}"""))
        repeat(3) { index ->
            val action = h.fail("budget-tail", budget, elapsed, wall)
            elapsed += 10_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        repeat(3) { index ->
            val action = h.fail("segment-tail", segment, elapsed, wall)
            elapsed += 10_000L
            assertEquals(if (index < 2) VideoRecoveryAction.RETRY else VideoRecoveryAction.DEFER, action)
        }
        val deferred = h.store.deferredAssets(wall + 10)
        assertEquals(fresh, deferred)

        // Outage during a genuinely deferred tail cannot add asset penalties, commit history or trigger rollover with stale proof.
        val outageReason = VideoPrepClient.transportFailureReason(SocketTimeoutException("pi timeout"))
        repeat(3) { index ->
            assertEquals(VideoRecoveryAction.INFRASTRUCTURE, h.fail("fresh-a", outageReason, elapsed, wall + index))
            elapsed += 10_000L
        }
        assertEquals(fresh, h.store.deferredAssets(wall + 20))
        assertTrue(freshIds.none { h.store.incompatible(it, wall + 20) })
        assertEquals(12, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        val outage = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(), deferred,
            true, null, elapsed, Random(1))
        assertNull(outage.reservation)
        assertTrue(outage.probeNeeded)
        assertEquals(12, rotation.seen.size)
        assertEquals(2, rotation.cycle)

        // Recovery: preparation proof for an already-seen asset allows rollover; only presentation commits history.
        val recoveredAt = elapsed + 1_000L
        val recovered = VideoRecoveryPolicy.select(rotation, all, emptySet(), emptySet(), deferred,
            true, recoveredAt, recoveredAt + 1L, Random(2))
        assertNotNull(recovered.reservation)
        assertTrue(recovered.reservation!!.newCycle)
        assertTrue(recovered.reservation!!.asset in seen.toSet())
        assertFalse(recovered.probeNeeded)
        assertEquals(12, rotation.seen.size)
        assertEquals(2, rotation.cycle)
        rotation.present(recovered.reservation!!)
        assertEquals(3, rotation.cycle)
        assertEquals(setOf(recovered.reservation!!.asset), rotation.seen)
        assertTrue(fresh.none { it in rotation.seen })
        assertTrue(freshIds.none { h.store.incompatible(it, wall + 20) })
    }
}
