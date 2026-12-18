package ca.thedavisons.screensaver

import kotlin.math.abs
import kotlin.math.roundToLong

internal enum class ShortVideoHandling(val preference: String, val label: String) {
    NORMAL("normal", "Normal"),
    SLOW("slow", "Intelligent slow motion"),
    SKIP("skip", "Skip short videos");

    companion object {
        fun read(value: String?) = entries.firstOrNull { it.preference == value } ?: SLOW
    }
}

internal data class VideoShortPolicy(val handling: ShortVideoHandling, val minimumSeconds: Int) {
    companion object {
        val minimumChoices = listOf(0, 1, 2, 3, 5, 7)
        fun read(handling: String?, minimum: Int?) = VideoShortPolicy(
            ShortVideoHandling.read(handling), minimum?.takeIf { it in minimumChoices } ?: 2
        )
    }

    fun threshold(cap: Long): Long {
        val minimum = minimumSeconds * 1000L
        return if (handling == ShortVideoHandling.SKIP) maxOf(minimum, cap) else minimum
    }

    fun exclusion(original: Long?, stream: Long?, cap: Long): VideoEnd? {
        val minimum = minimumSeconds * 1000L
        val originalOrStream = knownVideoDuration(original) ?: knownVideoDuration(stream)
        if (originalOrStream != null && originalOrStream < minimum) return VideoEnd.BELOW_MINIMUM
        val actual = knownVideoDuration(stream)
        if (handling == ShortVideoHandling.SKIP &&
            ((originalOrStream != null && originalOrStream < cap) || (actual != null && actual < cap))) {
            return VideoEnd.SHORT_CLIP
        }
        return VideoEnd.DURATION_UNKNOWN.takeIf {
            (originalOrStream == null && minimum > 0L) || (handling == ShortVideoHandling.SKIP && actual == null)
        }
    }

    fun speed(remaining: Long?, cap: Long): Float =
        if (handling == ShortVideoHandling.SLOW && remaining != null && cap > 0) {
            (remaining.toDouble() / cap).coerceIn(.5, 1.0).toFloat()
        } else 1f
}

internal fun knownVideoDuration(value: Long?) = value?.takeIf { it > 0L }

internal fun timingMetadataReady(duration: Long?, readyForMillis: Long) =
    knownVideoDuration(duration) != null || readyForMillis >= 1_200L

internal fun remainingVideoTime(duration: Long?, position: Long): Long? =
    knownVideoDuration(duration)?.let { (it - position).coerceAtLeast(0L) }

internal fun intendedVisibleTime(remaining: Long?, cap: Long, speed: Float): Long =
    remaining?.let { minOf(cap, (it / speed.toDouble()).roundToLong()) } ?: cap

/** At most one normal-speed fallback. A replay needs the original speed. */
internal fun setClipSpeed(requested: Float, replay: Boolean, apply: (Float) -> Float?): Float? {
    fun attempt(speed: Float): Float? = apply(speed)?.takeIf { abs(it - speed) < .0001f }
    return attempt(requested) ?: if (!replay && requested != 1f) attempt(1f) else null
}

internal data class VideoDurationCounts(val verified: Int, val pending: Int, val excluded: Int) {
    val candidates get() = verified + pending
    fun label() = "$candidates candidates ($verified duration-qualified, $pending pending, $excluded excluded)"
}

internal fun Collection<Long?>.videoDurationCounts(threshold: Long): VideoDurationCounts {
    val pending = count { knownVideoDuration(it) == null }
    val excluded = count { knownVideoDuration(it)?.let { duration -> duration < threshold } == true }
    return VideoDurationCounts(size - pending - excluded, pending, excluded)
}
