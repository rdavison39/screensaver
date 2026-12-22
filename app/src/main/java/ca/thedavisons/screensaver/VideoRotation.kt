package ca.thedavisons.screensaver

import kotlin.random.Random

internal const val VIDEO_PRESENTED_MS = 500L
internal const val MAX_ROTATION_ASSETS = 12_000

internal data class VideoReservation(val asset: String, val newCycle: Boolean, val fallback: Boolean)

/** A reservation does not modify the cycle. The owner commits it after measured presentation. */
internal class VideoRotation(
    seen: Collection<String> = emptyList(), last: String? = null,
    recent: Collection<String> = emptyList(), cycle: Int = 1
) {
    val seen = LinkedHashSet(seen)
    val recent = LinkedHashSet(recent)
    var last = last
        private set
    var cycle = cycle
        private set

    fun select(eligible: Set<String>, unavailable: Set<String>, held: Set<String>, random: Random,
               allowNewCycle: Boolean = true, deferred: Set<String> = emptySet()): VideoReservation? {
        val fresh = eligible.filterNot { it in seen }
        val candidates = fresh.filterNot { it in unavailable || it in held || it in deferred }
        return when {
            candidates.isNotEmpty() -> VideoReservation(pick(candidates,random),false,false)
            // A pending first presentation still owns its fresh slot.
            fresh.any { it in held } -> null
            (fresh.isEmpty() || fresh.all { it in deferred }) && allowNewCycle ->
                eligible.filter { it in seen && it !in unavailable && it !in held && it !in deferred }
                    .takeIf { it.isNotEmpty() }
                ?.let { VideoReservation(pick(it,random),true,false) }
            else -> null // Show another photo; unavailable fresh assets retain their places.
        }
    }

    fun valid(reservation: VideoReservation, eligible: Set<String>, allowNewCycle: Boolean,
              deferred: Set<String> = emptySet()): Boolean =
        eligible.size<=MAX_ROTATION_ASSETS && reservation.asset in eligible && !reservation.fallback &&
            if(reservation.newCycle) allowNewCycle && reservation.asset in seen &&
                eligible.all { it in seen || it in deferred }
            else reservation.asset !in seen && reservation.asset !in deferred

    private fun pick(candidates: List<String>, random: Random): String =
        candidates.filterNot { it == last }.ifEmpty { candidates }.random(random)

    fun present(reservation: VideoReservation) {
        if (reservation.newCycle) {
            seen.clear()
            cycle = if (cycle < Int.MAX_VALUE) cycle+1 else 1
        }
        last = reservation.asset
        seen.add(reservation.asset)
        recent.remove(reservation.asset)
        recent.add(reservation.asset)
        while (seen.size > MAX_ROTATION_ASSETS) seen.remove(seen.first())
        while (recent.size > 512) recent.remove(recent.first())
    }

    fun reconcile(eligible: Set<String>) {
        // Removed assets leave the active count, but are retained until the cycle wraps.
        // This preserves history if a temporarily absent item reappears on a later refresh.
        if (eligible.size > MAX_ROTATION_ASSETS) return
        if (seen.size == MAX_ROTATION_ASSETS) seen.retainAll(eligible)
    }
}

internal data class VideoWatch(val visibleMs: Long, val source: SourceSpan?, val completed: Boolean = false) {
    val presented get() = visibleMs >= VIDEO_PRESENTED_MS
}

internal fun observedCoverage(start: Long?, sourceProgress: Long, availableEnd: Long?): SourceSpan? {
    if (start == null || start < 0L || sourceProgress <= 0L) return null
    val length = availableEnd?.let { minOf(it-start,sourceProgress) } ?: sourceProgress
    return length.takeIf { it > 0L }?.let { SourceSpan(start,it) }
}

internal data class RotationStats(
    val scopeIdentity: String, val scope: String, val eligible: Int?, val pending: Int, val presented: Int,
    val cycle: Int, val unavailable: Int, val failures: Int, val fallbackPresentations: Int,
    val completed: Int, val partial: Int, val unknownPositions: Int, val updatedAt: Long,
    val completeInventory: Boolean, val inventoryAt: Long?, val attempted: Int = 0, val decoderReady: Int = 0,
    val opportunities: OpportunityCounts? = null, val opportunityPending: Boolean = false,
    val incompatible: Int = 0,
    val discovered: Int = 0, val deferred: Int = 0,
    val footage: FootageStats = FootageStats(0,0,0),
    val preparationReasons: Map<String,Int> = emptyMap(),
    val reserveReady: Int = 0, val reservePreparing: Int = 0,
    val substitutions: Int = 0, val relocations: Int = 0
) {
    val remaining get() = eligible?.takeIf { completeInventory && pending == 0 }?.let { (it-presented).coerceAtLeast(0) }
    fun detail(now: Long): Map<String,String> = buildMap {
        val currentRemaining = remaining.takeIf { inventoryAt != null && now-inventoryAt in 0..120*60_000L }
        put("Video rotation scope",scope)
        put("Total discovered videos",discovered.toString())
        put("Duration-qualified videos",eligible?.toString() ?: "Unknown · awaiting current inventory")
        put("Duration checks pending",if (eligible != null) pending.toString() else "Unknown")
        put("Unique presented in cycle $cycle",if (eligible != null) presented.toString() else "Unknown")
        put("Remaining in cycle",currentRemaining?.toString() ?: "Unknown · inventory or duration checks incomplete or stale")
        if (currentRemaining != null && eligible != null && eligible > 0) put("Rotation progress","$presented of $eligible")
        put("Temporarily unavailable",if (eligible != null) unavailable.toString() else "Unknown")
        put("Deferred until retry",deferred.toString())
        put("Incompatible, retry after six hours",if (eligible != null) incompatible.toString() else "Unknown")
        put("This slideshow session","$failures preparation/playback failures · $fallbackPresentations fallback repeats")
        opportunities?.let { putAll(it.detail(opportunityPending)) }
        put("Distinct this session","$attempted attempted · $decoderReady admitted to decoder")
        put("Prepared video reserve","$reserveReady ready · $reservePreparing preparing · capacity $VIDEO_RESERVE_AHEAD ahead")
        put("Prepared-video substitutions (session)",substitutions.toString())
        put("Relocated segments (session)",relocations.toString())
        put("Video outcomes this session","$completed complete · $partial partial · $unknownPositions source ranges unverified")
        val format = java.text.DateFormat.getDateTimeInstance()
        put("Footage history","${footage.videos} videos, ${footage.intervals} merged intervals, ${footage.coveredMs/1000} source seconds")
        put("Preparation failures by reason",if(preparationReasons.isEmpty()) "None this session" else
            preparationReasons.entries.joinToString(", ") { "${it.key}: ${it.value}" })
        put("Video rotation updated",format.format(java.util.Date(updatedAt)))
        put("Inventory last confirmed",inventoryAt?.let {
            format.format(java.util.Date(it)) +
                if (now-it > 120*60_000L || !completeInventory) " · inventory may be stale or incomplete" else ""
        } ?: "Unknown")
    }
}

internal object VideoRotationDiagnostics {
    @Volatile var latest: RotationStats? = null
}
