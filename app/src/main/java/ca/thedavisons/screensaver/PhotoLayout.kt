package ca.thedavisons.screensaver

internal object PhotoLayout {
    fun split(width: Float, leftAspect: Float, rightAspect: Float): Float =
        width * leftAspect / (leftAspect + rightAspect)

    fun fitScale(width: Float, height: Float, panelWidth: Float, panelHeight: Float): Float =
        minOf(panelWidth / width, panelHeight / height)
}
