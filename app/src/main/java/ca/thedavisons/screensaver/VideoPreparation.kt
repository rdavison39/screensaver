package ca.thedavisons.screensaver

internal enum class VideoDurationMode(val setting: String) {
    MATCH("match"), CUSTOM("custom");

    companion object {
        val customSeconds = listOf(5, 7, 10, 15, 20, 30, 60)

        fun read(setting: String?) = if (setting == CUSTOM.setting) CUSTOM else MATCH
        fun validateCustom(seconds: Int) = seconds.takeIf { it in customSeconds } ?: 15
    }

    fun effectiveMillis(photoMillis: Long, custom: Int): Long =
        if (this == MATCH) photoMillis else validateCustom(custom) * 1000L
}

internal data class VideoSegment(val id: String, val start: Long, val cap: Long, val speed: Float = 1f,
                                 val sourceSpanMs: Long? = null, val normalizedRequest: SourceSpan? = null,
                                 val measuredOutput: SourceSpan? = null, val cinematicMs: Int = 0)

internal fun clipCap(currentCap: Long, replay: VideoSegment?) = replay?.cap ?: currentCap

internal class VideoFailures {
    private val rejected = linkedMapOf<String, Pair<Int,Long>>()
    private var retryAt = 0L
    fun playable(id: String, now: Long = Long.MIN_VALUE) = rejected[id]?.let { now >= it.second } ?: true
    fun automaticAllowed(now: Long) = now >= retryAt
    fun defer(now: Long) { retryAt = now + 5_000L }
    fun reject(id: String, now: Long): Int {
        val count = ((rejected.remove(id)?.first ?: 0)+1).coerceAtMost(5)
        rejected[id] = count to (now + 15_000L * (1 shl (count-1)))
        while (rejected.size > 512) rejected.remove(rejected.keys.first())
        defer(now)
        return count
    }
    fun skipBriefly(id: String, now: Long) {
        if (id in rejected && !playable(id,now)) return
        rejected.remove(id)
        rejected[id] = 0 to (now+8_000L)
        while (rejected.size > 512) rejected.remove(rejected.keys.first())
    }
    fun success(id: String) { rejected.remove(id) }
    fun reset() { rejected.clear(); retryAt = 0L }
}

internal enum class VideoStart { AUTOMATIC, FORCED, HISTORY }

internal enum class VideoEnd(val code: String, val userMessage: String) {
    CAP("cap", ""),
    NATURAL_END("natural_end", ""),
    TIMEOUT("prepare_timeout", "No usable video frame within 20 seconds. Check video diagnostics or try a known MP4."),
    HANDOFF_TIMEOUT("handoff_timeout", "The frame was ready, but playback could not start. Close any open panels and try again."),
    NO_FRAME("no_frame", "The clip ended before a usable frame. Try a different video."),
    UNSUPPORTED("unsupported_video", "The TV could not decode this video. Try a known H.264 MP4."),
    NETWORK("network_error", "Could not read the video. Check the Immich connection and video permissions."),
    PLAYER("player_error", "The TV could not play this clip. Check video diagnostics."),
    PREPARE("prepare_error", "Could not prepare the video. Check video diagnostics."),
    PREPARATION_REQUIRED("preparation_service_required", "This video requires the preparation service."),
    PREPARATION_SERVICE("preparation_service_error", "Video preparation was unavailable. Check service settings and diagnostics."),
    REPLAY_START("replay_start_unavailable", "The saved video segment is no longer available."),
    REPLAY_SPEED("replay_speed_unavailable", "The TV could not restore the saved playback speed."),
    SPEED_UNAVAILABLE("speed_unavailable", "The TV could not set a supported playback speed."),
    SEEK_UNAVAILABLE("seek_unavailable", "Could not reach the selected segment. Try setting Clip start to Beginning."),
    BELOW_MINIMUM("below_minimum", "The video is shorter than the configured minimum."),
    SHORT_CLIP("shorter_than_cap", "Skip short videos excludes this clip because it is shorter than the video duration."),
    DURATION_UNKNOWN("duration_unknown", "The player could not verify the minimum duration for this video."),
    STALL("stall", "Video playback stopped progressing. Check the connection or try another video.");

