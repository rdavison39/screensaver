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

/** Main-thread startup playback gate. Photos are independent; music/video autoplay waits for resolve. */
internal class StartupAudioGate {
    @Volatile private var pending = true
    @Volatile private var automaticAudioAllowed = false
    @Volatile private var diagnostic: String? = null

    fun reset() { pending = true; automaticAudioAllowed = false; diagnostic = null }
    fun isPending() = pending
    /** Non-automatic presentation is allowed once startup adjustment has resolved (success or abort). */
    fun allowsPresentation() = !pending
    /** Automatic music/video playback starts only after a confirmed safe (or preserved-mute) startup. */
    fun allowsAutomaticAudio() = !pending && automaticAudioAllowed
    fun diagnosticMessage(): String? = diagnostic

    fun resolve(result: StartupVolumeResult) {
        automaticAudioAllowed = result.allowAutomaticAudio
        diagnostic = if (result.allowAutomaticAudio) null else result.diagnostic.ifBlank {
            "Startup volume could not be confirmed; automatic music and video playback skipped."
        }
        pending = false
    }
}
