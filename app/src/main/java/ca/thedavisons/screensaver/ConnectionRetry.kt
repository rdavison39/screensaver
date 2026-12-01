package ca.thedavisons.screensaver

internal class ConnectionRetry {
    var lastSuccess: Long? = null
        private set
    var failure: String? = null
        private set
    var retryAt = 0L
        private set
    private var failures = 0

    fun succeeded(wallTime: Long) {
        lastSuccess = wallTime
        failure = null
        retryAt = 0
        failures = 0
    }

    fun failed(now: Long, reason: String) {
        failure = reason
        failures = (failures + 1).coerceAtMost(5)
        retryAt = now + if (reason == AUTH || reason == CONFIG) 300_000L
            else (5_000L shl (failures - 1)).coerceAtMost(60_000L)
    }

    companion object {
        const val AUTH = "Immich rejected the credentials"
        const val CONFIG = "Invalid Immich configuration"
        const val UNAVAILABLE = "Immich is temporarily unavailable"

        fun discoveryFailure(reason: String): String? = when {
            reason == "invalid_server" || reason == "not_configured" -> CONFIG
            Regex("http_40[13](?![0-9])").containsMatchIn(reason) -> AUTH
            Regex("http_5[0-9]{2}|http_429|timeout|network_error").containsMatchIn(reason) -> UNAVAILABLE
            else -> null
        }
    }
}

internal fun inventoryRefreshDelay(savedAt: Long, now: Long, minutes: Int): Long {
    val age = now - savedAt
    return if (age < 0) 0L else (minutes * 60_000L - age).coerceAtLeast(0L)
}

internal class OfflineOrder {
    private val played = linkedSetOf<String>()
    private val previouslyDisplayed = linkedSetOf<String>()

    fun candidates(eligible: List<String>, avoid: Set<String>): List<String> {
        val available = eligible.filterNot { it in avoid }
        val current = eligible.toSet()
        played.retainAll(current)
        previouslyDisplayed.retainAll(current)
        if (available.none { it !in played }) played.clear()
        return available.filterNot { it in played }
    }

    fun hasPlayed(asset: String): Boolean = asset in previouslyDisplayed

    fun displayed(asset: String) {
        played.add(asset)
        previouslyDisplayed.add(asset)
    }
}