    val failed get() = this != CAP && this != NATURAL_END
    val durationRejected get() = this == BELOW_MINIMUM || this == SHORT_CLIP || this == DURATION_UNKNOWN
    val suppressAsset get() = when (this) {
        TIMEOUT, NO_FRAME, UNSUPPORTED, NETWORK, PLAYER, PREPARE, STALL -> true
        else -> false
    }
}

/** Coordinates one preparation budget and admits callbacks from only the current output. */
internal class VideoPreparation(val start: VideoStart, startedAt: Long, private val exactReplay: Boolean = start == VideoStart.HISTORY) {
    companion object {
        const val BUDGET_MS = 20_000L
        private const val OUTPUT_WAIT_MS = 4_000L
        private const val SEEK_WAIT_MS = 6_000L
        private const val RETRY_RESERVE_MS = 2_000L
    }

    enum class Retry { BEGINNING, SURFACE }

    val deadline = startedAt + BUDGET_MS
    var output = 0L
        private set
    var shown = false
        private set
    var paused = false
    var target: Long? = null
        private set
    var rendered = false
        private set
    private var seekAt: Long? = null
    private var readyAt: Long? = null
    private var openedAt = startedAt
    private var cancelled = false

    fun openOutput(now: Long): Long {
        check(!shown && !cancelled)
        openedAt = now
        target = null
        rendered = false
        seekAt = null
        readyAt = null
        return ++output
    }

    fun owns(token: Long) = !cancelled && token == output
    fun select(position: Long, now: Long) {
        target = position
        if (position > 0L) {
            seekAt = now
            rendered = false
        }
    }

    fun ready(value: Boolean, now: Long) {
        readyAt = if (value) readyAt ?: now else null
    }

    fun firstFrame(token: Long, renderTime: Long): Boolean {
        if (!owns(token) || rendered || expired(renderTime) || renderTime < openedAt ||
            seekAt?.let { renderTime <= it } == true) return false
        rendered = true
        return true
    }

    fun expired(now: Long) = now >= deadline

    fun retry(
        now: Long, texture: Boolean, surfaceBound: Boolean, usableLayout: Boolean, canRetrySeek: Boolean,
        observedPosition: Long? = null
    ): Retry? {
        if (deadline - now < RETRY_RESERVE_MS) return null
        val seek = seekAt
        val seekUnresolved = !rendered || observedPosition?.let { !positionMatches(it) } == true
        if (canRetrySeek && seekUnresolved && seek != null && now - seek >= SEEK_WAIT_MS) return Retry.BEGINNING
        val waitingForFrame = readyAt?.let { now - it >= OUTPUT_WAIT_MS } == true
        val waitingForSurface = !surfaceBound && now - openedAt >= OUTPUT_WAIT_MS
        return Retry.SURFACE.takeIf { texture && usableLayout && !rendered && (waitingForFrame || waitingForSurface) }
    }

    fun positionMatches(position: Long): Boolean {
        val requested = target ?: return false
        val tolerance = if (exactReplay) 100L else 1500L
        return kotlin.math.abs(position - requested) < tolerance
    }

    fun outputReady(position: Long, layoutReady: Boolean): Boolean =
        layoutReady && rendered && readyAt != null && positionMatches(position)

    fun canAdmit(now: Long, position: Long, layoutReady: Boolean, safeBoundary: Boolean): Boolean =
        !cancelled && !shown && !expired(now) && safeBoundary && outputReady(position, layoutReady) &&
            (!paused || start == VideoStart.HISTORY)

    fun admit(now: Long, position: Long, layoutReady: Boolean, safeBoundary: Boolean): Boolean {
        if (!canAdmit(now, position, layoutReady, safeBoundary)) return false
        shown = true
        return true
    }

    fun cancel() { cancelled = true }
}
