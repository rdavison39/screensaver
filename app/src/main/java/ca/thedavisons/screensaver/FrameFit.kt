package ca.thedavisons.screensaver

internal object FrameFit {
    // Centered fit, allowing at most 5% of the source on either edge.
    fun scale(w: Float, h: Float, dw: Float, dh: Float): Float {
        val fit = minOf(dw / w, dh / h)
        val cover = maxOf(dw / w, dh / h)
        return minOf(cover, fit / .9f)
    }
}
