package ca.thedavisons.screensaver

/** Per-dream operation results. Never infer control success from a playback read. */
internal enum class SpotifyOperation(val label: String) {
    ACCOUNT("Account setup"), TARGET("TV device setup"), START("Start playlist"), CONTROL("Playback controls"),
    PLAYLISTS("Load playlists"), READ("Playback details"), SHUFFLE("Shuffle preference"), REPEAT("Repeat preference")
}
internal class SpotifyOwnershipFailure : Exception()
internal class SpotifyStartupVolumeFailure : Exception()
internal data class SpotifyOperationProblem(val issue: SpotifyIssue, val text: String)
internal data class SpotifyOperationResult(val operation: SpotifyOperation, val problem: SpotifyOperationProblem?)

/** A worker-local report: optional failures cannot replace the primary result. */
internal class SpotifyOperationReport(
    val generation: Long, var account: String?,
    private val describe: (SpotifyOperation, Exception) -> SpotifyOperationProblem,
    private val diagnostic: (SpotifyOperation, Exception?) -> Unit = { _, _ -> }
) {
    private val outcomes = linkedMapOf<SpotifyOperation, SpotifyOperationResult>()
    private var lastError: Exception?=null
    fun results() = outcomes.values.toList()
    fun recorded(error: Exception) = lastError===error
    fun confirm(operation: SpotifyOperation) { outcomes[operation]=SpotifyOperationResult(operation,null) }
    fun adoptAccount(id: String?) { account=id; outcomes.clear(); lastError=null }
    fun <T> step(operation: SpotifyOperation, action: () -> T): T {
        return try {
            action().also { outcomes[operation]=SpotifyOperationResult(operation,null); diagnostic(operation,null) }
        } catch (error: Exception) {
            failed(operation,error); throw error
        }
    }
    fun failed(operation: SpotifyOperation, error: Exception) {
        lastError=error
        outcomes[operation]=SpotifyOperationResult(operation,describe(operation,error)); diagnostic(operation,error)
    }
    fun optional(operation: SpotifyOperation, action: () -> Unit): Boolean =
        try { step(operation,action); true } catch (_: Exception) { false }
    fun hasFailure() = outcomes.values.any { it.problem!=null }
}

/** Main-thread state, scoped to the current account and newest work ticket. */
internal class SpotifySessionStatus {
    private var generation=0L
    private var account: String?=null
    private var closed=false
    private val problems=linkedMapOf<SpotifyOperation,SpotifyOperationProblem>()
    fun begin(id: String?): Long {
        if(account!=id) { account=id; problems.clear() }
        return ++generation
    }
    fun accept(report: SpotifyOperationReport, activeAccount: String?): Boolean {
        if(closed || report.generation!=generation || report.account!=activeAccount) return false
        if(account!=activeAccount) { account=activeAccount; problems.clear() }
        for(result in report.results()) {
            val problem=result.problem
            if(problem==null) problems.remove(result.operation) else problems[result.operation]=problem
        }
        return true
    }
    fun authorizationRenewed(id: String?) {
        if(!closed && account==id) {
            generation++
            problems.entries.removeAll { it.value.issue==SpotifyIssue.AUTH }
        }
    }
    fun close() { closed=true; generation++; problems.clear() }
    fun overlay(id: String?, message: String, ownedPlaybackKnown: Boolean, renewalRequired: Boolean): String {
        val active=if(!closed && account==id) problems else emptyMap()
        val priority=listOf(SpotifyOperation.ACCOUNT,SpotifyOperation.TARGET,SpotifyOperation.START,SpotifyOperation.CONTROL,SpotifyOperation.PLAYLISTS,SpotifyOperation.READ,SpotifyOperation.SHUFFLE,SpotifyOperation.REPEAT)
        val ordered=priority.sortedBy { if(active[it]?.issue==SpotifyIssue.AUTH) 0 else 1 }
        val notes=ordered.mapNotNull { op -> active[op]?.let { problem ->
            if(op==SpotifyOperation.CONTROL && ownedPlaybackKnown && problem.issue!=SpotifyIssue.AUTH)
                "Playback controls unavailable: ${problem.issue.label}. Last known playback is retained."
            else problem.text
        } }
        val renewal=if(renewalRequired) "Spotify authorization needs renewal. Open Settings to scan a new code." else ""
        return (listOf(renewal)+notes+message).filter(String::isNotBlank).distinct().joinToString("  •  ")
    }
}

/** Bounded, sanitized diagnostic category only; never exception text or request identifiers. */
internal object SpotifyOperationDiagnostics {
    private data class Last(val outcome: String, val at: Long)
    private val last=mutableMapOf<SpotifyOperation,Last>()
    fun line(operation: SpotifyOperation, error: Exception?): String {
        val outcome=if(error==null) "accepted" else "failed issue=${spotifyIssue(error).name} class=${safeClass(error)}"
        return "operation=${operation.name} outcome=$outcome"
    }
    private fun safeClass(error: Exception): String = when(error) {
        is SpotifyCapabilityFailure -> "SpotifyCapabilityFailure"
        is javax.net.ssl.SSLException -> "SSLException"
        is java.io.InterruptedIOException -> "InterruptedIOException"
        is java.io.IOException -> "IOException"
        is org.json.JSONException -> "JSONException"
        else -> "Exception"
    }
    @Synchronized fun emit(operation: SpotifyOperation,error: Exception?,now: Long,sink: (String)->Unit) {
        val value=line(operation,error); val previous=last[operation]
        // At most one event per operation per 30 seconds; changes at most every five seconds.
        if(previous==null || now-previous.at>=30_000L || (previous.outcome!=value && now-previous.at>=5_000L)) {
            last[operation]=Last(value,now); sink(value)
        }
    }
}
