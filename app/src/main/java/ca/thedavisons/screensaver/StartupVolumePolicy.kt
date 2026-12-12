package ca.thedavisons.screensaver

internal enum class StartupVolumeMode(val label: String) {
    MATCH("Match TV volume"), RELATIVE("Percentage of TV volume"),
    FIXED("Fixed startup volume"), LAST("Remember last ScreenSaver volume")
}
internal data class StartupVolumePolicy(
    val mode: StartupVolumeMode = StartupVolumeMode.RELATIVE,
    val relative: Int = 75, val fixed: Int = 15, val maximum: Int = 25,
    val fade: Boolean = true, val respectMute: Boolean = true
) {
    fun target(current: Int, max: Int, last: Int?, min: Int = 0): Int {
        val ceiling = max.coerceAtLeast(min)
        fun percent(n: Int) = (ceiling * n.coerceIn(0,100) + 50) / 100
        val desired = when(mode) {
            StartupVolumeMode.MATCH -> current
            StartupVolumeMode.RELATIVE -> (current * relative.coerceIn(10,100) + 50) / 100
            StartupVolumeMode.FIXED -> percent(fixed)
            StartupVolumeMode.LAST -> last?.let { percent(it) } ?: current
        }
        return desired.coerceAtMost(percent(maximum)).coerceIn(min,ceiling)
    }
}
