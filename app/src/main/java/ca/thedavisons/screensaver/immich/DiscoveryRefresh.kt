package ca.thedavisons.screensaver.immich

// Owned by the dream's main looper. Tickets use identity to reject obsolete completions.
internal class DiscoveryRefresh {
    class Ticket(val config: DiscoveryConfig, val startedAt: Long)

    private var source: DiscoveryConfig? = null
    private var pending: Ticket? = null
    var urls: List<String> = emptyList()
        private set
    var lastSuccess: Long? = null
        private set
    var successes = 0
        private set
    var failures = 0
        private set
    var incomplete = 0
        private set
    var lastFailure: String? = null
        private set

    fun updateConfig(config: DiscoveryConfig): Boolean {
        if (source?.sameSource(config) == true) return false
        source = config
        pending = null
        urls = emptyList()
        lastSuccess = null
        lastFailure = null
        return true
    }

    fun restore(ticket: Ticket, cached: List<String>, savedAt: Long) {
        if (pending === ticket && lastSuccess == null) { urls = cached; lastSuccess = savedAt }
    }

    fun begin(config: DiscoveryConfig, now: Long): Ticket? {
        if (pending != null || source?.sameSource(config) != true) return null
        return Ticket(config, now).also { pending = it }
    }

    fun success(ticket: Ticket, replacement: List<String>, now: Long): Boolean {
        if (pending !== ticket) return false
        pending = null
        urls = replacement
        lastSuccess = now
        lastFailure = null
        successes++
        return true
    }

    fun fail(ticket: Ticket, reason: String): Boolean {
        if (pending !== ticket) return false
        pending = null
        failures++
        if ("albumSlot=" in reason) incomplete++
        lastFailure = reason
        return true
    }

    fun restoreNewer(config: DiscoveryConfig, replacement: List<String>, savedAt: Long): Boolean {
        if (source?.sameSource(config) != true || savedAt < (lastSuccess ?: Long.MIN_VALUE)) return false
        urls = replacement
        lastSuccess = savedAt
        lastFailure = null
        return true
    }

    fun reset() {
        source = null
        pending = null
    }

    fun cancel(ticket: Ticket) {
        if (pending === ticket) pending = null
    }
}
