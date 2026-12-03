package ca.thedavisons.screensaver

internal object PhotoLayout {
    fun split(width: Float, leftAspect: Float, rightAspect: Float): Float =
        width * leftAspect / (leftAspect + rightAspect)

    /** Location of the dual-photo seam in untransformed view coordinates. */
    fun dividerX(viewWidth: Float, imageWidth: Float, imageScale: Float, splitFraction: Float?): Float? {
        if (splitFraction == null || splitFraction <= 0f || splitFraction >= 1f ||
            viewWidth <= 0f || imageWidth <= 0f || imageScale <= 0f) return null
        val x = (viewWidth - imageWidth * imageScale) / 2f + imageWidth * imageScale * splitFraction
        return x.takeIf { it > 0f && it < viewWidth }
    }
    fun dividerWidth(viewWidth: Float): Float = maxOf(1f, viewWidth / 1440f)

    fun fitScale(width: Float, height: Float, panelWidth: Float, panelHeight: Float): Float =
        minOf(panelWidth / width, panelHeight / height)
}
