package ca.thedavisons.screensaver

import kotlin.math.ceil
import kotlin.random.Random

internal enum class VideoClipStart(val key: String, val label: String) {
    INTELLIGENT("intelligent", "Intelligent rotation"),
    BEGINNING("beginning", "Beginning"),
    RANDOM("random", "Random segment");

    companion object {
        fun read(value: String?, legacy: Boolean?): VideoClipStart =
            entries.firstOrNull { it.key == value } ?: when (legacy) {
                true -> RANDOM
                false -> BEGINNING
                null -> INTELLIGENT
            }
    }
}

internal data class SourceSpan(val start: Long, val length: Long) {
    val end get() = start + length
    fun overlaps(other: SourceSpan) = start < other.start + other.length && other.start < start + length
}

/** Union measured source ranges without discarding old coverage. Most recently touched range stays first. */
internal fun mergeSourceSpans(samples: List<SourceSpan>): List<SourceSpan> {
    val ordered = samples.filter { it.start >= 0 && it.length > 0 }.sortedBy { it.start }
    val merged = mutableListOf<SourceSpan>()
    for (sample in ordered) {
        val prior = merged.lastOrNull()
        if (prior != null && sample.start <= prior.end) merged[merged.lastIndex] =
            SourceSpan(prior.start,maxOf(prior.end,sample.end)-prior.start)
        else merged.add(sample)
    }
    return merged.sortedBy { span -> samples.indexOfFirst { it.overlaps(span) || it.end == span.start } }
}

internal fun chooseVideoSpan(
    duration: Long?, cap: Long, policy: VideoShortPolicy, mode: VideoClipStart,
    previous: List<SourceSpan>, random: Random, replay: VideoSegment? = null
): SourceSpan {
    replay?.normalizedRequest?.let { return it }
    replay?.sourceSpanMs?.let { return SourceSpan(replay.start,it) }
    val media = knownVideoDuration(duration)?.coerceAtMost(86_400_000L)
    val start = replay?.start ?: 0L
    val remaining = remainingVideoTime(media, start)
    val speed = replay?.speed ?: policy.speed(remaining, cap)
    val span = ceil(cap * speed.toDouble()).toLong().let { if (remaining == null) it else minOf(it, remaining) }
    if (replay != null || media == null || media <= cap || mode == VideoClipStart.BEGINNING) return SourceSpan(start, span)
    val maxStart = media - span
    if (mode == VideoClipStart.RANDOM) return SourceSpan(random.nextLong(maxStart + 1), span)
    return intelligentSpan(media,span,previous,random)
}

/** Use actual source-time gaps, including edges after the preferred interior is exhausted. */
internal fun intelligentSpan(media: Long, span: Long, previous: List<SourceSpan>, random: Random): SourceSpan {
    val history = previous.filter { it.start in 0 until media && it.length > 0 }
    val gaps = mutableListOf<SourceSpan>()
    var end = 0L
    for (used in history.sortedBy { it.start }) {
        if (used.start > end) gaps.add(SourceSpan(end,used.start-end))
        end = maxOf(end,used.end.coerceAtMost(media))
    }
    if (end < media) gaps.add(SourceSpan(end,media-end))

    fun sample(windows: List<SourceSpan>): SourceSpan? {
        val count = windows.sumOf { it.length / span }
        if (count == 0L) return null
        var target = random.nextLong(count)
        for (window in windows) {
            val slots = window.length / span
            if (target < slots) return SourceSpan(window.start+target*span,span)
            target -= slots
        }
        return null
    }
    val margin = media / 20
    val interior = gaps.mapNotNull { gap ->
        val start = maxOf(gap.start,margin)
        val stop = minOf(gap.end,media-margin)
        (stop-start).takeIf { it >= span }?.let { SourceSpan(start,it) }
    }
    sample(interior)?.let { return it }
    sample(gaps)?.let { return it }
    val latest = history.firstOrNull()
    val maxStart = media-span
    // Preserve the configured clip length when only short gaps remain. Cover the largest
    // unseen remnant with the minimum necessary overlap rather than slowing a long asset.
    val tail = gaps.filter { it.length >= 100L }.maxByOrNull { it.length }
    if (tail != null) {
        val first = (tail.end-span).coerceIn(0L,maxStart)
        val last = tail.start.coerceIn(first,maxStart)
        val chosen = random.nextLong(first,last+1)
        return SourceSpan(if (chosen == latest?.start && first != last) {
            if (chosen == first) last else first
        } else chosen,span)
    }
    val oldest = history.asReversed().map { it.start.coerceIn(0,maxStart) }.firstOrNull { it != latest?.start }
    return SourceSpan(oldest ?: random.nextLong(maxStart+1).let { candidate ->
        if (candidate == latest?.start && maxStart > 0L) (candidate+1) % (maxStart+1) else candidate
    }, span)
}

internal fun canFallbackToDirectVideo(mp4: Boolean, fixture: Boolean, normalizedRetry: Boolean, reason: String): Boolean =
   mp4 && !fixture && !normalizedRetry && reason in
       setOf("timeout", "service_auth", "service_unavailable", "busy", "range_unsupported",
           "vpn_unavailable", "vpn_unverified", "vpn_route", "vpn_dns", "tls_unverified", "route_unavailable")

internal enum class VideoTestMode { CONTINUOUS, SUITE }

internal data class VideoSuiteCase(
    val reference: String, val label: String, val format: String, val rotation: Int,
    val startMillis: Long, val expectation: String, val marker: String
) {
    fun labelLine() = "$reference $label • $format • ${rotation}° • start ${startMillis / 1000.0}s"
}

internal class VideoTestProgress {
    var visible = false
    var readiness = "not_tested"
    var outcome = "not_tested"
    var visual = "not_tested"
    var surface = "unknown"
    fun summary() = "readiness=$readiness surface=$surface frame=${if (visible) "reported" else "unverified"} outcome=$outcome owner_visual=$visual"
}
