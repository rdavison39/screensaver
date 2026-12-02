package ca.thedavisons.screensaver

import kotlin.random.Random

internal data class PhotoMotion(val kind: Kind, val start: Float, val end: Float, val x: Float, val y: Float,
    val direction: Direction? = null) {
    enum class Kind { EXPAND, SHRINK, PAN }
    enum class Direction(val dx: Int, val dy: Int) {
        RIGHT(1,0), LEFT(-1,0), DOWN(0,1), UP(0,-1),
        DOWN_RIGHT(1,1), DOWN_LEFT(-1,1), UP_RIGHT(1,-1), UP_LEFT(-1,-1)
    }
    data class Travel(val startX: Float, val startY: Float, val endX: Float, val endY: Float)
    fun travel(width: Float, height: Float): Travel {
        val d = direction ?: return Travel(0f,0f,0f,0f)
        val margin = (end - 1f).coerceAtLeast(0f) / 2f
        val dx = width.coerceAtLeast(0f) * margin * d.dx
        val dy = height.coerceAtLeast(0f) * margin * d.dy
        return Travel(-dx,-dy,dx,dy)
    }
    companion object {
        fun choose(random: Random, previous: PhotoMotion? = null): PhotoMotion {
            val roll = random.nextFloat()
            val kind = when { roll < .35f -> Kind.EXPAND; roll < .70f -> Kind.SHRINK; else -> Kind.PAN }
            val large = 1f + (if (kind == Kind.PAN) .05f + random.nextFloat() * .05f else .04f + random.nextFloat() * .06f)
            val x = .15f + random.nextFloat() * .7f
            val y = .15f + random.nextFloat() * .7f
            return when (kind) {
                Kind.EXPAND -> PhotoMotion(kind, 1f, large, x, y)
                Kind.SHRINK -> PhotoMotion(kind, large, 1f, x, y)
                Kind.PAN -> {
                    val choices = Direction.values().filter { it != previous?.direction }
                    PhotoMotion(kind, large, large, x, y, choices[random.nextInt(choices.size)])
                }
            }
        }
    }
}
