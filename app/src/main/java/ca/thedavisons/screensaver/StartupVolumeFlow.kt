package ca.thedavisons.screensaver

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

internal interface StartupVolumeTask { fun cancel() }

internal interface StartupVolumeScheduler {
    fun now(): Long
    fun postDelayed(delayMs: Long, action: () -> Unit): StartupVolumeTask
}

internal class AndroidStartupVolumeScheduler : StartupVolumeScheduler {
    private val handler = Handler(Looper.getMainLooper())
    override fun now(): Long = SystemClock.elapsedRealtime()
    override fun postDelayed(delayMs: Long, action: () -> Unit): StartupVolumeTask {
        val runnable = Runnable { action() }
        handler.postDelayed(runnable, delayMs.coerceAtLeast(0L))
        return object : StartupVolumeTask {
            override fun cancel() { handler.removeCallbacks(runnable) }
        }
    }
}

internal enum class StartupVolumeOutcome {
    COMPLETE,
    MUTED,
    FIXED,
    ABORTED_MANUAL,
    ABORTED_UNEXPECTED,
    ABORTED_MUTE,
    ABORTED_NO_PROGRESS,
    ABORTED_TIMEOUT,
    ABORTED_LIMIT,
    ABORTED_OWNERSHIP,
    ABORTED_STOPPED,
    FAILED
}

internal data class StartupVolumeResult(
    val outcome: StartupVolumeOutcome,
    val original: Int,
    val configuredMaximum: Int,
    val target: Int,
    val settled: Int,
    val steps: Int,
    val durationMs: Long,
    val receiverOverride: Boolean,
    val allowAutomaticAudio: Boolean,
    val diagnostic: String
) {
    val success: Boolean get() = outcome == StartupVolumeOutcome.COMPLETE ||
        outcome == StartupVolumeOutcome.MUTED || outcome == StartupVolumeOutcome.FIXED
    val aborted: Boolean get() = !success
}

/** Actual device indices for the transient startup overlay. */
internal data class StartupVolumeProgress(val minimum: Int, val maximum: Int, val target: Int, val current: Int) {
    val currentFraction: Float get() = fraction(current)
    val targetFraction: Float get() = fraction(target)
    private fun fraction(value: Int): Float =
        ((value - minimum).toFloat() / (maximum - minimum).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/** Spotify waits for the bounded attempt to finish; the result cannot veto playback. */
internal class StartupAudioGate {
    @Volatile private var pending = true
    @Volatile private var automaticAudioAllowed = false
    @Volatile private var diagnostic: String? = null

    fun reset() { pending = true; automaticAudioAllowed = false; diagnostic = null }
    fun isPending() = pending
    /** Video presentation is independent of the volume attempt. */
    fun allowsPresentation() = true
    /** Audio startup begins after adjustment finishes, regardless of the volume outcome. */
    fun allowsAutomaticAudio() = !pending && automaticAudioAllowed
    fun diagnosticMessage(): String? = diagnostic

    fun resolve(result: StartupVolumeResult) {
        automaticAudioAllowed = true
        diagnostic = if (result.success) null else result.diagnostic.ifBlank {
            "Startup volume adjustment did not finish at the configured maximum; playback continues."
        }
        pending = false
    }
}
