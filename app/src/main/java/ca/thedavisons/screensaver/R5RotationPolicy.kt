package ca.thedavisons.screensaver

internal data class PhotoCycleProgress(val eligible: Int, val seen: Int, val number: Int) {
    fun detail(): Map<String,String> = mapOf(
        "Photo rotation · cycle $number" to "$seen of $eligible",
        "Photos remaining in current inventory" to (eligible-seen).coerceAtLeast(0).toString()
    )
}

/** Screen time is independent of measured source progress. */
internal object CinematicEnding {
    val durations = (500..4000 step 500).toList()
    const val defaultMs = 2000
    fun duration(enabled: Boolean, requested: Int, presentationMs: Long): Long =
        if(!enabled) 0L else minOf((requested.takeIf { it in durations } ?: defaultMs).toLong(),presentationMs.coerceAtLeast(0)/2)
    // A rejected ramp is advisory; restore the original clip speed once, not a decoder failure.
    fun applySpeed(desired: Float, base: Float, apply: (Float)->Float?): Boolean {
        val actual=runCatching { apply(desired) }.getOrNull()
        if(actual!=null && kotlin.math.abs(actual-desired)<=.01f) return true
        runCatching { apply(base) }
        return false
    }
    fun speed(base: Float, elapsed: Long, presentationMs: Long, ramp: Long): Float {
        if(ramp<=0) return base
        val fraction=((elapsed-(presentationMs-ramp)).toDouble()/ramp).coerceIn(0.0,1.0)
        return (base+(minOf(base,.25f)-base)*fraction).toFloat()
    }
}

internal enum class OpportunityEnd { PLAYED, DEFERRED, FAILED }
internal data class OpportunityCounts(val played: Long=0,val deferred: Long=0,val failed: Long=0) {
    val finalized get()=played+deferred+failed
    fun add(outcome: OpportunityEnd) = when(outcome) {
        OpportunityEnd.PLAYED -> copy(played=played+1)
        OpportunityEnd.DEFERRED -> copy(deferred=deferred+1)
        OpportunityEnd.FAILED -> copy(failed=failed+1)
    }
    fun detail(pending: Boolean): Map<String,String> = linkedMapOf(
        "Scheduled video opportunities since R5" to (finalized+if(pending) 1 else 0).toString(),
        "Successfully played" to played.toString(), "Deferred / skipped" to deferred.toString(), "Failed" to failed.toString(),
        "Currently pending" to if(pending) "1" else "0",
        "Successful opportunities" to if(finalized==0L) "Unknown · no finalized opportunities" else String.format(java.util.Locale.ROOT,"%.1f%%",100.0*played/finalized),
        "Opportunity accounting" to "Played requires at least 0.5s measured presentation. One outcome per due boundary; later failures appear separately in session diagnostics. Manual replay and preparation attempts excluded."
    )
}
internal class VideoOpportunity {
    var pending=false; private set
    fun begin(): Boolean { if(pending) return false; pending=true; return true }
    fun end(outcome: OpportunityEnd): OpportunityEnd? { if(!pending) return null; pending=false; return outcome }
}
