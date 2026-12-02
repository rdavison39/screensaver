package ca.thedavisons.screensaver

internal object FrameBlur {
    // Repeated separable binomial kernel approximates Gaussian blur; clamp edges.
    fun apply(input: IntArray, width: Int, height: Int): IntArray {
        require(width > 0 && height > 0 && input.size == width * height)
        var src = input.copyOf()
        var dst = IntArray(src.size)
        val weights = intArrayOf(1, 4, 6, 4, 1)
        repeat(12) { pass ->
            for (y in 0 until height) for (x in 0 until width) {
                var r = 0; var g = 0; var b = 0
                for (k in -2..2) {
                    val xx = if (pass % 2 == 0) (x+k).coerceIn(0,width-1) else x
                    val yy = if (pass % 2 == 1) (y+k).coerceIn(0,height-1) else y
                    val c = src[yy*width+xx]; val weight = weights[k+2]
                    r += ((c ushr 16) and 255)*weight
                    g += ((c ushr 8) and 255)*weight
                    b += (c and 255)*weight
                }
                dst[y*width+x] = (0xff shl 24) or (((r+8)/16) shl 16) or (((g+8)/16) shl 8) or ((b+8)/16)
            }
            val swap = src; src = dst; dst = swap
        }
        return src
    }
}
