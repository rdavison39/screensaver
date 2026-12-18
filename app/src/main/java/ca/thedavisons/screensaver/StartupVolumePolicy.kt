package ca.thedavisons.screensaver

/** Single startup volume setting. [maximum] is an actual TV volume index, not a percentage. */
internal data class StartupVolumePolicy(
    val maximum: Int = 35
) {
    fun target(current: Int, max: Int, min: Int = 0): Int {
        val floor = min.coerceAtLeast(0)
        val ceiling = max.coerceAtLeast(floor)
        val allowedMaximum = maximum.coerceIn(floor, ceiling)
        return minOf(current, allowedMaximum)
    }
}
