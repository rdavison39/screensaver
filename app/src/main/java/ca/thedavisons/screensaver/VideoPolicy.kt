package ca.thedavisons.screensaver

import kotlin.random.Random
import ca.thedavisons.screensaver.immich.PhotoSource

/** Pure cadence and motion policy; no player, Android or photo-rotation state. */
internal class VideoCadence {
    private var count = 0
    private val display = mutableSetOf<String>()
    /** Due boundaries that passed without a presented video since the last reset (R6-R14 FR-05). */
    var fallbackPhotos = 0
        private set
    // Called only for a newly selected photograph, not for history replay or a retry tick.
    fun beginPhotoDisplay() { display.clear() }
    fun visible(id: String, fresh: Boolean) { if (fresh && display.add(id)) count++ }
    fun due(every: Int): Boolean = count >= every
    fun lookahead(every: Int, photos: Int): Boolean = count >= (every - photos).coerceAtLeast(1)

    /**
     * A due boundary passed without a presented video (R6-R14 FR-01/FR-05). The video remains due:
     * photographs keep advancing and the next prepared video presents at the next photo boundary.
     * Only [reset] — a presented video, a settings/source change or teardown — clears the due state.
     */
    fun boundaryMissed() { fallbackPhotos++ }
    fun reset() { count = 0; display.clear(); fallbackPhotos = 0 }
}

internal data class VideoSelection(val albums: Set<String>?, val peopleOnly: Boolean)

internal object VideoSourcePolicy {
    fun resolve(source: String, album: String, photoSource: PhotoSource, photoAlbums: List<String>): VideoSelection? =
        when(source) {
            "all" -> VideoSelection(null,false)
            "people" -> VideoSelection(null,true)
            "album" -> album.takeIf { it.isNotBlank() }?.let { VideoSelection(setOf(it),false) }
            "same" -> when(photoSource) {
                PhotoSource.PEOPLE -> VideoSelection(null,true)
                PhotoSource.ALL -> VideoSelection(null,false)
                PhotoSource.ALBUMS -> photoAlbums.filter { it.isNotBlank() }.toSet().takeIf { it.isNotEmpty() }?.let { VideoSelection(it,false) }
            }
            else -> null // fail closed for unknown scope
        }
}

/** In-memory, scoped, expiring single-use request. Never persists a playback command. */
internal class VideoRequestGate<T>(private val lifetimeMs: Long = 120_000L) {
    private var pending: Pair<T,Long>? = null
    fun arm(scope: T, now: Long) { pending = scope to now }
    fun clear() { pending = null }
    fun take(scope: T?, now: Long): Boolean {
        val request = pending; pending = null
        return request != null && scope != null && request.first == scope && now-request.second in 0L..lifetimeMs
    }
}

internal object VideoPolicy {
    fun start(duration: Long, cap: Long, seekable: Boolean, random: Boolean, rng: Random): Long =
        if (random && seekable && duration > cap && cap > 0) rng.nextLong(duration-cap+1) else 0L
    data class Transform(val scale: Float, val x: Float, val y: Float)
    /** Keep the whole framed video within the padded viewport even during combined motion. */
    fun transform(motion: PhotoMotion, fraction: Float, w: Float, h: Float, viewportW: Float, viewportH: Float): Transform {
        val t = fraction.coerceIn(0f,1f)
        val scale = motion.start + (motion.end-motion.start)*t
        val travel = motion.copy(end=maxOf(motion.start,motion.end)).travel(w,h)
        val maxX = ((viewportW-w*scale)/2f).coerceAtLeast(0f)
        val maxY = ((viewportH-h*scale)/2f).coerceAtLeast(0f)
        return Transform(scale, (travel.startX+(travel.endX-travel.startX)*t).coerceIn(-maxX,maxX),
            (travel.startY+(travel.endY-travel.startY)*t).coerceIn(-maxY,maxY))
    }
}

internal class VideoClock(private val cap: Long, private val speed: Float = 1f) {
    var elapsed = 0L; private set
    var sourceProgress = 0L; private set
    private var priorPosition: Long? = null
    private var priorTime = 0L
    private var priorPlaying = false
    var lastProgress = 0L; private set
    fun restartObservation(now: Long) { priorPosition = null; lastProgress = now; priorPlaying = false }
    fun observe(now: Long, position: Long, playing: Boolean) {
        val before = priorPosition
        if (before != null) {
            val delta = position-before
            val time = (now-priorTime).coerceAtLeast(0L)
            if (delta > 0 && delta <= time * speed.toDouble() + 250L) {
                lastProgress = now
                if (playing && priorPlaying) {
                    elapsed = (elapsed + time).coerceAtMost(cap)
                    sourceProgress += delta
                }
            }
        }
        priorPosition = position; priorTime = now; priorPlaying = playing
    }
    fun playingChanged(now: Long, position: Long, playing: Boolean) {
        observe(now, position, priorPlaying)
        priorPlaying = playing
    }

    fun ended() = elapsed >= cap
    fun stalled(now: Long) = now-lastProgress >= 5000L
}
