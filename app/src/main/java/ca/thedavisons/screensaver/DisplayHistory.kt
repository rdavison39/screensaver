package ca.thedavisons.screensaver

/** Current display plus at most twenty previous displays. Replay never consumes shuffle entries. */
internal class DisplayHistory<T>(private val capacity: Int = 21) {
    init { require(capacity > 0) }
    private val entries = mutableListOf<T>()
    private var cursor = -1
    val current: T? get() = entries.getOrNull(cursor)
    val atLatest get() = cursor == entries.lastIndex
    val backCount get() = cursor.coerceAtLeast(0)
    fun values(): List<T> = entries.toList()
    fun append(value: T) {
        check(atLatest)
        entries.add(value)
        if (entries.size > capacity) entries.removeAt(0)
        cursor = entries.lastIndex
    }
    fun updateLatest(value: T) { if (atLatest && cursor >= 0) entries[cursor] = value }
    fun back(): T? = if (cursor > 0) entries[--cursor] else null
    fun forward(): T? = if (!atLatest) entries[++cursor] else null
    /** Release oldest entries first, retaining the currently viewed display. On pressure
     * while replaying, discard furthest forward entries only if necessary. */
    fun trimTo(maxEntries: Int) {
        require(maxEntries > 0)
        while (entries.size > maxEntries) {
            if (cursor > 0) { entries.removeAt(0); cursor-- }
            else entries.removeAt(entries.lastIndex)
        }
    }
    fun clear() { entries.clear(); cursor = -1 }
}
