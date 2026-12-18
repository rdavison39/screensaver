package ca.thedavisons.screensaver

internal data class VideoDimensions(val width: Int, val height: Int, val pixelAspect: Float) {
    val valid get() = width > 0 && height > 0
    private val sar get() = pixelAspect.takeIf { it.isFinite() && it > 0f } ?: 1f

    /** Apply track rotation to raw geometry only. Media3 VideoSize already describes the output. */
    fun displayed(rotation: Int?, rotationApplied: Boolean): VideoDimensions =
        if (!rotationApplied && (rotation == 90 || rotation == 270)) VideoDimensions(height, width, 1f / sar)
        else copy(pixelAspect = sar)

    fun fit(viewportWidth: Int, viewportHeight: Int, rim: Int, margin: Float): Pair<Int, Int> {
        val w = width * sar.toDouble()
        val h = height.toDouble()
        val padding = rim * 2
        val scale = minOf((viewportWidth * margin - padding) / w, (viewportHeight * margin - padding) / h)
        return ((w * scale).toInt().coerceAtLeast(1) + padding) to
            ((h * scale).toInt().coerceAtLeast(1) + padding)
    }
}

internal fun trackRotation(degrees: Int): Int? = degrees.takeIf { it == 0 || it == 90 || it == 180 || it == 270 }
