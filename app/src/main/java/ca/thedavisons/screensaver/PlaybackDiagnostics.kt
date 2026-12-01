package ca.thedavisons.screensaver

internal object PlaybackDiagnostics {
    data class State(
        val connection: String = "Unknown",
        val lastContact: Long? = null,
        val failure: String? = null,
        val recentFailure: String? = null,
        val offline: Boolean = false,
        val repeating: Boolean = false,
        val replenishment: String = "Idle",
        val loading: Boolean = false,
        val refreshResult: String = "Unavailable",
        val refreshDuration: Long? = null,
        val refreshSuccess: Int = 0,
        val refreshFailure: Int = 0,
        val manualRevision: Long = 0,
        val hits: Long = 0,
        val misses: Long = 0,
        val events: List<String> = emptyList(),
        val errors: List<String> = emptyList()
    )

    private val states = linkedMapOf<String, State>()

    @Synchronized
    fun read(scope: String): State = states[scope] ?: State()

    @Synchronized
    fun update(scope: String, change: (State) -> State) {
        val replacement = change(states.remove(scope) ?: State())
        states[scope] = replacement
        if (states.size > 32) states.remove(states.keys.first())
    }

    fun inventoryPublished(scope: String) = update(scope) { it.copy(manualRevision = it.manualRevision + 1) }

    fun hit(scope: String) = update(scope) { it.copy(hits = it.hits + 1) }
    fun miss(scope: String) = update(scope) { it.copy(misses = it.misses + 1) }
    fun error(scope: String, safeMessage: String) =
        update(scope) { it.copy(errors = (it.errors + safeMessage).distinct().takeLast(6)) }

    fun refresh(scope: String, started: Boolean, success: Boolean? = null, duration: Long? = null) =
        update(scope) {
            it.copy(loading = started,
                refreshResult = when (success) {
                    true -> "Completed"
                    false -> "Failed"
                    null -> if (started) "In progress" else "Cancelled"
                },
                refreshDuration = duration,
                recentFailure = if (success == false) "Inventory refresh failed" else it.recentFailure,
                refreshSuccess = it.refreshSuccess + if (success == true) 1 else 0,
                refreshFailure = it.refreshFailure + if (success == false) 1 else 0)
        }

    fun connection(scope: String, state: String, lastContact: Long?, failure: String?) =
        update(scope) {
            val events = if (it.connection == state && it.failure == failure) it.events
                else (it.events + listOfNotNull(state, failure).joinToString(" / ")).takeLast(8)
            it.copy(connection = state, lastContact = lastContact ?: it.lastContact, failure = failure,
                recentFailure = failure ?: it.recentFailure, events = events)
        }
}
