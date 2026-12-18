package ca.thedavisons.screensaver

import java.io.IOException
import java.io.InterruptedIOException
import javax.net.ssl.SSLException

internal enum class SpotifySignal { PLAYBACK, CONTROLS }

internal enum class SpotifyIssue(val label: String, val reachable: Boolean = false) {
    TIMEOUT("timed out"), NETWORK("could not reach Spotify"), TLS("could not verify HTTPS"),
    AUTH("authorization was rejected", true), PERMISSION("Spotify denied permission", true),
    NO_DEVICE("the requested player was not found", true), RATE_LIMIT("Spotify asked to wait before retrying", true),
    RESPONSE("Spotify returned an unexpected response", true), OTHER("could not confirm the result")
}

internal fun spotifyHttpIssue(code: Int) = when (code) {
    401 -> SpotifyIssue.AUTH
    403 -> SpotifyIssue.PERMISSION
    404 -> SpotifyIssue.NO_DEVICE
    429 -> SpotifyIssue.RATE_LIMIT
    else -> SpotifyIssue.RESPONSE
}

internal class SpotifyCapabilityFailure(val issue: SpotifyIssue, val capability: String) :
    Exception("$capability: ${issue.label}.")

internal fun spotifyIssue(error: Exception) = when (error) {
    is SpotifyCapabilityFailure -> error.issue
    is SSLException -> SpotifyIssue.TLS
    is InterruptedIOException -> SpotifyIssue.TIMEOUT
    is IOException -> SpotifyIssue.NETWORK
    is org.json.JSONException -> SpotifyIssue.RESPONSE
    else -> SpotifyIssue.OTHER
}

internal data class SpotifyReading(val label: String, val at: Long, val issue: SpotifyIssue? = null,
                                   val authenticated: Boolean = issue == null) {
    fun recent(now: Long) = now - at in 0..75_000L
    fun detail(now: Long) = if (recent(now)) label else "Stale · $label"
}

/** Separate API evidence for playback reads and control writes, scoped to the selected account. */
internal class SpotifyEvidence {
    internal data class Ticket(val generation: Long, val request: Long, val signal: SpotifySignal)
    private var account: String? = null
    private var generation = 0L
    private var request = 0L
    private val latest = mutableMapOf<SpotifySignal, Long>()
    private val readings = mutableMapOf<SpotifySignal, SpotifyReading>()

    @Synchronized
    fun reset() {
        generation++
        latest.clear()
        readings.clear()
    }

    @Synchronized
    fun begin(id: String?, signal: SpotifySignal): Ticket {
        select(id)
        return Ticket(generation, ++request, signal).also { latest[signal] = it.request }
    }

    @Synchronized
    fun finish(ticket: Ticket, reading: SpotifyReading) {
        if (ticket.generation == generation && latest[ticket.signal] == ticket.request) {
            readings[ticket.signal] = reading
        }
    }

    @Synchronized
    fun snapshot(id: String?): Map<SpotifySignal, SpotifyReading> {
        select(id)
        return readings.toMap()
    }

    private fun select(id: String?) {
        if (account != id) {
            account = id
            reset()
        }
    }
}

internal fun spotifyOverlayStatus(message: String, reading: SpotifyReading?, now: Long): String {
    val advisory = reading?.takeIf { it.recent(now) && it.issue != null }?.label.orEmpty()
    return listOf(message, advisory).filter(String::isNotBlank).distinct().joinToString("  •  ")
}
