package ca.thedavisons.screensaver

/** Maximum number of prepared videos kept ahead of the active plan (R6-R14 FR-03/FR-06). */
internal const val VIDEO_RESERVE_AHEAD = 2

/**
 * Bounded, ordered reserve of prepared (or still preparing) videos for automatic rotation.
 * Entries are kept oldest-first; the oldest valid entry is the intended next video and a ready entry
 * may be presented in its place (R6-R14 FR-04). Capacity is fixed at construction and never grows.
 */
internal class VideoReserve<T : Any>(val capacity: Int = VIDEO_RESERVE_AHEAD) {
    private val entries = ArrayList<T>()

    val size: Int get() = entries.size
    fun isEmpty(): Boolean = entries.isEmpty()
    fun isFull(): Boolean = entries.size >= capacity
    fun list(): List<T> = entries.toList()
    fun any(predicate: (T) -> Boolean): Boolean = entries.any(predicate)

    fun add(entry: T): Boolean {
        if (isFull() || entries.any { it === entry }) return false
        entries.add(entry)
        return true
    }

    fun remove(entry: T): Boolean = entries.removeAll { it === entry }

    /** Removes and returns every entry so the caller can release its resources. */
    fun clear(): List<T> {
        val all = entries.toList()
        entries.clear()
        return all
    }
}

/** Result of choosing the next reserve entry. [dropped] must be released by the caller. */
internal data class ReserveChoice<T : Any>(val chosen: T?, val dropped: List<T>, val substituted: Boolean)

/**
 * Chooses the reserve entry to adopt for the next video slot.
 * - Entries rejected by [valid] can no longer be used and are returned in [dropped].
 * - A [ready] entry is preferred over an entry that is still preparing, so a slow or failed
 *   preparation does not delay the slot while another prepared video exists (FR-02/FR-04).
 * - [substituted] is true when the chosen entry is not the first (intended) candidate, i.e. the
 *   intended video was unavailable or not yet ready and another prepared video took its place.
 */
internal fun <T : Any> chooseReserve(entries: List<T>, valid: (T) -> Boolean, ready: (T) -> Boolean): ReserveChoice<T> {
    val dropped = entries.filterNot(valid)
    val kept = entries.filter(valid)
    val readyEntries = kept.filter(ready)
    val chosen = readyEntries.firstOrNull() ?: kept.firstOrNull()
    return ReserveChoice(chosen, dropped, chosen != null && chosen !== entries.firstOrNull())
}
