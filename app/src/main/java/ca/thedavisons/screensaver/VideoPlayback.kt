package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.view.Gravity
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Log as MediaLog
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Owns one decoder and its attached output. All transitions run on the dream's main looper. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class VideoPlayback(
    private val context: Context,
    private val host: FrameLayout,
    private val handler: Handler,
    private val random: Random,
    private val canPresent: () -> Boolean,
    private val visible: (VideoSegment, Bitmap?, () -> Unit) -> Unit,
    private val retain: (Bitmap?, android.graphics.RectF?) -> Unit,
    private val qualified: (VideoWatch) -> Unit,
    private val finished: (VideoEnd, Boolean, VideoWatch) -> Unit
) {
    private var session: VideoPreparation? = null
    private var presentationCommitted = false
    private var ending = false
    private var player: ExoPlayer? = null
    private var frame: FrameLayout? = null
    private var texture: TextureView? = null
    private var surface: SurfaceView? = null
    private var auth: ImmichAuthConfig? = null
    private var id = ""
    private var cap = 15_000L
    private var replay: VideoSegment? = null
    private var originalDuration: Long? = null
    private var prepared: PreparedMedia? = null
    private var guardDirectFormat = false
    private val normalized get() = prepared?.file != null
    private var shortClips = VideoShortPolicy.read(null, null)
    private var effectiveSpeed = 1f
    private var cinematicRequested = 0
    private var cinematicRamp = 0L
    private var cinematicFailed = false
    private var lastRampSpeed = 1f
    private var durationReadySince: Long? = null
    private var nextProgressAt = 0L
    private var renderedStart = 0L
    private var sourceStart: Long? = null
    private var sourceEnd: Long? = null
    private var savedLength: Long? = null
    private var preparedRequest: SourceSpan? = null
    private var reportedPresentation = false
    private var randomStart = false
    private var intelligentWindow = false
    private var selectedStart: Long? = null
    private var decoderReleaseFailed = false
    private var startedAt = 0L
    private var outputBound = false
    private var usableLayout = false
    private var motionRequested = true
    private var useTexture = true
    private var animated = true
    private var performanceChecked = false
    private var motion: PhotoMotion? = null
    private var previousMotion: PhotoMotion? = null
    private var motionLength = 0L
    private var clock = VideoClock(cap)
    private var size = VideoSize.UNKNOWN
    private var inputFormat: Format? = null

    init {
        host.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                frame?.let { it.layoutParams = fittedLayout(it) }
            }
        }
    }
    val active get() = session != null
    val displayed get() = session?.shown == true
    val intent get() = session?.start
    val segment get() = VideoSegment(id, renderedStart, cap, effectiveSpeed,savedLength,preparedRequest,prepared?.observedSource,cinematicRequested)
    val elapsed get() = clock.elapsed
    val duration get() = originalDuration ?: streamDuration
    val measuredOriginalDuration get() = if (normalized) prepared?.sourceDuration else streamDuration
    private val streamDuration get() = knownVideoDuration(player?.duration)

    fun watch(completed: Boolean = false): VideoWatch = if (!presentationCommitted)
        VideoWatch(0,null) else VideoWatch(clock.elapsed,observedCoverage(sourceStart,clock.sourceProgress,sourceEnd),completed)

    private val network = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()

    private val tick = object : Runnable {
        override fun run() {
            val plan = session ?: return
            val now = SystemClock.elapsedRealtime()
            if (plan.shown) {
                if (!plan.paused && presentationCommitted && !ending) {
                    player?.let { p ->
                        clock.observe(now, p.currentPosition, p.isPlaying)
                        if (!reportedPresentation && clock.elapsed >= VIDEO_PRESENTED_MS) {
                            reportedPresentation = true
                            qualified(watch())
                        }
                        updateCinematic(p)
                        checkMotionPerformance(p)
                        updateMotion()
                        if (clock.elapsed >= nextProgressAt) {
                            stage("playback_progress", playbackTiming(p))
                            nextProgressAt += 5_000L
                        }
                    }
                    when {
                        clock.ended() -> finish(VideoEnd.CAP)
                        clock.stalled(now) -> finish(VideoEnd.STALL)
                    }
                }
            } else if (plan.expired(now)) {
                stage("deadline", when {
                    !outputBound -> "surface_unavailable"
                    !plan.rendered -> "first_frame_missing"
                    !usableLayout -> "layout_unusable"
                    else -> "handoff_pending"
                })
                val position = player?.currentPosition ?: -1L
                val ready = plan.outputReady(position, usableLayout && outputBound)
                val unresolvedSeek = (plan.target ?: 0L) > 0L && outputBound &&
                    (!plan.rendered || !plan.positionMatches(position))
                finish(when {
                    ready -> VideoEnd.HANDOFF_TIMEOUT
                    unresolvedSeek && replay != null -> VideoEnd.REPLAY_START
                    unresolvedSeek -> VideoEnd.SEEK_UNAVAILABLE
                    else -> VideoEnd.TIMEOUT
                })
            } else if (player == null) {
                if (host.isAttachedToWindow && host.width > 0 && host.height > 0) {
                    useTexture = motionRequested && host.isHardwareAccelerated
                    animated = useTexture
                    stage("surface_selected", when {
                        useTexture -> "TextureView motion_requested hardware_accelerated"
                        motionRequested -> "SurfaceView hardware_acceleration_unavailable"
                        else -> "SurfaceView stationary_setting"
                    })
                    openOutput(plan)
                }
            } else {
                updateOutput()
                val p = player ?: return
                if (p.playbackState == Player.STATE_READY) selectStart(p, plan, now)
                if (session !== plan) return
                if (plan.start != VideoStart.AUTOMATIC) present()
                if (session === plan && !plan.shown) {
                    plan.retry(now, useTexture, outputBound, host.width > 0 && host.height > 0, randomStart, p.currentPosition)
                        ?.let { retry(plan, it, if (outputBound) "first_frame_missing" else "surface_unavailable") }
                }
            }
            if (session === plan) handler.postDelayed(this, 50L)
        }
    }

    fun start(
        config: ImmichAuthConfig?, asset: String, originalDuration: Long?, settings: VideoSettings, durationCap: Long,
        intent: VideoStart, replay: VideoSegment?, paused: Boolean, span: SourceSpan, media: PreparedMedia?
    ): Boolean {
        if (active || decoderReleaseFailed) return false
        presentationCommitted = false
        ending = false
        startedAt = SystemClock.elapsedRealtime()
        session = VideoPreparation(intent,startedAt,replay != null || intent == VideoStart.HISTORY).also { it.paused = paused }
        auth = config
        id = asset
        this.replay = replay
        this.originalDuration = media?.sourceDuration ?: knownVideoDuration(originalDuration)
        prepared = media
        guardDirectFormat = media == null
        shortClips = settings.shortClips
        effectiveSpeed = 1f
        cinematicRequested = replay?.cinematicMs ?: if(settings.cinematic) settings.cinematicMs else 0
        cinematicRamp = 0L
        cinematicFailed = false
        lastRampSpeed = 1f
        nextProgressAt = 1_000L
        cap = clipCap(durationCap, replay)
        intelligentWindow = settings.clipStart == VideoClipStart.INTELLIGENT && replay == null && !normalized && span.start > 0L
        randomStart = settings.clipStart != VideoClipStart.BEGINNING && replay == null && !normalized && !intelligentWindow
        selectedStart = media?.sourceStart ?: span.start
        motionRequested = settings.motion
        performanceChecked = false
        renderedStart = 0L
        sourceStart = null
        sourceEnd = null
        savedLength = null
        preparedRequest = span.takeIf { normalized }.let { requested ->
            requested?.copy(start=media?.sourceStart ?: requested.start)
        }
        reportedPresentation = false
        clock = VideoClock(cap)
        val chosen = PhotoMotion.choose(random, previousMotion)
        previousMotion = chosen
        motion = if (chosen.kind == PhotoMotion.Kind.PAN) when (random.nextInt(3)) {
            0 -> chosen.copy(start = 1f)
            1 -> chosen.copy(end = 1f)
            else -> chosen
        } else chosen
        val handling = if (replay == null) shortClips.handling.preference else "saved_segment"
        stage("preparing", "${intent.name.lowercase()} handling=$handling " +
            "minimum_ms=${shortClips.minimumSeconds * 1000L} cap_ms=$cap original_ms=${this.originalDuration ?: "unknown"}")
        handler.post(tick)
        return true
    }

    /** Automatic playback calls this at an eligible slideshow boundary. */
    fun present(): Boolean {
        val plan = session ?: return false
        val p = player ?: return false
        val now = SystemClock.elapsedRealtime()
        updateOutput()
        val position = p.currentPosition.coerceAtLeast(0L)
        val layoutReady = usableLayout && outputBound
        val safeBoundary = canPresent()
        if (!plan.canAdmit(now, position, layoutReady, safeBoundary)) return false
        val requestedStart = plan.target ?: return false
        val remaining = remainingVideoTime(streamDuration, position)
        val saved = replay
        val replayLength = saved?.sourceSpanMs
        if (saved != null && ((saved.normalizedRequest != null && !normalized) ||
            (replayLength != null && remaining?.let { it+100L < replayLength } == true) ||
            (saved.measuredOutput != null && saved.measuredOutput != prepared?.observedSource))) {
            finish(VideoEnd.REPLAY_START)
            return false
        }
        if (guardDirectFormat && !compatibleWithoutService(inputFormat)) {
            finish(VideoEnd.PREPARATION_REQUIRED)
            return false
        }
        if (replay == null && requestedStart > 0L && remaining?.let { it < cap } == true) {
            if (randomStart && plan.deadline - now >= 2_000L) retry(plan, VideoPreparation.Retry.BEGINNING, "insufficient_remaining")
            else finish(VideoEnd.SEEK_UNAVAILABLE)
            return false
        }
        val requestedSpeed = replay?.speed ?: shortClips.speed(remaining, cap)
        val speed = setClipSpeed(requestedSpeed, replay != null) { value ->
            try {
                p.playbackParameters = PlaybackParameters(value)
                p.playbackParameters.speed
            } catch (_: RuntimeException) { null }
        }
        stage("playback_speed", "requested=$requestedSpeed effective=${speed ?: "unavailable"}")
        if (speed == null) {
            finish(if (replay != null) VideoEnd.REPLAY_SPEED else VideoEnd.SPEED_UNAVAILABLE)
            return false
        }
        if (!plan.admit(SystemClock.elapsedRealtime(), position, layoutReady, safeBoundary)) return false
        val observed = prepared?.observedSource.takeIf { normalized }
        sourceStart = if (normalized) observed?.start?.plus(position) else position
        sourceEnd = if (normalized) observed?.end else streamDuration
        renderedStart = sourceStart ?: (prepared?.sourceStart ?: 0L) + position
        effectiveSpeed = speed
        motionLength = intendedVisibleTime(remaining, cap, speed)
        cinematicRamp = CinematicEnding.duration(cinematicRequested>0,cinematicRequested,motionLength)
        lastRampSpeed = speed
        clock = VideoClock(if(cinematicRamp>0) motionLength else cap, speed)
        savedLength = kotlin.math.ceil(motionLength*speed.toDouble()).toLong().takeIf { it > 0L }
        updateMotion()
        val poster = prepared?.poster ?: texture?.let { output ->
            try {
                val height = (96f * output.height / output.width.coerceAtLeast(1)).toInt().coerceIn(1, 192)
                output.getBitmap(96, height)?.let {
                    try { PictureFrameBackground.create(BitmapDrawable(context.resources, it)) } finally { it.recycle() }
                }
            } catch (_: RuntimeException) { null }
        }
        visible(segment, poster) {
            if (session === plan && !ending) {
                presentationCommitted = true
                val visibleAt = SystemClock.elapsedRealtime()
                clock.restartObservation(visibleAt)
                p.playWhenReady = !plan.paused
                clock.observe(visibleAt, p.currentPosition, p.isPlaying)
                stage("presentation_committed", surfaceName())
            }
        }
        stage("visible_handoff", "${surfaceName()} ref=${prepared?.reference ?: "direct"} requested_start_ms=${prepared?.sourceStart ?: requestedStart} observed_start_ms=${sourceStart ?: "unknown"} " +
            "duration_ms=${duration ?: "unknown"} remaining_ms=${remaining ?: "unknown"} cap_ms=$cap speed=$effectiveSpeed")
        return true
    }

    private fun openOutput(plan: VideoPreparation) {
        val config = auth
        val token = plan.openOutput(SystemClock.elapsedRealtime())
        size = VideoSize.UNKNOWN
        inputFormat = null
        durationReadySince = null
        outputBound = false
        usableLayout = false
        var layoutLogged = false
        try {
            val local = prepared?.file
            val item = if (local != null) MediaItem.fromUri(Uri.fromFile(local)) else {
                val source = config ?: throw IllegalArgumentException("missing video source")
                val url = source.serverUrl.trimEnd('/').toHttpUrlOrNull()?.newBuilder()?.takeIf {
                    it.build().let { u -> u.username.isEmpty() && u.password.isEmpty() && u.query == null && u.fragment == null }
                }?.addPathSegment("api")?.addPathSegment("assets")?.addPathSegment(id)
                    ?: throw IllegalArgumentException("invalid server")
                if (prepared?.verifiedOriginal == true) url.addPathSegment("original")
                else url.addPathSegment("video").addPathSegment("playback")
                MediaItem.fromUri(url.build().toString())
            }

            val rim = (6 * context.resources.displayMetrics.density).toInt().coerceAtLeast(3)
            val card = FrameLayout(context).apply {
                setPadding(rim, rim, rim, rim)
                setBackgroundColor(0xff38251b.toInt())
                foreground = PictureFrameRim(rim)
            }
            frame = card
            host.addView(card, fittedLayout(card))
            card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (session === plan && plan.owns(token)) {
                    updateOutput()
                    if (!layoutLogged && usableLayout) {
                        layoutLogged = true
                        stage("layout_ready", "${card.width}x${card.height}")
                    }
                }
            }

            // This player reports allowlisted details below. Library exception text can include request data.
            MediaLog.setLogLevel(MediaLog.LOG_LEVEL_OFF)
            val buffer = DefaultLoadControl.Builder()
            if (local == null) buffer.setBufferDurationsMs(1800, 5000, 1400, 1800)
            else buffer.setBufferDurationsMs(1000, 5000, 500, 1000)
            val loadControl = buffer.setTargetBufferBytes(12 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build()
            val p = ExoPlayer.Builder(context)
                .setLoadControl(loadControl)
                .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                .build()
            player = p
            p.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            p.volume = 0f
            p.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, false)
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            if (useTexture) {
                texture = TextureView(context).also {
                    card.addView(it, FrameLayout.LayoutParams(-1, -1))
                    p.setVideoTextureView(it)
                }
            } else {
                surface = SurfaceView(context).also {
                    card.addView(it, FrameLayout.LayoutParams(-1, -1))
                    p.setVideoSurfaceView(it)
                }
            }

            fun current() = session === plan && plan.owns(token) && player === p
            p.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (!current()) return
                    size = videoSize
                    card.layoutParams = fittedLayout(card)
                    stage("render_geometry", geometryDetails())
                }

                override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                    if (current() && !timeline.isEmpty && p.isCurrentMediaItemSeekable && p.duration > 0L &&
                        !timeline.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).isPlaceholder) {
                        selectStart(p, plan, SystemClock.elapsedRealtime())
                    }
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (!current()) return
                    val now = SystemClock.elapsedRealtime()
                    plan.ready(state == Player.STATE_READY, now)
                    when (state) {
                        Player.STATE_BUFFERING -> stage("buffering", surfaceName())
                        Player.STATE_READY -> {
                            stage("ready", surfaceName())
                            durationReadySince = durationReadySince ?: now
                            selectStart(p, plan, now)
                        }
                        Player.STATE_ENDED -> {
                            if (plan.shown && !plan.paused) clock.playingChanged(now, p.currentPosition, false)
                            finish(if (plan.shown) VideoEnd.NATURAL_END else VideoEnd.NO_FRAME)
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (current() && plan.shown && presentationCommitted && !plan.paused) {
                        clock.playingChanged(SystemClock.elapsedRealtime(), p.currentPosition, isPlaying)
                    }
                }

                override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                    if (current() && plan.shown && cinematicRamp==0L && kotlin.math.abs(playbackParameters.speed - effectiveSpeed) >= .0001f) {
                        stage("speed_changed", "requested=$effectiveSpeed player_reported=${playbackParameters.speed}")
                        finish(if (replay != null) VideoEnd.REPLAY_SPEED else VideoEnd.SPEED_UNAVAILABLE)
                    }
                }

                override fun onSurfaceSizeChanged(width: Int, height: Int) {
                    if (current() && width > 0 && height > 0) stage("surface_size", "${surfaceName()} ${width}x$height")
                }

                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    if (current() && reason == Player.DISCONTINUITY_REASON_SEEK) {
                        stage("seek_dispatched", "target_ms=${plan.target} reported_position_ms=${newPosition.positionMs}")
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!current()) return
                    val code = error.errorCode
                    val reason = when (code) {
                        in 2000..2999 -> VideoEnd.NETWORK
                        in 3000..4999 -> VideoEnd.UNSUPPORTED
                        else -> VideoEnd.PLAYER
                    }
                    stage("player_failure", "${reason.code} code=$code")
                    // The listener can be running inside the old player's event dispatch.
                    handler.post {
                        if (!current()) return@post
                        val now = SystemClock.elapsedRealtime()
                        when {
                            !plan.shown && plan.expired(now) -> finish(VideoEnd.TIMEOUT)
                            !plan.shown && plan.deadline - now >= 2_000L &&
                                reason == VideoEnd.PLAYER && randomStart && (plan.target ?: 0L) > 0L ->
                                retry(plan, VideoPreparation.Retry.BEGINNING, "player_error")
                            !plan.shown && plan.deadline - now >= 2_000L && useTexture && reason == VideoEnd.UNSUPPORTED ->
                                retry(plan, VideoPreparation.Retry.SURFACE, "decoder_error")
                            else -> finish(reason)
                        }
                    }
                }
            })

            p.addAnalyticsListener(object : AnalyticsListener {
                override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?) {
                    if (!current()) return
                    inputFormat = format
                    if (!outputDimensions().valid) card.layoutParams = fittedLayout(card)
                    stage("input_format", "${codec(format)} ${geometryDetails()}")
                }

                override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                    if (current() && plan.firstFrame(token, renderTimeMs)) stage("first_frame", surfaceName())
                }
            })
            VideoDiagnostics.surface = surfaceName()
            stage("output_attached", surfaceName())
            if (local != null) {
                p.setMediaItem(item)
            } else {
                val factory = OkHttpDataSource.Factory(network)
                    .setDefaultRequestProperties(mapOf("x-api-key" to requireNotNull(config).apiKey))
                p.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(item))
            }
            p.playWhenReady = false
            p.prepare()
        } catch (_: Exception) {
            finish(VideoEnd.PREPARE)
        }
    }

    private fun selectStart(p: ExoPlayer, plan: VideoPreparation, now: Long) {
        if (plan.target != null || plan.expired(now)) return
        val stream = streamDuration
        if (!timingMetadataReady(stream, durationReadySince?.let { now - it } ?: 0L)) return
        val saved = if (normalized) null else replay?.start
        if (saved != null && saved > 0L && (!p.isCurrentMediaItemSeekable || stream?.let { saved >= it } == true)) {
            finish(VideoEnd.REPLAY_START)
            return
        }
        if (replay == null) {
            shortClips.exclusion(originalDuration, stream, cap)?.let { reason ->
                finish(reason)
                return
            }
        }
        val seekable = p.isCurrentMediaItemSeekable
        if (intelligentWindow && (!seekable || stream == null || (selectedStart ?: 0L) > (stream-cap).coerceAtLeast(0L))) {
            finish(VideoEnd.SEEK_UNAVAILABLE)
            return
        }
        val target = if (normalized) 0L else saved ?: if (seekable && stream != null) {
            val availableStart = (stream - cap).coerceAtLeast(0L)
            selectedStart?.coerceAtMost(availableStart) ?: VideoPolicy.start(stream, cap, true, randomStart, random)
        } else 0L
        selectedStart = target
        plan.select(target, now)
        stage("segment_selected", "original_ms=${originalDuration ?: "unknown"} stream_ms=${stream ?: "unknown"} " +
            "seekable=$seekable requested_start_ms=$target remaining_ms=${remainingVideoTime(stream, target) ?: "unknown"}")
        if (stream == null) stage("duration_fallback", if (saved != null) "saved_segment" else "beginning_normal_speed")
        if (target > 0L) {
            stage("seek_requested", if (saved == null) "random_segment" else "history_segment")
            p.seekTo(target)
        }
    }

    private fun outputDimensions() = VideoDimensions(size.width, size.height, size.pixelWidthHeightRatio)

    private fun fittedLayout(card: FrameLayout): FrameLayout.LayoutParams {
        // MediaCodec receives track rotation from Media3. VideoSize describes the rotated output.
        val output = outputDimensions().takeIf { it.valid }
        val provisional = inputFormat?.let {
            VideoDimensions(it.width, it.height, it.pixelWidthHeightRatio)
                .displayed(trackRotation(it.rotationDegrees), rotationApplied = false)
        }?.takeIf { it.valid }
        val (width, height) = (output ?: provisional ?: VideoDimensions(16, 9, 1f))
            .fit(host.width, host.height, card.paddingLeft, if (animated) .84f else .98f)
        return FrameLayout.LayoutParams(width, height, Gravity.CENTER)
    }

    private fun geometryDetails(): String {
        val input = inputFormat
        val rotation = input?.let { trackRotation(it.rotationDegrees) }
        val output = outputDimensions()
        val displayRotation = host.display?.rotation?.times(90)
        val orientation = if (!output.valid) "unknown"
            else if (output.width.toDouble() * output.pixelAspect >= output.height) "landscape_or_square" else "portrait"
        return "input=${input?.width ?: "unknown"}x${input?.height ?: "unknown"} input_sar=${input?.pixelWidthHeightRatio ?: "unknown"} " +
            "track_rotation=${rotation ?: "unknown"} renderer_rotation_expected=${rotation ?: "unknown"} actual_pixel_rotation=unverified view_rotation=0 " +
            "display_rotation=${displayRotation ?: "unknown"} output=${output.width}x${output.height} " +
            "output_sar=${output.pixelAspect} output_orientation=$orientation surface=${surfaceName()} " +
            "source_variant=${if (normalized) "normalized" else if (prepared?.verifiedOriginal == true) "original" else "unknown"}"
    }

    private fun updateOutput() {
        val card = frame ?: return
        val output: View = texture ?: surface ?: return
        usableLayout = outputDimensions().valid && card.isAttachedToWindow && output.width > 0 && output.height > 0 &&
            card.width == card.layoutParams.width && card.height == card.layoutParams.height && !card.isLayoutRequested
        val available = texture?.isAvailable ?: (surface?.holder?.surface?.isValid == true)
        if (available && !outputBound) stage("surface_ready", surfaceName())
        outputBound = available
    }

    private fun retry(plan: VideoPreparation, retry: VideoPreparation.Retry, reason: String) {
        when (retry) {
            VideoPreparation.Retry.BEGINNING -> {
                randomStart = false
                selectedStart = 0L
                stage("seek_fallback", "beginning reason=$reason")
            }
            VideoPreparation.Retry.SURFACE -> {
                animated = false
                useTexture = false
                stage("surface_fallback", "stationary_surface_view reason=$reason")
            }
        }
        releaseOutput()
        if (decoderReleaseFailed) finish(VideoEnd.PLAYER) else openOutput(plan)
    }

    private fun codec(format: Format) = when (format.sampleMimeType) {
        "video/avc" -> "H264"
        "video/hevc" -> "HEVC"
        "video/dolby-vision" -> "Dolby_Vision"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        else -> "unknown_codec"
    }

    private fun compatibleWithoutService(format: Format?): Boolean =
        format?.sampleMimeType == "video/avc" && format.rotationDegrees == 0 &&
            format.pixelWidthHeightRatio == 1f && maxOf(format.width, format.height) <= 1920 &&
            format.colorInfo?.colorTransfer !in listOf(C.COLOR_TRANSFER_ST2084, C.COLOR_TRANSFER_HLG)

    private fun surfaceName() = if (useTexture) "TextureView" else "SurfaceView"

    private fun checkMotionPerformance(p: ExoPlayer) {
        if (!animated || performanceChecked || clock.elapsed < 2000L) return
        performanceChecked = true
        p.videoDecoderCounters?.let { counters ->
            counters.ensureUpdated()
            if (counters.droppedBufferCount >= 5 && counters.droppedBufferCount * 5 > counters.renderedOutputBufferCount) {
                animated = false
                frame?.apply { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f }
                VideoDiagnostics.surface = "TextureView (stationary: dropped frames)"
                stage("motion_fallback", "dropped_frames")
            }
        }
    }

    private fun updateMotion() {
        val card = frame ?: return
        val m = motion ?: return
        if (!animated) return
        val t = VideoPolicy.transform(m, clock.elapsed.toFloat() / motionLength.coerceAtLeast(1L),
            card.width.toFloat(), card.height.toFloat(), host.width.toFloat(), host.height.toFloat())
        card.scaleX = t.scale
        card.scaleY = t.scale
        card.translationX = t.x
        card.translationY = t.y
    }

    fun pause(value: Boolean) {
        val plan = session ?: return
        if (plan.paused == value) return
        plan.paused = value
        stage(if (value) "paused" else "resumed")
        if (plan.shown && presentationCommitted && !ending) {
            val now = SystemClock.elapsedRealtime()
            player?.let {
                if (value) clock.playingChanged(now, it.currentPosition, false)
                updateMotion()
                clock.restartObservation(now)
                it.playWhenReady = !value
            }
        }
    }

    private fun stage(name: String, reason: String = "") {
        VideoDiagnostics.event(name, SystemClock.elapsedRealtime() - startedAt, reason)
    }

    private fun updateCinematic(p: ExoPlayer) {
        if(cinematicRamp<=0 || cinematicFailed || !p.isPlaying) return
        val desired=CinematicEnding.speed(effectiveSpeed,clock.elapsed,motionLength,cinematicRamp)
        if(kotlin.math.abs(desired-lastRampSpeed)<.04f && desired!=.25f) return
        if(desired==lastRampSpeed) return
        // Media3 can report parameter changes asynchronously; do not mistake our own ramp for a failure.
        val applied=CinematicEnding.applySpeed(desired,effectiveSpeed) { speed ->
            p.playbackParameters=PlaybackParameters(speed); p.playbackParameters.speed
        }
        if(!applied) {
            cinematicFailed=true
            stage("cinematic_unavailable","base clip speed restored where supported")
        } else lastRampSpeed=desired
    }

    private fun playbackTiming(p: ExoPlayer?): String {
        val position = p?.currentPosition
        val localStart = if (normalized) 0L else renderedStart
        val mediaProgress = if (session?.shown == true) position?.let { (it - localStart).coerceAtLeast(0L) } else null
        return "position_ms=${position ?: "unknown"} media_progress_ms=${mediaProgress ?: "unknown"} " +
            "visible_ms=${clock.elapsed} remaining_ms=${position?.let { remainingVideoTime(streamDuration, it) } ?: "unknown"} " +
            "speed=$effectiveSpeed cap_ms=$cap"
    }

    private fun finish(reason: VideoEnd) {
        val plan = session ?: return
        if (ending) return
        ending = true
        stage("terminated", "${reason.code} ${playbackTiming(player)}")
        val evidence = watch(!reason.failed)
        if (!plan.shown) { stop(); finished(reason,false,evidence); return }
        stopRetaining("") { finished(reason,true,evidence) }
    }

    fun retainImmediately() {
        val current = frame ?: return
        val image = texture?.let { output ->
            runCatching {
                val w = minOf(640,output.width)
                val h = (w.toFloat()*output.height/output.width.coerceAtLeast(1)).toInt().coerceIn(1,960)
                output.getBitmap(w.coerceAtLeast(1),h)
            }.getOrNull()
        }
        val x = (current.width - current.width * current.scaleX) / 2
        val y = (current.height - current.height * current.scaleY) / 2
        retain(image,android.graphics.RectF(current.x+x,current.y+y,current.x+current.width-x,current.y+current.height-y))
        image?.recycle()
    }

    /** Pause the only decoder and retain its existing output before releasing it. */
    fun stopRetaining(reason: String, complete: () -> Unit) {
        val plan = session
        val card = frame
        val output = texture ?: surface
        if (plan?.shown != true || card == null || output == null || output.width <= 0 || output.height <= 0) {
            stop(reason); complete(); return
        }
        ending = true
        player?.playWhenReady = false
        val bounds = android.graphics.RectF(
            card.x + (card.width - card.width * card.scaleX) / 2,
            card.y + (card.height - card.height * card.scaleY) / 2,
            card.x + (card.width + card.width * card.scaleX) / 2,
            card.y + (card.height + card.height * card.scaleY) / 2)
        var delivered = false
        fun deliver(bitmap: Bitmap?) {
            if (delivered || session !== plan) { bitmap?.recycle(); return }
            delivered = true
            retain(bitmap,bounds)
            bitmap?.recycle()
            stage("retained_display", if (bitmap == null) "selected_backdrop" else surfaceName())
            stop(reason)
            complete()
        }
        val w = minOf(640,output.width)
        val h = (w.toFloat()*output.height/output.width).toInt().coerceIn(1,960)
        val tv = texture
        if (tv != null) {
            deliver(runCatching { tv.getBitmap(w,h) }.getOrNull())
        } else {
            val sv = surface ?: run { deliver(null); return }
            val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            handler.postDelayed({ deliver(null) }, 250L)
            try {
                android.view.PixelCopy.request(sv,bitmap,{ result ->
                    if (result == android.view.PixelCopy.SUCCESS) deliver(bitmap)
                    else { bitmap.recycle(); deliver(null) }
                },handler)
            } catch (_: IllegalArgumentException) { bitmap.recycle(); deliver(null) }
        }
    }

    private fun releaseOutput() {
        val p = player
        player = null
        if (p != null) {
            try { p.clearVideoSurface() } catch (_: RuntimeException) { }
            try { p.release() } catch (_: RuntimeException) {
                decoderReleaseFailed = true
                stage("release_failed", "player_release_error")
            }
        }
        frame?.let { host.removeView(it) }
        frame = null
        texture = null
        surface = null
    }

    fun stop(reason: String = "") {
        session?.let {
            if (reason.isNotEmpty()) stage("cancelled", "$reason ${playbackTiming(player)}")
            it.cancel()
        }
        session = null
        handler.removeCallbacks(tick)
        releaseOutput()
        prepared?.release()
        prepared = null
        auth = null
    }
}
