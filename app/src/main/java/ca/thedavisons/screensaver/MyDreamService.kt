package ca.thedavisons.screensaver

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.content.SharedPreferences
import android.service.dreams.DreamService
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import ca.thedavisons.screensaver.immich.DISCOVERY_TAG
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.DiscoveryFailure
import ca.thedavisons.screensaver.immich.DiscoveryRefresh
import ca.thedavisons.screensaver.immich.ImmichRepository
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import ca.thedavisons.screensaver.immich.SlideshowTransitionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class MyDreamService : DreamService() {

    private companion object {
        const val TAG = "MyDreamService"
    }

    private lateinit var primaryImageView: SlideImageView
    private lateinit var secondaryImageView: SlideImageView
    private lateinit var fallbackBanner: TextView
    private lateinit var frameBackground: FixedPhotoBackground
    private lateinit var videoBackground: FixedPhotoBackground
    private lateinit var photoDeck: FrameLayout
    private lateinit var videoDeck: FrameLayout
    private lateinit var displayHandoff: DisplayHandoff
    private var pendingMotion: PhotoMotion? = null
    private data class RememberedDisplay(val image: Bitmap?, val background: Bitmap?, val assets: List<String>, val split: Float?, val video: VideoSegment? = null)
    private var videoPlayback: VideoPlayback? = null
    private val videoCadence = VideoCadence()
    private val videoRandom = Random(System.nanoTime())
    private var videoScope: ca.thedavisons.screensaver.immich.VideoScope? = null
    private var videoInventory = emptyMap<String, Long?>()
    private var videoMp4 = emptySet<String>()
    private val videoSpanStore by lazy { VideoSpanStore(this) }
    private val videoRecovery by lazy { VideoRotationRecovery(videoFailures, videoSpanStore) }
    private var videoPlan: PlannedVideo? = null
    private val videoReserve = VideoReserve<PlannedVideo>()
    private var aheadVideo: PlannedVideo? = null
    private var aheadJob: Job? = null
    private var videoPrepareJob: Job? = null
    private var videoTestMode: VideoTestMode? = null
    private var testCases = emptyList<VideoSuiteCase>()
    private var testCase: VideoSuiteCase? = null
    private var testIndex = 0
    private var testDiscoveryDeadline = 0L
    private var testLastVideo: VideoSegment? = null
    private var testListJob: Job? = null
    private val testResults = linkedMapOf<String, VideoTestProgress>()
    private val videoTestAdvance = Runnable { runNextVideoTest() }
    private val neutralVideoPoster by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff20242a.toInt()) }
    }
    private val videoDurationRejected = mutableSetOf<String>()
    private var videoMinimumMillis = 0L
    private val videoFailures = VideoFailures()
    private var rotationInventoryAt: Long? = null
    private var rotationInventoryComplete = false
    private val videoOpportunity=VideoOpportunity()
    private var rotationFailures = 0
    private var rotationFallbacks = 0
    private var rotationSubstitutions = 0
    private var rotationRelocations = 0
    private var rotationComplete = 0
    private var rotationPartial = 0
    private var rotationUnknownRanges = 0
    private val rotationAttempted = mutableSetOf<String>()
    private val rotationPrepared = mutableSetOf<String>()
    private val preparationReasons = linkedMapOf<String,Int>()
    private var capabilityProofAt: Long? = null
    private var capabilityProbeAt = 0L
    private var capabilityProbeJob: Job? = null
    private val capabilityProbeTried = mutableSetOf<String>()
    private var capabilityCheckAt = 0L
    private var videoJob: Job? = null
    private var videoRefreshAt = 0L
    private var videoFreshFrame = false
    private var forcedVideoScope: ca.thedavisons.screensaver.immich.VideoScope? = null
    private var forcedVideoDeadline = 0L
    private var forcedVideoStartedAt = 0L
    private var videoProgressView: TextView? = null
    private val forcedVideoTick = Runnable { tryForcedVideo() }
    private var videoReplaying = false
    private var videoInfoOpen = false
    private var videoInfoFocus = 0
    private var videoInfoBody = ""
    private var videoInfoJob: Job? = null

    private fun updateVideoInventory(config: DiscoveryConfig, settings: VideoSettings) {
        val scope = videoScopeFor(config, settings)
        VideoDiagnostics.scope = when(settings.source) { "all" -> "All eligible videos"; "people" -> "Videos containing people"; "album" -> "Separate video album"; else -> "Match photograph source (${config.source.name})" }
        if (scope != videoScope) {
            if (forcedVideoScope != null && forcedVideoScope != scope) cancelForcedVideo("source_changed")
            stopVideo("source_changed")
            videoJob?.cancel()
            videoJob = null
            videoInventory = emptyMap()
            videoMp4 = emptySet()
            videoDurationRejected.clear()
            videoFailures.reset()
            rotationInventoryAt = null
            rotationInventoryComplete = false
            rotationFailures = 0
            rotationFallbacks = 0
            rotationSubstitutions = 0
            rotationRelocations = 0
            rotationComplete = 0
            rotationPartial = 0
            rotationUnknownRanges = 0
            rotationAttempted.clear()
            rotationPrepared.clear()
            preparationReasons.clear()
            capabilityProbeJob?.cancel()
            capabilityProbeJob = null
            capabilityProofAt = null
            capabilityProbeAt = 0L
            capabilityProbeTried.clear()
            videoScope = scope
            scope?.let { videoSpanStore.activate(it); videoSpanStore.recoverInterruptedOpportunity() }
            videoCadence.reset()
            videoRefreshAt = 0L
            VideoDiagnostics.available = null
            publishRotation()
        }
        if (scope == null) {
            VideoDiagnostics.status = if (!settings.enabled) "Disabled" else "Selected video source unavailable"
            return
        }
        if (SystemClock.elapsedRealtime() >= capabilityCheckAt) {
            capabilityCheckAt = SystemClock.elapsedRealtime() + 5*60_000L
            VideoPrepConfig.read(this)?.let { prep -> serviceScope?.launch {
                val version=runCatching { VideoPrepClient(this@MyDreamService,prep).status().optString("version") }.getOrNull()
                if (videoScope == scope && version != null) {
                    videoSpanStore.recheckCompatibility(version)
                    publishRotation()
                }
            } }
        }
        val threshold = settings.shortClips.threshold(settings.effectiveDuration(intervalSecondsForSlide()))
        if (videoMinimumMillis != threshold) {
            videoMinimumMillis = threshold
            videoDurationRejected.clear()
            if (VideoDiagnostics.available != null) VideoDiagnostics.available = videoInventory.values.videoDurationCounts(threshold)
            publishRotation()
        }
        if (videoJob?.isActive == true || SystemClock.elapsedRealtime() < videoRefreshAt) return
        videoRefreshAt = SystemClock.elapsedRealtime() + 60_000L
        val started = SystemClock.elapsedRealtime()
        if (videoPlayback?.active != true) VideoDiagnostics.status = "Discovering videos"
        VideoDiagnostics.event("discovery_started", 0L)
        videoJob = serviceScope?.launch {
            try {
                val result = withContext(Dispatchers.IO) { kotlinx.coroutines.withTimeout(60_000L) { ca.thedavisons.screensaver.immich.VideoDiscovery().load(scope) } }
                if (videoScope == scope) {
                    val sources = result.durations
                    if (videoInventory != sources) {
                        clearPrefetchVideo()
                        videoDurationRejected.removeAll { it !in sources || sources[it] != videoInventory[it] }
                        videoInventory = sources
                    }
                    videoMp4 = result.mp4
                    val counts = sources.values.videoDurationCounts(videoMinimumMillis)
                    VideoDiagnostics.available = counts
                    rotationInventoryAt = System.currentTimeMillis()
                    rotationInventoryComplete = true
                    publishRotation()
                    VideoDiagnostics.event("discovery_finished", SystemClock.elapsedRealtime() - started,
                        "scoped=${sources.size} duration_qualified=${counts.verified} duration_pending=${counts.pending} duration_excluded=${counts.excluded}")
                    if (videoPlayback?.active != true) VideoDiagnostics.status = when {
                        sources.isEmpty() -> "No eligible videos in source"
                        counts.candidates == 0 -> "No videos meet the duration settings"
                        else -> "Ready"
                    }
                    videoRefreshAt = SystemClock.elapsedRealtime() + config.refreshMinutes.coerceIn(5,120)*60_000L
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (videoScope == scope) {
                    rotationInventoryComplete = false
                    publishRotation()
                    VideoDiagnostics.event("discovery_failed", SystemClock.elapsedRealtime() - started, "timeout")
                    if (videoPlayback?.active != true) VideoDiagnostics.status = "Video discovery timed out"
                }
            } catch(e: CancellationException) { throw e } catch(_: Exception) {
                if (videoScope == scope) {
                    rotationInventoryComplete = false
                    publishRotation()
                    VideoDiagnostics.event("discovery_failed", SystemClock.elapsedRealtime() - started, "unavailable")
                    if (videoPlayback?.active != true) VideoDiagnostics.status = "Video discovery unavailable"
                }
            }
        }
    }

    private fun inlineNotice(message: String) {
        if (!::fallbackBanner.isInitialized) return
        fallbackBanner.text = message
        fallbackBanner.visibility = View.VISIBLE
        handler.postDelayed({
            if (fallbackBanner.text == message) fallbackBanner.visibility = View.GONE
        },4500L)
    }

    private fun showVideoProgress(message: String) {
        videoProgressView?.apply {
            text = message
            visibility = View.VISIBLE
        }
    }

    private fun hideVideoProgress() { videoProgressView?.visibility = View.GONE }

    private fun clearForcedDiscovery() {
        handler.removeCallbacks(forcedVideoTick)
        forcedVideoScope = null
    }

    private fun cancelForcedVideo(reason: String) {
        if (forcedVideoScope != null) {
            VideoDiagnostics.event("forced_discovery_cancelled", SystemClock.elapsedRealtime() - forcedVideoStartedAt, reason)
            clearForcedDiscovery()
        }
        if (videoPlan?.intent == VideoStart.FORCED && videoPlayback?.displayed != true) stopVideo(reason)
        hideVideoProgress()
    }

    private fun requestNextVideo() {
        if (!history.atLatest) {
            inlineNotice("Return to the latest display before playing a new video.")
            return
        }
        val config = ImmichSettingsStore.discoveryConfig(this)
        val settings = VideoSettings.read(this)
        val requested = videoScopeFor(config, settings)
        if (requested == null) {
            inlineNotice("Enable videos and select a valid source in settings.")
            return
        }
        cancelForcedVideo("replaced_by_request")
        stopVideo("replaced_by_request")
        if (paused) resumePlayback()
        forcedVideoStartedAt = SystemClock.elapsedRealtime()
        forcedVideoScope = requested
        forcedVideoDeadline = forcedVideoStartedAt + 65_000L
        showVideoProgress("Video test: finding eligible videos…")
        updateVideoInventory(config, settings)
        tryForcedVideo()
    }

    private fun tryForcedVideo() {
        val requested = forcedVideoScope ?: return
        val now = SystemClock.elapsedRealtime()
        if (serviceScope == null) { cancelForcedVideo("dream_exit"); return }
        val config = ImmichSettingsStore.discoveryConfig(this)
        val settings = VideoSettings.read(this)
        fun unavailable(reason: String, message: String) {
            VideoDiagnostics.event("forced_discovery_failed", now - forcedVideoStartedAt, reason)
            clearForcedDiscovery()
            hideVideoProgress()
            inlineNotice(message)
        }
        when {
            requested != videoScopeFor(config, settings) ->
                unavailable("source_changed", "Video source changed. Start the test again from settings.")
            now >= forcedVideoDeadline ->
                unavailable("timeout", "Finding eligible videos timed out. Check the Immich connection and source.")
            !history.atLatest || interactiveController?.isOpen == true || musicSession?.isOpen == true || videoInfoOpen ->
                cancelForcedVideo("navigation")
            videoScope == requested && videoInventory.keys.any(::videoCandidate) -> {
                if (paused) {
                    showVideoProgress("Video test paused. Press OK to resume.")
                    handler.postDelayed(forcedVideoTick, 300L)
                    return
                }
                clearForcedDiscovery()
                VideoDiagnostics.event("forced_discovery_finished", now - forcedVideoStartedAt)
                if (!startVideo(config, settings, VideoStart.FORCED)) {
                    unavailable("preparation_unavailable", "Video preparation unavailable. Check TV memory or video diagnostics.")
                }
            }
            videoScope == requested && videoJob?.isActive != true -> {
                if (videoInventory.isNotEmpty() && VideoDiagnostics.available?.candidates == 0) {
                    unavailable("duration_filtered", "No videos in this source meet the current duration settings.")
                } else {
                    unavailable("no_playable_video", "No playable videos in this source. Check the eligible count and short video settings.")
                }
            }
            else -> handler.postDelayed(forcedVideoTick, 300L)
        }
    }

    private fun recordVideoCadence(asset: String, config: DiscoveryConfig) {
        if (!videoFreshFrame) return
        videoCadence.visible(asset, true)
        val settings = VideoSettings.read(this)
        prepareUpcomingVideo(config, settings)
        fillVideoReserve(settings)
    }

    private fun prepareUpcomingVideo(config: DiscoveryConfig, settings: VideoSettings) {
        if (videoPlan != null) {
            openPreparedVideo()
            return
        }
        if (!settings.enabled || !videoCadence.lookahead(settings.every, 3) || paused || manualAdvance ||
            forcedVideoScope != null || videoPlayback?.active != false || !history.atLatest ||
            localPlayback() || activeImageView().drawable == null || !videoFailures.automaticAllowed(SystemClock.elapsedRealtime())) return
        startVideo(config, settings, VideoStart.AUTOMATIC)
        fillVideoReserve(settings)
    }

    private fun baseVideoCandidate(id: String): Boolean =
        id !in videoDurationRejected && !videoSpanStore.incompatible(id,System.currentTimeMillis()) &&
            (videoInventory[id]?.let { it >= videoMinimumMillis } ?: true)

    private fun videoCandidate(id: String): Boolean =
        baseVideoCandidate(id) && videoFailures.playable(id,SystemClock.elapsedRealtime())

    private fun canAdvanceVideoCycle(): Boolean = rotationInventoryComplete &&
        rotationInventoryAt?.let { System.currentTimeMillis()-it in 0..120*60_000L } == true &&
        videoInventory.keys.none { baseVideoCandidate(it) && videoInventory[it]==null }

    private fun validVideoReservation(plan: PlannedVideo): Boolean {
        if(plan.reservation==null) return true
        if(plan.scope!=videoScope || !videoCandidate(plan.id)) return false
        val eligible=videoInventory.keys.filter(::baseVideoCandidate).map(videoSpanStore::asset).toSet()
        val deferred=videoSpanStore.deferredAssets(System.currentTimeMillis())
        val rotation=videoSpanStore.rotation()
        return rotation.valid(plan.reservation,eligible,
            VideoRecoveryPolicy.canRoll(rotation,eligible,deferred,canAdvanceVideoCycle(),
                capabilityProofAt,SystemClock.elapsedRealtime()),deferred)
    }

    private fun beginVideoOpportunity() {
        if(videoScope!=null && videoOpportunity.begin()) { videoSpanStore.beginOpportunity(); publishRotation() }
    }
    private fun endVideoOpportunity(outcome: OpportunityEnd) {
        if(videoOpportunity.end(outcome)!=null && videoScope!=null) {
            videoSpanStore.recordOpportunity(outcome)
            publishRotation()
        }
    }

    private fun pickRotation(): Pair<String,VideoReservation>? {
        if (videoScope == null) return null
        val eligible = videoInventory.keys.filter(::baseVideoCandidate).associateBy(videoSpanStore::asset)
        if(eligible.size>MAX_ROTATION_ASSETS) return null
        val unavailable = eligible.filterValues { !videoCandidate(it) }.keys
        val deferred = videoSpanStore.deferredAssets(System.currentTimeMillis())
        val held = (listOfNotNull(videoPlan,aheadVideo) + videoReserve.list()).filter { it.scope == videoScope }
            .map { videoSpanStore.asset(it.id) }.toSet()
        val rotation = videoSpanStore.rotation()
        rotation.reconcile(eligible.keys)
        val decision=VideoRecoveryPolicy.select(rotation,eligible.keys,unavailable,held,deferred,
            canAdvanceVideoCycle(),capabilityProofAt,SystemClock.elapsedRealtime(),videoRandom)
        if (decision.probeNeeded) maybeProbeVideoCapability()
        val reservation=decision.reservation ?: return null
        VideoDiagnostics.event("rotation_selected",0L,"asset=${reservation.asset.take(10)} cycle=${rotation.cycle} rollover=${reservation.newCycle}")
        return eligible.getValue(reservation.asset) to reservation
    }

    private fun maybeProbeVideoCapability() {
        val now=SystemClock.elapsedRealtime()
        if (now < capabilityProbeAt || capabilityProbeJob?.isActive == true || videoPlan != null ||
            aheadVideo != null || !videoReserve.isEmpty() || videoPlayback?.active == true) return
        val scope=videoScope ?: return
        val prep=VideoPrepConfig.read(this) ?: return
        val seen=videoSpanStore.rotation().seen
        val candidates=videoInventory.keys.filter { id ->
            baseVideoCandidate(id) && videoCandidate(id) && videoSpanStore.asset(id) in seen &&
                videoInventory[id]?.let { it >= 2_000L } == true
        }
        if (candidates.isEmpty()) return
        if (capabilityProbeTried.size >= candidates.size) capabilityProbeTried.clear()
        val id=candidates.filterNot { it in capabilityProbeTried }.randomOrNull(videoRandom)
            ?: candidates.random(videoRandom)
        capabilityProbeTried.add(id)
        capabilityProbeAt=now+120_000L
        val trace=videoSpanStore.asset(id).take(10)
        VideoDiagnostics.event("recovery_probe_started",0L,"asset=$trace")
        capabilityProbeJob=serviceScope?.launch {
            var media: PreparedMedia? = null
            try {
                media=VideoPrepClient(this@MyDreamService,prep).prepare(id,scope.auth.apiKey,
                    SourceSpan(0L,2_000L),false,false,null,20_000L,trace=trace)
                if (videoScope == scope) {
                    capabilityProofAt=SystemClock.elapsedRealtime()
                    VideoDiagnostics.event("recovery_probe_ready",0L,"asset=$trace")
                    publishRotation()
                    prepareUpcomingVideo(ImmichSettingsStore.discoveryConfig(this@MyDreamService),
                        VideoSettings.read(this@MyDreamService))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: VideoPrepException) {
                VideoDiagnostics.event("recovery_probe_failed",0L,"asset=$trace reason=${error.reason}")
            } catch (_: Exception) {
                VideoDiagnostics.event("recovery_probe_failed",0L,"asset=$trace reason=unavailable")
            } finally {
                media?.release()
                capabilityProbeJob=null
            }
        }
    }

    private fun publishRotation() {
        if (videoScope == null) {
            VideoRotationDiagnostics.latest = null
            return
        }
        val known = videoInventory.filter { (id,duration) -> duration != null && baseVideoCandidate(id) }
        val pending = videoInventory.count { (id,duration) -> duration == null && baseVideoCandidate(id) }
        val rotation = videoSpanStore.rotation()
        val inventoryAt = rotationInventoryAt
        val now = System.currentTimeMillis()
        val deferred=videoSpanStore.deferredAssets(now)
        val inventoryAssets=videoInventory.keys.map(videoSpanStore::asset).toSet()
        VideoRotationDiagnostics.latest = RotationStats(videoScopeIdentity(requireNotNull(videoScope)),VideoDiagnostics.scope,
            known.size.takeIf { inventoryAt != null },pending,
            known.keys.count { videoSpanStore.asset(it) in rotation.seen },
            rotation.cycle,videoInventory.keys.count { baseVideoCandidate(it) && !videoCandidate(it) },
            rotationFailures,rotationFallbacks,rotationComplete,rotationPartial,rotationUnknownRanges,
            now,rotationInventoryComplete,inventoryAt,rotationAttempted.size,rotationPrepared.size,
            videoSpanStore.opportunityCounts(),videoOpportunity.pending,
            videoInventory.keys.count { videoSpanStore.incompatible(it,now) },
            videoInventory.size,deferred.count { it in inventoryAssets },
            videoSpanStore.footageStats(),preparationReasons.toMap(),
            reserveReady = videoReserve.list().count { it.ready },
            reservePreparing = videoReserve.list().count { !it.ready },
            substitutions = rotationSubstitutions,
            relocations = rotationRelocations)
    }

    private class PlannedVideo(
        val scope: ca.thedavisons.screensaver.immich.VideoScope?,
        val id: String,
        val settings: VideoSettings,
        val cap: Long,
        val originalDuration: Long?,
        val span: SourceSpan,
        val intent: VideoStart,
        val replay: VideoSegment?,
        val case: VideoSuiteCase?,
        val fallbackMp4: Boolean,
        val reservation: VideoReservation? = null
    ) {
        val began = SystemClock.elapsedRealtime()
        var ready = false
        var job: Job? = null
        var media: PreparedMedia? = null
        var triedNormalization = false
        var verifiedDirect = false
        var counted = false
        var observedRange = false
        val historyState = VideoHistoryState()
    }

    private fun prefetchDuringPlayback() {
        if (aheadVideo != null || VideoPrepConfig.read(this) == null) return
        val current = videoPlan ?: return
        val mode = videoTestMode
        if (mode == null && current.settings.every > 3) return
        val case = if (mode == VideoTestMode.SUITE) testCases.getOrNull(testIndex) ?: return else null
        val selected = if (case == null && mode==null) pickRotation() else null
        val id = case?.reference ?: selected?.first ?: (if(mode==VideoTestMode.CONTINUOUS)
            videoInventory.keys.filter { it!=current.id && videoCandidate(it) }.randomOrNull(videoRandom) else null) ?: return
        val scope = current.scope
        val prior = scope?.let { videoSpanStore.recent(id) }.orEmpty()
        val duration = videoInventory[id]
        val span = chooseVideoSpan(duration,current.cap,current.settings.shortClips,current.settings.clipStart,prior,videoRandom)
        val plan = PlannedVideo(scope,id,current.settings,current.cap,duration,span,
            if (mode == null) VideoStart.AUTOMATIC else VideoStart.FORCED,null,case,id in videoMp4,selected?.second)
        aheadVideo = plan
        VideoDiagnostics.event("prefetch_started",0L,case?.reference ?: "scoped")
        prepareVideoMedia(plan, ahead = true)
    }

    private fun clearPrefetchVideo() {
        val queued = aheadVideo
        aheadVideo = null
        aheadJob?.cancel()
        aheadJob = null
        queued?.media?.release()
        videoReserve.clear().forEach { entry -> releaseReserve(entry, removed = true) }
    }

    /** Cancels and releases one reserve entry (R6-R14 FR-06); [removed] when already taken from the reserve. */
    private fun releaseReserve(plan: PlannedVideo, removed: Boolean = false) {
        if (!removed) videoReserve.remove(plan)
        plan.job?.cancel()
        plan.job = null
        plan.media?.release()
        plan.media = null
    }

    /**
     * Keeps a small bounded reserve of prepared videos so the next video slot is normally ready in
     * advance (R6-R14 FR-03/FR-04). The service prepares one job at a time; a ready entry survives a
     * slow or failed preparation of the intended video and is presented instead of a fallback photo.
     */
    private fun fillVideoReserve(settings: VideoSettings) {
        val scope = videoScope ?: return
        if (videoTestMode != null || forcedVideoScope != null) return
        if (!settings.enabled || settings.every > 3) return
        if (paused || manualAdvance || localPlayback() || !history.atLatest) return
        val intent = videoPlan?.intent
        if (intent == VideoStart.FORCED || intent == VideoStart.HISTORY) return
        if (VideoPrepConfig.read(this) == null) return
        if (videoReserve.isFull()) return
        if (videoPrepareJob?.isActive == true || videoReserve.any { it.job?.isActive == true }) return
        if (!videoFailures.automaticAllowed(SystemClock.elapsedRealtime())) return
        val selected = pickRotation() ?: return
        val (id, reservation) = selected
        val cap = clipCap(settings.effectiveDuration(intervalSecondsForSlide()), null)
        val duration = videoInventory[id]
        val span = chooseVideoSpan(duration, cap, settings.shortClips, settings.clipStart,
            videoSpanStore.recent(id), videoRandom)
        val plan = PlannedVideo(scope, id, settings, cap, duration, span, VideoStart.AUTOMATIC, null, null,
            id in videoMp4, reservation)
        if (!videoReserve.add(plan)) return
        VideoDiagnostics.event("prefetch_started", 0L,
            "asset=${reservation.asset.take(10)} reserve=${videoReserve.size}")
        prepareVideoMedia(plan, ahead = true)
    }

    /**
     * Adopts the next prepared video for an automatic slot: a ready entry first, otherwise the
     * intended in-progress one (R6-R14 FR-02/FR-04). The adopted plan keeps the segment window chosen
     * when it was prepared; no new span is drawn here. [substituting] marks an adoption that replaces
     * a failed preparation in the same slot; [readyOnly] restricts adoption to ready entries.
     */
    private fun adoptReserve(scope: ca.thedavisons.screensaver.immich.VideoScope?, settings: VideoSettings, cap: Long,
                             substituting: Boolean = false, readyOnly: Boolean = false): PlannedVideo? {
        if (scope == null) return null
        videoReserve.list().filter {
            it.scope != scope || it.settings != settings || it.cap != cap || it.replay != null || it.case != null
        }.forEach { plan ->
            VideoDiagnostics.event("reserve_dropped", SystemClock.elapsedRealtime() - plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=settings_changed")
            releaseReserve(plan)
        }
        val candidates = videoReserve.list().let { all -> if (readyOnly) all.filter { it.ready } else all }
        val choice = chooseReserve(candidates,
            valid = { next -> next.id in videoInventory && videoCandidate(next.id) && validVideoReservation(next) },
            ready = { it.ready })
        choice.dropped.forEach { plan ->
            VideoDiagnostics.event("reserve_dropped", SystemClock.elapsedRealtime() - plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=unavailable")
            releaseReserve(plan)
        }
        val chosen = choice.chosen ?: return null
        videoReserve.remove(chosen)
        if (choice.substituted || substituting) {
            rotationSubstitutions++
            VideoDiagnostics.event("reserve_substituted", SystemClock.elapsedRealtime() - chosen.began,
                "asset=${chosen.reservation?.asset?.take(10) ?: "forced"} ready=${chosen.ready} reserve=${videoReserve.size}")
            publishRotation()
        }
        return chosen
    }

    /**
     * When a video is due and no plan is active, adopts a ready reserve entry immediately so the
     * engine can present it at the next photo boundary (R6-R14 FR-04). Used after a failed attempt and
     * whenever a reserve preparation becomes ready while a video is due.
     */
    private fun adoptDueReadyReserve(settings: VideoSettings) {
        if (videoPlan != null || paused || manualAdvance || !history.atLatest || localPlayback()) return
        if (videoTestMode != null || forcedVideoScope != null) return
        if (!settings.enabled || !videoCadence.due(settings.every)) return
        if (videoPlayback?.active == true) return
        val cap = clipCap(settings.effectiveDuration(intervalSecondsForSlide()), null)
        val ready = adoptReserve(videoScope, settings, cap, substituting = true, readyOnly = true) ?: return
        videoPlan = ready
        videoPrepareJob = ready.job
        VideoDiagnostics.event("reserve_promoted", SystemClock.elapsedRealtime() - ready.began,
            "asset=${ready.reservation?.asset?.take(10) ?: "forced"} reserve=${videoReserve.size}")
        openPreparedVideo()
    }

    /**
     * At a due boundary an automatic plan that is still preparing yields to a ready reserve video
     * (R6-R14 FR-04) instead of leaving the slot to a photograph. The slow plan keeps preparing as a
     * reserve entry and can still be presented later; nothing is discarded.
     */
    private fun substituteSlowPlan(settings: VideoSettings) {
        val current = videoPlan ?: return
        if (current.intent != VideoStart.AUTOMATIC || current.ready) return
        if (videoTestMode != null || forcedVideoScope != null) return
        val cap = clipCap(settings.effectiveDuration(intervalSecondsForSlide()), null)
        if (current.scope != videoScope || current.settings != settings || current.cap != cap) return
        val ready = adoptReserve(videoScope, settings, cap, substituting = true, readyOnly = true) ?: return
        videoPlan = ready
        videoPrepareJob = ready.job
        if (!videoReserve.add(current)) releaseReserve(current)
        VideoDiagnostics.event("reserve_promoted", SystemClock.elapsedRealtime() - ready.began,
            "asset=${ready.reservation?.asset?.take(10) ?: "forced"} slow=${current.reservation?.asset?.take(10) ?: "forced"} " +
                "reserve=${videoReserve.size}")
        openPreparedVideo()
    }

    private fun startVideo(
        config: DiscoveryConfig, settings: VideoSettings, intent: VideoStart, replay: VideoSegment? = null,
        case: VideoSuiteCase? = null
    ): Boolean {
        val engine = videoPlayback ?: return false
        val scope = if (case == null) videoScopeFor(config, settings) ?: return false else null
        if ((case == null && scope != videoScope) || engine.active || videoPlan != null) return false
        val memory = android.app.ActivityManager.MemoryInfo()
        getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(memory)
        if (memory.lowMemory) {
            VideoDiagnostics.event("preparation_deferred", 0L, "low_memory")
            VideoDiagnostics.status = "Video preparation deferred: low TV memory"
            videoFailures.defer(SystemClock.elapsedRealtime())
            return false
        }
        val cap = clipCap(if (case != null) 7_000L else settings.effectiveDuration(intervalSecondsForSlide()), replay)
        // Test modes keep their own single ahead preparation; automatic rotation uses the bounded reserve.
        val warmed = aheadVideo?.takeIf { next ->
            replay == null && next.case == case && next.scope == scope && next.cap == cap &&
                next.settings == settings && (case != null || next.id in videoInventory && videoCandidate(next.id)) &&
                validVideoReservation(next) && (next.reservation!=null || case!=null || videoTestMode!=null)
        }
        if (warmed == null && aheadVideo != null) clearPrefetchVideo()
        val adopted = warmed ?: if (replay == null && case == null && videoTestMode == null)
            adoptReserve(scope, settings, cap) else null
        val selected = if (adopted == null && replay == null && case == null && videoTestMode==null) pickRotation() else null
        val id = adopted?.id ?: case?.reference ?: replay?.id?.takeIf { it in videoInventory } ?: selected?.first
            ?: (if(videoTestMode==VideoTestMode.CONTINUOUS) videoInventory.keys.filter(::videoCandidate).randomOrNull(videoRandom) else null) ?: return false
        val prior = scope?.let { videoSpanStore.recent(id) }.orEmpty()
        val duration = videoInventory[id]
        if (replay != null && videoTestMode == null) {
            cancelFrame()
            handler.removeCallbacks(slideshowRunnable)
        }
        videoReplaying = replay != null
        VideoDiagnostics.attempts++
        VideoDiagnostics.status = "Preparing video"
        // An adopted plan keeps the segment window chosen when it was prepared (FR-02); only a new
        // plan draws a new span.
        val plan = adopted ?: PlannedVideo(scope, id, settings, cap, duration,
            chooseVideoSpan(duration, cap, settings.shortClips, settings.clipStart, prior, videoRandom, replay),
            intent, replay, case, id in videoMp4, selected?.second)
        videoPlan = plan
        VideoDiagnostics.event("preparation_requested",0L,
            "asset=${plan.reservation?.asset?.take(10) ?: "forced"} intent=$intent start_ms=${plan.span.start} " +
                "span_ms=${plan.span.length} adopted=${if (adopted != null) "prefetch" else "new"} reserve=${videoReserve.size}")
        if (intent == VideoStart.FORCED) showVideoProgress(testLabel("Preparing video…"))
        if (adopted != null) {
            if (warmed != null) {
                aheadVideo = null
                videoPrepareJob = aheadJob
                aheadJob = null
            } else {
                videoPrepareJob = adopted.job
            }
            VideoDiagnostics.event("prefetch_selected",SystemClock.elapsedRealtime()-plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} ${if (plan.ready) "ready" else "in_progress"} reserve=${videoReserve.size}")
            openPreparedVideo()
        } else prepareVideoMedia(plan,normalize = replay?.normalizedRequest != null)
        return true
    }

    private fun prepareVideoMedia(plan: PlannedVideo, normalize: Boolean = false, ahead: Boolean = false) {
        if (plan.reservation != null && rotationAttempted.size < MAX_ROTATION_ASSETS) {
            rotationAttempted.add(plan.reservation.asset)
            publishRotation()
        }
        val prep = VideoPrepConfig.read(this)
        if (prep == null) {
            if (ahead) { releaseReserve(plan); return }
            if (!plan.fallbackMp4 || plan.case != null || plan.replay?.normalizedRequest != null)
                videoFinished(if (plan.replay != null) VideoEnd.REPLAY_START else VideoEnd.PREPARATION_REQUIRED,false)
            else {
                plan.ready = true
                openPreparedVideo()
            }
            return
        }
        plan.ready = false
        if (normalize) plan.triedNormalization = true
        val work = serviceScope?.launch {
            try {
                val remaining = (56_000L - (SystemClock.elapsedRealtime() - plan.began)).coerceAtLeast(1L)
                val media = VideoPrepClient(this@MyDreamService, prep).prepare(plan.id, plan.scope?.auth?.apiKey,
                    plan.span, plan.replay != null, normalize, plan.case, remaining,
                    trace = plan.reservation?.asset?.take(10) ?: "forced")
                if (videoPlan !== plan && aheadVideo !== plan && !videoReserve.any { it === plan }) {
                    media.release()
                    return@launch
                }
                plan.job = null
                plan.media = media
                capabilityProofAt = SystemClock.elapsedRealtime()
                media.sourceDuration?.let { learnVideoDuration(plan,it) }
                if (media.relocated) {
                    rotationRelocations++
                    if (plan.scope == videoScope) { publishRotation() }
                }
                plan.verifiedDirect = media.verifiedOriginal
                plan.ready = true
                if (videoPlan === plan) {
                    videoPrepareJob = null
                    openPreparedVideo()
                } else {
                    VideoDiagnostics.event("prefetch_ready",SystemClock.elapsedRealtime()-plan.began,
                        "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reserve=${videoReserve.size}")
                }
                // The job is still the active coroutine here; refill and promote after it completes.
                handler.post {
                    fillVideoReserve(plan.settings)
                    adoptDueReadyReserve(plan.settings)
                }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                preparationFailed(plan, VideoPrepClient.preparationWaitTimeoutReason(), normalize)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: VideoPrepException) {
                error.sourceDuration?.let { learnVideoDuration(plan,it) }
                preparationFailed(plan, error.reason, normalize)
            } catch (error: Exception) {
                preparationFailed(plan, VideoPrepClient.unexpectedFailureReason(error), normalize)
            }
        }
        plan.job = work
        if (ahead) aheadJob = work else videoPrepareJob = work
    }

    private fun preparationFailed(plan: PlannedVideo, reason: String, normalizedRetry: Boolean) {
        plan.job = null
        if (videoPlan === plan) videoPrepareJob = null
        if (videoPlan !== plan) {
            if (aheadVideo === plan) {
                aheadVideo = null
                aheadJob = null
                VideoDiagnostics.event("prefetch_failed",SystemClock.elapsedRealtime()-plan.began,
                    "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=$reason reserve=${videoReserve.size}")
                preparationReasons[reason]=(preparationReasons[reason] ?: 0)+1
                noteRotationFailure(plan,reason)
            } else if (videoReserve.remove(plan)) {
                plan.media?.release(); plan.media = null
                VideoDiagnostics.event("prefetch_failed",SystemClock.elapsedRealtime()-plan.began,
                    "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=$reason reserve=${videoReserve.size}")
                preparationReasons[reason]=(preparationReasons[reason] ?: 0)+1
                noteRotationFailure(plan,reason)
                // A ready reserve entry can still take the due slot; the failed asset is backed off.
                adoptDueReadyReserve(plan.settings)
                fillVideoReserve(plan.settings)
            }
            return
        }
        VideoDiagnostics.event("preparation_failed", SystemClock.elapsedRealtime() - plan.began,
            "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=$reason")
        preparationReasons[reason]=(preparationReasons[reason] ?: 0)+1
        publishRotation()
        if (videoTestMode != null || plan.intent == VideoStart.FORCED) showVideoProgress(testLabel(preparationMessage(reason)))
        if (plan.replay?.normalizedRequest == null && canFallbackToDirectVideo(plan.fallbackMp4, plan.case != null, normalizedRetry, reason)) {
            plan.ready = true
            openPreparedVideo()
        } else {
            val result = when (reason) {
                "unsupported_container", "video_stream_missing" -> VideoEnd.UNSUPPORTED
                "saved_segment_unavailable" -> VideoEnd.REPLAY_START
                else -> VideoEnd.PREPARATION_SERVICE
            }
            videoFinished(result, false, preparationMessage(reason), failureCode=reason)
        }
    }

    private fun openPreparedVideo() {
        val plan = videoPlan ?: return
        val engine = videoPlayback ?: return
        if (!plan.ready || engine.active) return
        if (plan.replay == null && preparedBelowMinimum(plan.media,videoMinimumMillis)) {
            VideoDiagnostics.event("handoff_blocked",SystemClock.elapsedRealtime()-plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=below_minimum source_ms=${plan.media?.sourceDuration ?: -1} span_ms=${plan.media?.span ?: -1}")
            videoFinished(VideoEnd.BELOW_MINIMUM,false,failureCode="below_minimum")
            return
        }
        if (!validVideoReservation(plan)) {
            VideoDiagnostics.event("handoff_blocked",SystemClock.elapsedRealtime()-plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} reason=rotation_revalidate duration_ms=${videoInventory[plan.id] ?: -1}")
            stopVideo("rotation_revalidate"); return
        }
        if (plan.intent == VideoStart.AUTOMATIC &&
            (paused || !videoCadence.lookahead(plan.settings.every, 1) || localPlayback())) {
            VideoDiagnostics.event("handoff_wait",SystemClock.elapsedRealtime()-plan.began,
                "asset=${plan.reservation?.asset?.take(10) ?: "forced"} paused=$paused cadence=${videoCadence.lookahead(plan.settings.every,1)} local=${localPlayback()}")
            return
        }
        VideoDiagnostics.event("player_start",SystemClock.elapsedRealtime()-plan.began,
            "asset=${plan.reservation?.asset?.take(10) ?: "forced"} intent=${plan.intent}")
        if (!engine.start(plan.scope?.auth, plan.id, plan.originalDuration, plan.settings, plan.cap,
                plan.intent, plan.replay, paused, plan.span, plan.media)) {
            videoFinished(VideoEnd.PLAYER, false)
            return
        }
        if (plan.reservation != null && rotationPrepared.size < MAX_ROTATION_ASSETS) {
            rotationPrepared.add(plan.reservation.asset)
            publishRotation()
        }
        plan.media = null // The player owns the downloaded clip through release.
        if (plan.intent == VideoStart.FORCED) showVideoProgress(testLabel("Waiting for the first frame…"))
    }

    private fun testLabel(message: String): String = testCase?.let {
        "${it.labelLine()} • ${it.expectation.replace('_', ' ')} • marker ${it.marker}\n$message"
    } ?: message

    private fun writeTestReport() {
        VideoDiagnostics.testResults = testResults.entries.joinToString("\n", prefix = "Video acceptance cases\n") { (id, row) ->
            val expected = testCases.firstOrNull { it.reference == id }?.expectation ?: "unknown"
        "$id expected=$expected ${row.summary()}"
        }
    }

    private fun startVideoTest(mode: VideoTestMode) {
        videoTestMode = mode
        testIndex = 0
        testCases = emptyList()
        testCase = null
        testResults.clear()
        if (mode == VideoTestMode.SUITE) {
            val prep = VideoPrepConfig.read(this) ?: run {
                showVideoProgress("Video preparation service is unavailable. Back returns to settings.")
                return
            }
            showVideoProgress("Reading the video acceptance suite…")
            testListJob = serviceScope?.launch {
                try {
                    testCases = VideoPrepClient(this@MyDreamService, prep).suite()
                    testCases.forEach { testResults[it.reference] = VideoTestProgress() }
                    writeTestReport()
                    runNextVideoTest()
                } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                    showVideoProgress("The acceptance suite request timed out. Back returns to settings.")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: VideoPrepException) {
                    showVideoProgress(preparationMessage(e.reason) + " Back returns to settings.")
                } catch (_: Exception) {
                    showVideoProgress("The acceptance suite is unavailable. Check service setup. Back returns to settings.")
                }
            }
        } else {
            val config = ImmichSettingsStore.discoveryConfig(this)
            val settings = VideoSettings.read(this)
            updateVideoInventory(config, settings)
            testDiscoveryDeadline = SystemClock.elapsedRealtime() + 65_000L
            runNextVideoTest()
        }
    }

    private fun runNextVideoTest(replayLast: Boolean = false) {
        handler.removeCallbacks(videoTestAdvance)
        val mode = videoTestMode ?: return
        if (paused) return
        val config = ImmichSettingsStore.discoveryConfig(this)
        val settings = VideoSettings.read(this)
        if (mode == VideoTestMode.SUITE) {
            if (testCases.isEmpty()) return
            val next = if (replayLast) testCase else testCases.getOrNull(testIndex++)
            if (next == null) {
                showVideoProgress("Acceptance suite complete. Open Diagnostics in Settings for per-case results. Back exits.")
                return
            }
            testCase = next
            val profile = settings.copy(shortClips = VideoShortPolicy(ShortVideoHandling.SLOW, 2))
            if (!startVideo(config, profile, VideoStart.FORCED, case = next)) {
                testResults[next.reference]?.outcome = "preparation_unavailable"
                writeTestReport()
                showVideoProgress(testLabel("Preparation unavailable. Press Right for the next case."))
            }
            return
        }
        updateVideoInventory(config, settings)
        if (videoJob?.isActive == true && videoInventory.isEmpty() && SystemClock.elapsedRealtime() < testDiscoveryDeadline) {
            showVideoProgress("Finding eligible videos in the selected source…")
            handler.postDelayed(videoTestAdvance, 500L)
            return
        }
        val saved = testLastVideo.takeIf { replayLast }
        if (!startVideo(config, settings, if (saved == null) VideoStart.FORCED else VideoStart.HISTORY, saved)) {
            showVideoProgress("No playable video in the selected source. Right retries or Back exits.")
        }
    }

    private fun handleVideoTestKey(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) finish()
            return true
        }
        val navigation = key in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)
        if (!navigation) return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return true
        val ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
        if (videoInfoOpen && key !in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            when {
                key == KeyEvent.KEYCODE_DPAD_UP -> { videoInfoFocus--; renderVideoInfo() }
                key == KeyEvent.KEYCODE_DPAD_DOWN -> { videoInfoFocus++; renderVideoInfo() }
                ok -> {
                    val choice = videoInfoChoices().getOrNull(videoInfoFocus)
                    if (choice == "Record visual pass" || choice == "Record visual failure") {
                        testCase?.reference?.let { testResults[it]?.visual = if (choice == "Record visual pass") "pass" else "fail" }
                        writeTestReport()
                    }
                    closeVideoInfo()
                    resumePlayback()
                }
            }
            return true
        }
        when {
            key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (key == KeyEvent.KEYCODE_DPAD_RIGHT && videoPlan != null) {
                    testCase?.reference?.let { testResults[it]?.outcome = "skipped_by_owner" }
                    writeTestReport()
                }
                stopVideo("test_navigation")
                if (paused) {
                    paused = false
                    interactiveOverlay?.paused(false)
                    handler.removeCallbacks(autoResume)
                }
                runNextVideoTest(replayLast = key == KeyEvent.KEYCODE_DPAD_LEFT)
            }
            key == KeyEvent.KEYCODE_DPAD_UP && videoPlayback?.displayed == true -> showVideoInfo()
            ok -> if (paused) resumePlayback() else freezePlayback()
        }
        return true
    }

    private fun showVideo(segment: VideoSegment, poster: Bitmap?, committed: () -> Unit) {
        cancelFrame()
        handler.removeCallbacks(slideshowRunnable)
        activeImageView().animate().withEndAction(null).cancel()
        frameBackground.pauseMotion()
        if (!displayHandoff.holding && photoDeck.alpha > 0f) {
            DisplayHandoff.snapshot(photoDeck)?.let(displayHandoff::cover)
        }
        videoBackground.show(poster ?: frameBackground.targetBitmap() ?: neutralVideoPoster, 0L)
        photoDeck.alpha = 0f
        fallbackBanner.visibility = View.GONE
        if (videoTestMode == null) hideVideoProgress()
        else {
            testLastVideo = segment
            testCase?.reference?.let { id -> testResults[id]?.apply {
                visible = true
                readiness = "ready"
                outcome = "playing"
                surface = VideoDiagnostics.surface
            } }
            writeTestReport()
            showVideoProgress(testLabel("Playing • Up for information • Left replay • Right next"))
        }
        val plan = videoPlan
        if (!videoReplaying && videoTestMode == null) {
            videoCadence.reset()
            if (isInteractive && history.atLatest) {
                history.append(RememberedDisplay(null, null, emptyList(), null, segment))
            }
        }
        VideoDiagnostics.plays++
        VideoDiagnostics.status = "Playing video"
        val interval = intervalSecondsForSlide()
        displayHandoff.reveal(transitionModeForSlide(),transitionDurationMs(interval),false,committed)
        if (plan?.case != null || videoTestMode==VideoTestMode.CONTINUOUS) prefetchDuringPlayback()
    }

    private fun videoQualified(watch: VideoWatch) {
        recordVideoPresentation(videoPlan,watch,false)
        videoPlan?.settings?.let { fillVideoReserve(it) }
    }

    private fun recordVideoPresentation(plan: PlannedVideo?, watch: VideoWatch?, terminal: Boolean) {
        if (plan == null || watch == null) return
        val historyPlan = VideoHistoryPlan(
            scope = plan.scope?.let { videoScopeIdentity(it) },
            assetId = plan.id,
            intent = plan.intent,
            reservation = plan.reservation,
            sourceDuration = videoInventory[plan.id]?.takeIf { it > 0L } ?: plan.originalDuration,
            fallback = plan.reservation?.fallback == true,
            replay = plan.replay != null
        )
        val attemptPresent: (() -> Boolean)? = if (plan.reservation != null && !plan.counted) {
            {
                val reservation = plan.reservation!!
                // Inventory can refresh during handoff. Do not reset a newly incomplete cycle.
                val stillValid = validVideoReservation(plan)
                val accepted = stillValid || !reservation.newCycle && reservation.asset !in videoSpanStore.rotation().seen
                if (accepted) {
                    videoSpanStore.present(reservation)
                } else rotationFallbacks++
                plan.counted = true
                if (plan.intent == VideoStart.AUTOMATIC) endVideoOpportunity(OpportunityEnd.PLAYED)
                videoFailures.success(plan.id)
                videoSpanStore.clearDeferred(plan.id)
                videoPlayback?.measuredOriginalDuration?.let { learnVideoDuration(plan, it) }
                watch.source?.let {
                    videoSpanStore.displayed(plan.id, it, false)
                    plan.observedRange = true
                }
                VideoDiagnostics.event("rotation_presented", watch.visibleMs,
                    "cycle=${videoSpanStore.rotation().cycle} fallback=${reservation.fallback} source_observed=${watch.source != null}")
                publishRotation()
                accepted
            }
        } else null
        val terminalAccounting: (() -> Unit)? = if (terminal) {
            {
                if (plan.counted) {
                    if (watch.completed) rotationComplete++ else rotationPartial++
                    if (watch.source == null) rotationUnknownRanges++
                    else videoSpanStore.displayed(plan.id, watch.source, plan.observedRange)
                    VideoDiagnostics.event("rotation_outcome", watch.visibleMs,
                        "completed=${watch.completed} source_observed=${watch.source != null} source_covered_ms=${watch.source?.length ?: 0L}")
                    publishRotation()
                }
            }
        } else null
        VideoPresentationHistory.record(
            plan = historyPlan, state = plan.historyState, watch = watch, terminal = terminal,
            testMode = videoTestMode, scopeMatches = plan.scope == null || plan.scope == videoScope,
            source = videoSpanStore, attemptPresent = attemptPresent, terminalAccounting = terminalAccounting,
            at = System.currentTimeMillis(),
            emit = { MediaDiagnostics.recordRecent(applicationContext, it) })
    }

    private fun learnVideoDuration(plan: PlannedVideo, duration: Long) {
        if (plan.scope == videoScope && plan.id in videoInventory && videoInventory[plan.id] != duration) {
            videoInventory = videoInventory + (plan.id to duration)
            VideoDiagnostics.available = videoInventory.values.videoDurationCounts(videoMinimumMillis)
            publishRotation()
        }
    }

    private fun noteRotationFailure(plan: PlannedVideo, reason: String? = null) {
        if (plan.reservation == null || plan.scope != videoScope) return
        rotationFailures++
        val action=videoRecovery.record(plan.id,reason,SystemClock.elapsedRealtime(),System.currentTimeMillis())
        when(action) {
            VideoRecoveryAction.INFRASTRUCTURE ->
                VideoDiagnostics.event("rotation_service_unavailable",0L,"reason=${reason ?: "unknown"}")
            VideoRecoveryAction.QUARANTINE ->
                VideoDiagnostics.event("video_incompatible",0L,reason.orEmpty())
            VideoRecoveryAction.DEFER ->
                VideoDiagnostics.event("rotation_deferred",0L,"asset=${plan.reservation.asset.take(10)} reason=$reason")
            else -> {}
        }
        publishRotation()
    }

    private fun retainVideo(bitmap: Bitmap?, bounds: RectF?) {
        DisplayHandoff.composition(videoDeck,bitmap,bounds,videoBackground.targetBitmap())
            ?.let(displayHandoff::cover)
    }

    private fun stopVideo(reason: String = "navigation") {
        val engine = videoPlayback
        val shown = engine?.displayed == true
        val plan = videoPlan
        val watch = engine?.watch()
        recordVideoPresentation(plan,watch,true)
        endVideoOpportunity(OpportunityEnd.DEFERRED)
        if (plan?.reservation != null && shown && watch?.presented != true) {
            videoFailures.skipBriefly(plan.id,SystemClock.elapsedRealtime())
            publishRotation()
        }
        videoPlan = null
        if (reason != "test_navigation") clearPrefetchVideo()
        videoPrepareJob?.cancel()
        videoPrepareJob = null
        plan?.job = null
        plan?.media?.release()
        if (plan?.intent == VideoStart.FORCED) hideVideoProgress()
        if (shown && reason != "dream_exit") engine?.retainImmediately()
        engine?.stop(reason)
        if (reason == "dream_exit" && ::displayHandoff.isInitialized) displayHandoff.clear()
        if (videoInfoOpen) closeVideoInfo()
        videoReplaying = false
    }

    private fun videoFinished(reason: VideoEnd, shown: Boolean, preparationFailure: String? = null, watch: VideoWatch? = null, failureCode: String? = null) {
        val issue = preparationFailure ?: reason.userMessage
        val plan = videoPlan
        if (!shown && plan?.verifiedDirect == true && !plan.triedNormalization &&
            reason in setOf(VideoEnd.UNSUPPORTED, VideoEnd.PLAYER, VideoEnd.NO_FRAME, VideoEnd.SEEK_UNAVAILABLE) &&
            SystemClock.elapsedRealtime() - plan.began < 54_000L) {
            VideoDiagnostics.event("conversion_retry", SystemClock.elapsedRealtime() - plan.began, reason.code)
            prepareVideoMedia(plan, normalize = true)
            return
        }
        recordVideoPresentation(plan,watch,true)
        if(plan?.intent==VideoStart.AUTOMATIC) {
            if(reason.failed && !shown && videoCadence.due(plan.settings.every) && !videoOpportunity.pending) beginVideoOpportunity()
            endVideoOpportunity(if(reason.failed) OpportunityEnd.FAILED else OpportunityEnd.DEFERRED)
        }
        videoPlan = null
        plan?.media?.release()
        plan?.job = null
        videoPrepareJob = null
        val forced = plan?.intent == VideoStart.FORCED
        if (reason.failed) {
            VideoDiagnostics.skips++
            val now = SystemClock.elapsedRealtime()
            if (plan?.reservation != null) {
                if (reason.durationRejected && reason != VideoEnd.DURATION_UNKNOWN) videoDurationRejected.add(plan.id)
                noteRotationFailure(plan,failureCode ?: reason.code)
            } else if (plan?.replay == null) videoFailures.defer(now)
            VideoDiagnostics.status = "Skipped: $issue"

            // R6-R14 FR-01: a failed attempt does not clear the cadence. A ready reserve entry takes
            // the slot immediately; otherwise the next prepared video presents at the next boundary.
            if (!shown && !videoReplaying && plan?.intent == VideoStart.AUTOMATIC && videoTestMode == null && !paused) {
                adoptDueReadyReserve(plan.settings)
                fillVideoReserve(plan.settings)
            }
            if (videoTestMode == null && (forced || videoReplaying)) inlineNotice(issue)
        } else VideoDiagnostics.status = "Ready"
        hideVideoProgress()
        if (videoInfoOpen) closeVideoInfo()
        val resumePhotos = shown || videoReplaying
        videoReplaying = false
        if (videoTestMode != null) {
            testCase?.reference?.let { id -> testResults[id]?.apply {
                surface = VideoDiagnostics.surface
                if (!visible) readiness = if (plan?.ready == true) "prepared" else "not_ready"
                outcome = when {
                    !reason.failed -> "completed"
                    reason.durationRejected -> "skip_${reason.code}"
                    else -> "failed_${reason.code}"
                }
            } }
            writeTestReport()
            showVideoProgress(testLabel(if (reason.failed) issue else "Playback complete."))
            if (!paused) handler.postDelayed(videoTestAdvance, when {
                aheadVideo?.ready == true -> 0L
                reason.failed && videoTestMode == VideoTestMode.CONTINUOUS -> 5_000L
                else -> 1_000L
            })
        } else if (resumePhotos && !paused) scheduleNextFrame(0L)
    }

    private fun closeVideoInfo() {
        videoInfoJob?.cancel(); videoInfoJob=null; videoInfoOpen=false; interactiveOverlay?.hide()
    }
    private fun videoInfoChoices(): List<String> = when {
        videoTestMode == VideoTestMode.SUITE -> listOf("Close information", "Record visual pass", "Record visual failure")
        videoTestMode == VideoTestMode.CONTINUOUS -> listOf("Close information")
        VideoSettings.read(this).enabled && history.atLatest -> listOf("Close information", "Play next video")
        else -> listOf("Close information")
    }
    private fun renderVideoInfo() {
        val choices=videoInfoChoices()
        videoInfoFocus=videoInfoFocus.coerceIn(0,choices.lastIndex)
        interactiveOverlay?.show("Video information",videoInfoBody,choices,videoInfoFocus,"▲ ▼ Navigate   OK Select")
    }
    private fun showVideoInfo() {
        val engine=videoPlayback ?: return
        freezePlayback(); videoInfoOpen=true; videoInfoFocus=0
        val segment=engine.segment
        val duration=engine.duration?.let { "\nFull video: ${it/1000} s" }.orEmpty()
        val speed = String.format(java.util.Locale.ROOT, "%.2f", segment.speed)
        val body="Clip start: ${segment.start/1000} s\nPlayback: ${engine.elapsed/1000} / ${segment.cap/1000} s$duration\nSpeed: $speed×\nMuted video • Spotify independent"
        fun show(extra: String) { videoInfoBody=body+extra; renderVideoInfo() }
        show("")
        if (videoTestMode == VideoTestMode.SUITE) return
        val auth=videoScope?.auth ?: return
        videoInfoJob?.cancel()
        videoInfoJob=serviceScope?.launch {
            try {
                val detail=kotlinx.coroutines.withTimeout(5000L) { PhotoInformation.load(auth,segment.id) }
                if(videoInfoOpen && videoPlayback?.segment==segment) show("\n\n"+PhotoInformation.text(detail))
            } catch(_: kotlinx.coroutines.TimeoutCancellationException) { } catch(e: CancellationException) { throw e } catch(_: Exception) { }
        }
    }

    private val history = DisplayHistory<RememberedDisplay>()
    private var interactiveController: InteractiveController? = null
    private var musicSession: SpotifyMusicSession? = null
    private var startupRecorder: StartupMusicRecorder? = null
    private var startupVolume: SpotifyVolumeController? = null
    private var volumeOverlay: StartupVolumeOverlay? = null
    private val startupGate = StartupAudioGate()
    private var dreamActive = false
    private var volumeSessionClosed = false
    private var rootContainer: FrameLayout? = null

    // Android 10 can signal low memory while the dream remains visible. Drop older
    // previews without recycling a bitmap which may still be attached to a view.
    private fun trimPhotoHistory() {
        val before = history.values().size
        history.trimTo(6)
        if (history.values().size < before) Log.i(TAG, "event=history_trim retained=${history.values().size}")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE) trimPhotoHistory()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trimPhotoHistory()
    }
    private var interactiveOverlay: InteractiveOverlay? = null
    private var paused = false
    private var transitioning = false
    private var manualAdvance = false
    private var visibleSplit: Float? = null
    private var incomingSplit: Float? = null
    private var composedSplit: Float? = null
    private var backClosesPanel = false
    private var backClosesMusic = false
    private val autoResume = Runnable {
        if (interactiveController?.sending == true) { resetInteractionTimeout() }
        else if (paused) { interactiveController?.close(); resumePlayback() }
    }

    private fun resetInteractionTimeout() {
        handler.removeCallbacks(autoResume)
        handler.postDelayed(autoResume, 300_000L)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.keyCode in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE)) {
            if(event.action==KeyEvent.ACTION_DOWN) startupVolume?.userVolume()
            return super.dispatchKeyEvent(event)
        }
        if (videoTestMode != null && handleVideoTestKey(event)) return true
        val controller = interactiveController
        val navigation = event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        if (isInteractive && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                backClosesMusic = musicSession?.isOpen == true
                backClosesPanel = controller?.isOpen == true || videoInfoOpen
            }
            if (event.action == KeyEvent.ACTION_UP) {
                if (!event.isCanceled) {
                    if (backClosesMusic) musicSession?.key(event.keyCode)
                    else if (videoInfoOpen) closeVideoInfo()
                    else if (backClosesPanel) controller?.key(event.keyCode) else finish()
                }
                backClosesPanel = false
                backClosesMusic = false
            }
            return true
        }
        if (isInteractive && controller != null && navigation) {
            if (event.action == KeyEvent.ACTION_DOWN && (event.repeatCount == 0 ||
                    (musicSession?.isOpen == true && event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)))) {
                val music = musicSession
                if (music?.isOpen == true) music.key(event.keyCode)
                else if (videoInfoOpen) {
                    resetInteractionTimeout()
                    when(event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> { videoInfoFocus--; renderVideoInfo() }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { videoInfoFocus++; renderVideoInfo() }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            val playNext=videoInfoChoices().getOrNull(videoInfoFocus)=="Play next video"
                            closeVideoInfo()
                            if(playNext) { stopVideo(); requestNextVideo() }
                        }
                    }
                }
                else if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && videoPlayback?.displayed == true && !controller.isOpen) {
                    showVideoInfo()
                }
                else if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !controller.isOpen && music != null) {
                    cancelForcedVideo("navigation")
                    music.open()
                }
                else {
                    if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && !controller.isOpen) cancelForcedVideo("navigation")
                    controller.key(event.keyCode)
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun freezePlayback() {
        if (paused || videoTestMode == null && activeImageView().drawable == null && !transitioning &&
            videoPlayback?.active != true && videoPlan == null) return
        paused = true
        interactiveOverlay?.paused(true)
        handler.removeCallbacks(slideshowRunnable)
        if (::displayHandoff.isInitialized) displayHandoff.pause(true)
        videoPlayback?.pause(true)
        if (videoPlayback?.intent == VideoStart.FORCED && videoPlayback?.displayed == false) {
            showVideoProgress("Video test paused. Press OK to resume.")
        }
        if (videoPlayback?.displayed == true) { resetInteractionTimeout(); return }
        if (!transitioning) {
            cancelFrame()
            activeImageView().animate().withEndAction(null).cancel()
            frameBackground.pauseMotion()
            if (history.current != null) rememberDisplay(update = true)
        }
        resetInteractionTimeout()
    }

    private fun resumePlayback() {
        if (!paused) return
        paused = false
        manualAdvance = false
        interactiveOverlay?.paused(false)
        handler.removeCallbacks(autoResume)
        if(videoInfoOpen) closeVideoInfo()
        if (::displayHandoff.isInitialized) displayHandoff.pause(false)
        videoPlayback?.pause(false)
        if (videoPlayback?.intent == VideoStart.FORCED && videoPlayback?.displayed == false) {
            showVideoProgress("Video test: preparing the first frame…")
        }
        if (videoTestMode != null) {
            if (videoPlan == null) runNextVideoTest()
            return
        }
        if (videoPlayback?.displayed == true || videoPlayback?.intent == VideoStart.HISTORY) return
        frameBackground.resumeMotion()
        if (!transitioning) {
            if (activeImageView().drawable != null) {
                if (pendingMotion == null) pendingMotion = PhotoMotion.choose(slideshowRandom, null)
                startPhotoMotionOnView(activeImageView(), intervalSecondsForSlide())
            }
        }
        scheduleNextFrame(intervalSecondsForSlide())
    }

    private fun rememberDisplay(update: Boolean = false) {
        if (!isInteractive || !history.atLatest || videoPlayback?.displayed == true || (update && history.current?.video != null)) return
        val drawable = activeImageView().drawable ?: return
        val w = drawable.intrinsicWidth.coerceAtLeast(1)
        val h = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(1f, 1600f / w, 900f / h)
        try {
            val image = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.RGB_565)
            val old = android.graphics.Rect(drawable.bounds)
            try { drawable.setBounds(0, 0, image.width, image.height); drawable.draw(Canvas(image)) }
            finally { drawable.bounds = old }
            val display = RememberedDisplay(image, frameBackground.targetBitmap(), visibleAssets.toList(), visibleSplit)
            if (update && history.current != null) history.updateLatest(display) else history.append(display)
        } catch (_: OutOfMemoryError) {
            history.clear(); Log.w(TAG, "Photo history cleared due to memory pressure")
        } catch (_: RuntimeException) {
            history.clear(); Log.w(TAG, "Photo history snapshot unavailable")
        }
    }

    private fun showRemembered(display: RememberedDisplay) {
        stopVideo()
        val segment = display.video
        if(segment != null) {
            val config=ImmichSettingsStore.discoveryConfig(this)
            if (!startVideo(config, VideoSettings.read(this), VideoStart.HISTORY, segment)) {
                inlineNotice("Video no longer available")
                if(!paused) scheduleNextFrame(0L)
            }
            return
        }
        cancelFrame()
        runCatching {
            val key = ImmichSettingsStore.discoveryConfig(this).shuffleScope()
            val now = System.currentTimeMillis()
            display.assets.forEachIndexed { index, asset ->
                MediaDiagnostics.recordRecent(applicationContext, RecentMediaEntry(
                    at = now + index, kind = MediaKind.PHOTO, assetId = asset, scope = key,
                    mode = PresentationMode.HISTORY_REPLAY, counted = false, companion = index > 0,
                    companionOf = if (index > 0) display.assets.firstOrNull() else null,
                    cycle = null, photoRepeat = PhotoRepeat.NOT_APPLICABLE))
            }
        }
        for (view in listOf(primaryImageView, secondaryImageView)) view.animate().withEndAction(null).cancel()
        activeImageView().dividerSplit = display.split
        activeImageView().setImageBitmap(display.image)
        resetTransitionState(activeImageView(), 1f)
        inactiveImageView().dividerSplit = null
        inactiveImageView().setImageDrawable(null)
        resetTransitionState(inactiveImageView(), 0f)
        visibleAssets = display.assets.toSet()
        visibleSplit = display.split
        incomingSplit = null
        incomingAssets = emptySet()
        fallbackBanner.visibility = View.GONE
        frameBackground.clear()
        display.background?.let { frameBackground.show(it, 0L) }
        photoDeck.alpha = 1f
        if (displayHandoff.holding) {
            displayHandoff.reveal(transitionModeForSlide(),transitionDurationMs(intervalSecondsForSlide()), false)
        }
        pendingMotion = null
        if (!paused) {
            pendingMotion = PhotoMotion.choose(slideshowRandom, null)
            startPhotoMotionOnView(activeImageView(), intervalSecondsForSlide())
            scheduleNextFrame(intervalSecondsForSlide())
        }
    }

    private fun highlightPhoto(index: Int?) {
        val overlay = interactiveOverlay ?: return
        val view = activeImageView()
        val image = view.drawable
        val split = visibleSplit
        if (index == null || split == null || image == null || view.width <= 0 || view.height <= 0) { overlay.highlight(null); return }
        val w = image.intrinsicWidth.toFloat(); val h = image.intrinsicHeight.toFloat()
        if (w <= 0 || h <= 0) { overlay.highlight(null); return }
        val scale = FrameFit.scale(w, h, view.width.toFloat(), view.height.toFloat())
        val left = (view.width - w * scale) / 2f
        val top = (view.height - h * scale) / 2f
        val mid = left + w * scale * split
        val rect = if (index == 0) RectF(left, top, mid, top + h * scale) else RectF(mid, top, left + w * scale, top + h * scale)
        if (!rect.intersect(0f, 0f, view.width.toFloat(), view.height.toFloat())) { overlay.highlight(null); return }
        view.matrix.mapRect(rect)
        rect.offset(view.left.toFloat(), view.top.toFloat())
        val parent = (view.parent as? View)?.parent as? View ?: return
        rect.offset(photoDeck.left.toFloat(),photoDeck.top.toFloat())
        if (rect.intersect(parent.paddingLeft.toFloat(), parent.paddingTop.toFloat(), (parent.width-parent.paddingRight).toFloat(), (parent.height-parent.paddingBottom).toFloat())) overlay.highlight(rect)
        else overlay.highlight(null)
    }

    private fun previousDisplay() {
        cancelForcedVideo("navigation")
        if (videoPlayback?.displayed == false) stopVideo("navigation")
        if (transitioning || manualAdvance) { inlineNotice("Wait for the next photo"); return }
        freezePlayback()
        history.back()?.let(::showRemembered) ?: inlineNotice("No earlier photo in history")
    }

    private fun nextDisplay() {
        cancelForcedVideo("navigation")
        if (transitioning || manualAdvance) { inlineNotice("Wait for the next photo"); return }
        history.forward()?.let { showRemembered(it); return }
        stopVideo("navigation")
        handler.removeCallbacks(slideshowRunnable)
        cancelFrame()
        manualAdvance = paused
        slideshowRunnable.run()
    }


    private val handler = Handler(Looper.getMainLooper())
    private var serviceScope: CoroutineScope? = null
    private val discovery = DiscoveryRefresh()
    private var refreshJob: Job? = null
    private var nextRefreshAt = 0L
    private var scheduledRefreshMinutes = 0
    private var seenManualRevision = 0L
    private var connection = ConnectionRetry()
    private var recoveryJob: Job? = null
    private var cacheIndexJob: Job? = null
    private var cachedAssets = emptySet<String>()
    private var offlineOrder = OfflineOrder()
    private var visibleAssets = emptySet<String>()
    private var incomingAssets = emptySet<String>()
    private var playbackImages: PlaybackImages? = null
    private val sourceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if(key == null || key.startsWith(VideoSettings.PREFIX)) {
            cancelForcedVideo("settings_changed"); stopVideo("settings_changed"); videoCadence.reset()
            videoDurationRejected.clear()
            if(serviceScope != null) {
                updateVideoInventory(ImmichSettingsStore.discoveryConfig(this),VideoSettings.read(this))
                if(!paused && !transitioning) scheduleNextFrame(0L)
            }
        }
        if (ImmichSettingsStore.isDiscoverySourceKey(key) && serviceScope != null) {
            val config=ImmichSettingsStore.discoveryConfig(this)
            maybeRefreshRemotePhotos(config)
            updateVideoInventory(config,VideoSettings.read(this))
        }
    }

    private val fallbackImages = listOf(
        R.drawable.photo1,
        R.drawable.photo2,
        R.drawable.photo3
    )

    private var currentImageIndex = 0
    private var rotationDatabase: ShuffleDatabase? = null
    private var rotation: ShuffleRotation? = null
    private var rotationLoad: Job? = null
    private var orderedIds = emptyList<String>()
    private var smartRotation: SmartRotation? = null
    private var smartLoading: Job? = null
    private var smartEnriching: Job? = null
    private var smartNextCheck = 0L
    private var smartGeneration = 0
    private var smartLoadedGeneration = -1
    private var smartFallback = false
    private var smartRetryAt = 0L
    private var fixedNextIndex = 0
    private var fixedPositions = emptyMap<String, Int>()
    private var frameGeneration = 0L
    private var primaryLoadingSince: Long? = null
    private var primaryRequest: Job? = null
    private var companionRequest: Job? = null
    private val prefetched = linkedMapOf<String, Drawable>()
    private var prefetchRequest: Job? = null
    private var prefetchAsset: String? = null
    private var prefetchGeneration = 0L
    private val prefetchFailures = mutableMapOf<String, Long>()
    private var lastTransitionMode: SlideshowTransitionMode? = null
    private val slideshowRandom = Random(System.currentTimeMillis())
    @Volatile
    private var fallbackReason: String = "Loading Immich photos..."
    private var showingPrimaryImage = true

    private val immichRepository = ImmichRepository()

    private val connectionRetryRunnable = Runnable(::retryConnection)

    private fun retryConnection() {
        if (serviceScope != null && connection.failure != null) {
            val config = ImmichSettingsStore.discoveryConfig(this)
            maybeRefreshRemotePhotos(config)
            recoverConnection(config)
            if (refreshJob?.isActive == true && recoveryJob?.isActive != true &&
                SystemClock.elapsedRealtime() >= connection.retryAt) {
                handler.postDelayed(connectionRetryRunnable, 1_000L)
            }
        }
    }

    private val slideshowRunnable = object : Runnable {

        override fun run() {
            if (paused && !manualAdvance) return
            if (videoTestMode != null || videoPlayback?.displayed == true || videoPlan?.intent == VideoStart.HISTORY) return
            if (transitioning) { scheduleNextFrame(500L); return }
            if (!history.atLatest) { history.forward()?.let(::showRemembered); return }
            val intervalMs = intervalSecondsForSlide()

            try {
                Log.d(TAG, "Frame tick: idx=$currentImageIndex remoteCount=${discovery.urls.size} intervalMs=$intervalMs")
                val config = ImmichSettingsStore.discoveryConfig(this@MyDreamService)
                maybeRefreshRemotePhotos(config)
                indexCache(config)
                recoverConnection(config)
                updateConnection(config)
                val loadingSince = primaryLoadingSince
                if (loadingSince != null && SystemClock.elapsedRealtime() - loadingSince < 30_000L) return
                cancelFrame()
                val videoSettings=VideoSettings.read(this@MyDreamService)
                updateVideoInventory(config,videoSettings)
                videoFreshFrame = videoSettings.enabled
                val engine = videoPlayback
                if(videoSettings.enabled && videoCadence.due(videoSettings.every)) {
                    beginVideoOpportunity()
                    val plan=videoPlan
                    if(plan?.intent==VideoStart.AUTOMATIC && !validVideoReservation(plan)) stopVideo("rotation_revalidate")
                    if(engine?.intent==VideoStart.AUTOMATIC && !localPlayback() && engine.present()) return
                    substituteSlowPlan(videoSettings)
                    endVideoOpportunity(OpportunityEnd.DEFERRED)
                    // R6-R14 FR-01/FR-05: the boundary fell back to a photograph, but the video remains
                    // due; photographs continue and the next prepared video presents at the next boundary.
                    videoCadence.boundaryMissed()
                    VideoDiagnostics.event("opportunity_fallback", 0L,
                        "reserve=${videoReserve.list().count { it.ready }}/${videoReserve.size} " +
                            "plan=${when { videoPlan == null -> "none"; videoPlan?.ready == true -> "ready"; else -> "preparing" }}")
                }
                prepareUpcomingVideo(config, videoSettings)
                fillVideoReserve(videoSettings)

                val activeRemoteImages = discovery.urls

                if (activeRemoteImages.isNotEmpty()) {
                    if (activeImageView().drawable != null) fallbackBanner.visibility = View.GONE
                    val offline = localPlayback()
                    val smart = if (config.smart) loadSmart(config, offline) else null
                    if (config.smart && smart == null && (!offline || !smartFallback)) return
                    val settings = if (smart == null) null else RotationControls.read(this@MyDreamService)
                    val local = if (offline) cachedAssets else null
                    val blocked = visibleAssets + incomingAssets
                    val choice = if (settings == null) null else smart?.choose(settings, blocked, local,
                        allowNewCycle=discovery.lastSuccess?.let { System.currentTimeMillis()-it in 0..120*60_000L }==true && discovery.lastFailure==null)
                        ?: if(offline) smart?.choose(settings,emptySet(),local,allowNewCycle=false) else null
                    val shuffle = if (config.shuffle && !config.smart) shuffleRotation(config) else null
                    if (config.shuffle && !config.smart && shuffle == null) return
                    val asset = if (smart != null) choice?.photo?.id
                        else if (offline) offlineAsset(shuffle, true, blocked)
                        else if (shuffle != null) shuffle.nextPrimary() else orderedIds.getOrNull(fixedNextIndex)
                    if (asset != null) {
                        videoCadence.beginPhotoDisplay()
                        displayRemoteImageWithTransition(
                        asset = asset,
                        shuffle = shuffle,
                        config = config,
                        offline = offline,
                        intervalMs = intervalMs,
                        smart = smart, smartChoice = choice, smartSettings = settings
                    ) } else if (activeImageView().drawable == null) {
                        showRemoteStatus(if (offline) "Immich unavailable. No eligible cached photographs."
                            else "Waiting for an eligible photograph...")
                    }
                } else if (config.auth != null) {
                    showRemoteStatus(fallbackReason.ifBlank { "No Immich photographs available." })
                } else {
                    fallbackBanner.visibility = View.VISIBLE
                    fallbackBanner.text = "FALLBACK MODE\nReason: $fallbackReason"
                    val fallbackResId = fallbackImages[currentImageIndex % fallbackImages.size]
                    Log.d(TAG, "Showing fallback image index=${currentImageIndex % fallbackImages.size} resId=$fallbackResId reason=$fallbackReason")
                    displayFallbackImageWithTransition(
                        fallbackResId = fallbackResId,
                        intervalMs = intervalMs
                    )
                }

                fillPrefetch(config)
                currentImageIndex += 1
            } catch (t: Throwable) {
                Log.e(TAG, "Slideshow frame failed")
                fallbackBanner.visibility = View.VISIBLE
                fallbackBanner.text = "Unable to display frame."
                currentImageIndex += 1
            } finally {
                if (manualAdvance && primaryLoadingSince == null && !transitioning) manualAdvance = false
                scheduleNextFrame(intervalMs)
            }
        }
    }

    private fun scheduleNextFrame(delayMs: Long) {
        handler.removeCallbacks(slideshowRunnable)
        if (serviceScope != null && videoTestMode == null && !paused && videoPlayback?.displayed != true) handler.postDelayed(slideshowRunnable, delayMs)
    }

    override fun onAttachedToWindow() {

        super.onAttachedToWindow()
        Log.d(TAG, "onAttachedToWindow")
        dreamActive = true
        volumeSessionClosed = false
        rootContainer = null
        musicSession = null
        startupGate.reset()

        val launchMode = videoTestRequest.take(
            videoScopeFor(ImmichSettingsStore.discoveryConfig(this), VideoSettings.read(this)), SystemClock.elapsedRealtime())
        isInteractive = launchMode != null || InteractiveSettings.enabled(this)
        isFullscreen = true
        startupRecorder = null
        runCatching {
            val now = System.currentTimeMillis()
            val trigger = StartupTrigger.describe(launchMode != null,
                StartupTrigger.consumeSettingsStart(SystemClock.elapsedRealtime()))
            val id = "$now-${SystemClock.elapsedRealtime()}"
            val connected = SpotifyAudio.connected(this)
            val session = StartupMusicSession(
                id = id, startedAt = now, version = BuildConfig.VERSION_NAME, build = BuildConfig.VERSION_CODE,
                trigger = trigger, autostartEnabled = SpotifyAudio.enabled(this),
                accountName = SpotifyAudio.savedAccount(this)?.name,
                playlistName = SpotifyAudio.selected(this)?.name,
                renewalRequired = SpotifyAudio.needsRenewal(this),
                configuredPlayer = if (connected) SpotifyAudio.deviceName(this) else null
            )
            startupRecorder = MediaDiagnostics.beginStartup(this, session)
        }

        frameBackground = FixedPhotoBackground(this)
        primaryImageView = newSlideImageView()
        secondaryImageView = newSlideImageView().apply { alpha = 0f }

        fallbackBanner = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#B3000000"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            text = fallbackReason
            gravity = Gravity.START
        }

        val videoLayer = FrameLayout(this)
        videoBackground = FixedPhotoBackground(this)
        videoDeck = FrameLayout(this).apply {
            setBackgroundColor(0xff20242a.toInt())
            addView(videoBackground,FrameLayout.LayoutParams(-1,-1))
            addView(videoLayer,FrameLayout.LayoutParams(-1,-1))
        }
        photoDeck = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(frameBackground,FrameLayout.LayoutParams(-1,-1))
            addView(primaryImageView,FrameLayout.LayoutParams(-1,-1))
            addView(secondaryImageView,FrameLayout.LayoutParams(-1,-1))
        }
        val retained = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        displayHandoff = DisplayHandoff(retained)
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            val rim = dp(24)
            setPadding(rim, rim, rim, rim)
            clipToPadding = true
            foreground = PictureFrameRim(rim)
            addView(videoDeck, FrameLayout.LayoutParams(-1,-1))
            addView(photoDeck, FrameLayout.LayoutParams(-1,-1))
            addView(retained, FrameLayout.LayoutParams(-1,-1))
            addView(
                fallbackBanner,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP
                )
            )
        }

        videoProgressView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xdd1a1a1a.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            visibility = View.GONE
            container.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        setContentView(container)
        rootContainer = container
        VideoDiagnostics.reset()
        videoFailures.reset()
        volumeOverlay = StartupVolumeOverlay(container)
        startupVolume = SpotifyVolumeController(applicationContext) { volumeOverlay?.update(it) }
        videoPlayback = VideoPlayback(this, videoLayer, handler, videoRandom,
            canPresent = {
                !transitioning && interactiveController?.isOpen != true && musicSession?.isOpen != true &&
                    !videoInfoOpen
            },
            visible = ::showVideo,
            retain = ::retainVideo,
            qualified = ::videoQualified,
            finished = { reason, shown, watch -> videoFinished(reason,shown,watch=watch) })

        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
            playbackImages = PlaybackImages(applicationContext, it)
        }
        if (isInteractive) {
            val overlay = InteractiveOverlay(this, container)
            interactiveOverlay = overlay
            interactiveController = InteractiveController(this, overlay, serviceScope!!,
                assets = { visibleAssets.toList() }, pause = ::freezePlayback,
                toggle = { if (!manualAdvance) { if (paused) resumePlayback() else freezePlayback() } },
                previous = ::previousDisplay, next = ::nextDisplay, touch = ::resetInteractionTimeout,
                canOpen = {
                    val ready = !transitioning && !manualAdvance && videoPlayback?.displayed != true && activeImageView().drawable != null
                    if (!ready) inlineNotice("Wait for the current photograph")
                    ready
                }, highlight = ::highlightPhoto, canPlayVideo = { VideoSettings.read(this).enabled }, playVideo = ::requestNextVideo)
        }
        requireNotNull(startupVolume).prepare { result -> onStartupVolumeFinished(result) }
        ImmichSettingsStore.discoveryPreferences(this).registerOnSharedPreferenceChangeListener(sourceListener)
        Log.i(DISCOVERY_TAG, "event=startup appVersion=${BuildConfig.VERSION_NAME} buildCode=${BuildConfig.VERSION_CODE} fallbackCount=${fallbackImages.size}")
        nextRefreshAt = 0L
        serviceScope?.launch(Dispatchers.IO) { VideoPrepClient.cleanStale(this@MyDreamService) }
        if (launchMode == null) slideshowRunnable.run() else startVideoTest(launchMode)
    }

    /** Starts Spotify after the bounded volume attempt; photo and video playback already run independently. */
    private fun onStartupVolumeFinished(result: StartupVolumeResult) {
        if (!dreamActive || volumeSessionClosed) return
        startupGate.resolve(result)
        volumeOverlay?.update(null)
        val notice = startupGate.diagnosticMessage()
        Log.i("ScreenSaverVolume", "PlaybackGate: musicAutostart=${startupGate.allowsAutomaticAudio()} videoAutostart=true outcome=${result.outcome.name} settled=${result.settled}")
        if (notice != null) inlineNotice(notice)
        val container = rootContainer ?: return
        val controller = startupVolume ?: return
        if (musicSession != null) return
        val recorder = startupRecorder
        recorder?.recordVolumeGate(result.outcome.name, result.original, result.target, result.settled,
            result.steps, result.receiverOverride, result.durationMs, startupGate.allowsAutomaticAudio(), notice)
        musicSession = SpotifyMusicSession(this, container, { addAccount ->
            // Launch while the dream is visible, then finish so it cannot cover Settings.
            try {
                startActivity(android.content.Intent(this,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("settings_category",7).putExtra("spotify_add_account",addAccount))
                finish()
            } catch (_:Exception) { inlineNotice("Open ScreenSaver settings from TV Home.") }
        }, { interactiveController?.isOpen == true || videoInfoOpen }, controller, recorder)
        if (startupGate.allowsAutomaticAudio()) {
            val reason = when {
                !SpotifyAudio.enabled(this) -> "Music autostart is disabled"
                SpotifyAudio.selected(this) == null -> "No Spotify playlist selected"
                !SpotifyAudio.connected(this) -> "Spotify is not paired"
                else -> null
            }
            if (reason != null) recorder?.notAttempted(reason) else musicSession?.begin()
        } else {
            recorder?.notAttempted(notice ?: "Startup volume gate withheld automatic audio")
        }
    }

    private fun closeVolumeSession() {
        if (volumeSessionClosed) return
        volumeSessionClosed = true
        volumeOverlay?.update(null)
        volumeOverlay = null
        val session = musicSession
        musicSession = null
        if (session != null) session.end()
        else {
            val controller = startupVolume
            controller?.stopSession()
            controller?.restore(safe = true)
        }
        // Ordered after the session's dispatch-gate protected terminal transition (Correction R2)
        // so a recovery attempt committed just before the end is recorded before the end marker.
        startupRecorder?.recordEnded(System.currentTimeMillis())
    }

    override fun onDreamingStopped() {
        super.onDreamingStopped()
        Log.d(TAG, "onDreamingStopped")
        stopDiscovery()
    }

    override fun onDetachedFromWindow() {
        stopDiscovery()
        super.onDetachedFromWindow()
    }

    override fun onDestroy() {
        dreamActive = false
        cancelForcedVideo("dream_exit")
        stopVideo("dream_exit")
        closeVolumeSession()
        super.onDestroy()
    }

    private fun stopDiscovery() {
        dreamActive = false
        rootContainer = null
        cancelForcedVideo("dream_exit")
        stopVideo("dream_exit")
        videoPlayback = null
        handler.removeCallbacks(videoTestAdvance)
        testListJob?.cancel()
        testListJob = null
        videoTestMode = null
        videoProgressView = null
        videoJob?.cancel()
        videoJob = null
        videoScope = null
        videoInventory = emptyMap()
        videoMp4 = emptySet()
        videoDurationRejected.clear()
        videoFailures.reset()
        videoCadence.reset()
        closeVolumeSession()
        handler.removeCallbacks(autoResume)
        interactiveController?.close()
        interactiveController = null
        interactiveOverlay = null
        handler.removeCallbacks(slideshowRunnable)
        handler.removeCallbacks(connectionRetryRunnable)
        ImmichSettingsStore.discoveryPreferences(this).unregisterOnSharedPreferenceChangeListener(sourceListener)
        serviceScope?.cancel()
        serviceScope = null
        resetSmart()
        playbackImages?.close()
        playbackImages = null
        refreshJob = null
        recoveryJob = null
        cacheIndexJob = null
        cachedAssets = emptySet()
        discovery.reset()
        clearPrefetch()
        cancelFrame()
        if (::primaryImageView.isInitialized) clearDisplayed()
        rotation = null
        rotationLoad = null
        rotationDatabase?.close()
        rotationDatabase = null
    }

    private fun maybeRefreshRemotePhotos(config: DiscoveryConfig) {
        val scope = serviceScope ?: return
        if (discovery.updateConfig(config)) {
            stopVideo("source_changed"); videoJob?.cancel(); videoJob=null; videoScope=null; videoInventory=emptyMap(); videoMp4=emptySet(); videoDurationRejected.clear(); videoCadence.reset()
            VideoRotationDiagnostics.latest = null
            resetSmart()
            refreshJob?.cancel()
            recoveryJob?.cancel()
            recoveryJob = null
            handler.removeCallbacks(connectionRetryRunnable)
            cacheIndexJob?.cancel()
            cacheIndexJob = null
            cachedAssets = emptySet()
            offlineOrder = OfflineOrder()
            connection = ConnectionRetry()
            seenManualRevision = config.shuffleScope()?.let { PlaybackDiagnostics.read(it).manualRevision } ?: 0
            clearPrefetch()
            cancelFrame()
            rotationLoad?.cancel()
            rotationLoad = null
            rotation = null
            orderedIds = emptyList()
            fixedNextIndex = 0
            fixedPositions = emptyMap()
            clearDisplayed()
            showRemoteStatus("Loading Immich photos...")
            nextRefreshAt = 0L
            fallbackReason = "Loading Immich photos..."
        }
        if (config.auth == null || !config.hasSelection()) {
            fallbackReason = if (config.auth == null) "Immich is not configured in app setup."
                else "No Immich albums selected in app setup."
            return
        }
        val source = config.shuffleScope() ?: return
        val manualRevision = PlaybackDiagnostics.read(source).manualRevision
        if (manualRevision != seenManualRevision && refreshJob?.isActive != true) {
            seenManualRevision = manualRevision
            refreshJob = scope.launch {
                try {
                    val saved = immichRepository.cached(this@MyDreamService, config) ?: return@launch
                    val positions = prepareInventory(saved.first)
                    if (!discovery.restoreNewer(config, saved.second, saved.third)) return@launch
                    applyInventory(saved.first, positions)
                    markConnectionSuccess(saved.third)
                    updateConnection(config)
                    nextRefreshAt = SystemClock.elapsedRealtime() +
                        inventoryRefreshDelay(saved.third, System.currentTimeMillis(), config.refreshMinutes)
                    fillPrefetch(config)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PlaybackDiagnostics.error(source, "Unable to read refreshed inventory")
                }
            }
            return
        }
        if (scheduledRefreshMinutes != config.refreshMinutes && connection.failure == null) {
            discovery.lastSuccess?.let {
                nextRefreshAt = SystemClock.elapsedRealtime() +
                    inventoryRefreshDelay(it, System.currentTimeMillis(), config.refreshMinutes)
            }
            scheduledRefreshMinutes = config.refreshMinutes
        }
        if (SystemClock.elapsedRealtime() < nextRefreshAt) return
        if (connection.failure != null && (discovery.lastSuccess != null ||
                SystemClock.elapsedRealtime() < connection.retryAt || recoveryJob?.isActive == true)) return
        val ticket = discovery.begin(config, System.currentTimeMillis()) ?: return
        val started = SystemClock.elapsedRealtime()
        Log.i(DISCOVERY_TAG, "event=refresh_start startMs=${ticket.startedAt} albums=${config.albums.size} active=${discovery.urls.size}")
        refreshJob = scope.launch {
            try {
                if (discovery.lastSuccess == null && discovery.urls.isEmpty()) {
                    val cached = try { immichRepository.cached(this@MyDreamService, config) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    if (cached != null && config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) {
                        val positions = prepareInventory(cached.first)
                        discovery.restore(ticket, cached.second, cached.third)
                        applyInventory(cached.first, positions)
                        fallbackReason = if (cached.first.isEmpty()) "No eligible photographs." else ""
                        cachedAssets = withContext(Dispatchers.IO) { PhotoStorage.cache(applicationContext).assets(source) }
                        if (cachedAssets.any { it in fixedPositions }) scheduleNextFrame(0)
                        val age = System.currentTimeMillis() - cached.third
                        val delay = inventoryRefreshDelay(cached.third, System.currentTimeMillis(), config.refreshMinutes)
                        Log.i(DISCOVERY_TAG, "event=inventory_restored eligible=${cached.first.size} ageMs=$age")
                        if (delay > 0L) {
                            nextRefreshAt = SystemClock.elapsedRealtime() + delay
                            Log.i(DISCOVERY_TAG, "event=refresh_skipped reason=fresh_cache eligible=${cached.first.size}")
                            return@launch
                        }
                    }
                }
                PlaybackDiagnostics.refresh(source, started = true)
                val (result, urls, savedAt) = immichRepository.discoverSelectedAlbums(config, shufflePreview = false, context = this@MyDreamService)
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) return@launch
                val positions = prepareInventory(result.ids)
                val completedAt = System.currentTimeMillis()
                if (!discovery.success(ticket, urls, savedAt)) return@launch
                applyInventory(result.ids, positions)
                if (urls.isNotEmpty() && currentImageIndex >= urls.size) currentImageIndex = 0
                fallbackReason = if (urls.isEmpty()) "Immich returned no playable images from selected source." else ""
                nextRefreshAt = SystemClock.elapsedRealtime() +
                    inventoryRefreshDelay(savedAt, completedAt, config.refreshMinutes)
                markConnectionSuccess(completedAt)
                updateConnection(config)
                PlaybackDiagnostics.refresh(source, false, true, SystemClock.elapsedRealtime() - started)
                logRefresh(ticket, started, completedAt, "success", "retained=false ${result.summary()}")
                fillPrefetch(config)
            } catch (e: CancellationException) {
                if (PlaybackDiagnostics.read(source).loading) PlaybackDiagnostics.refresh(source, false)
                logRefresh(ticket, started, System.currentTimeMillis(), "cancelled", "")
                throw e
            } catch (e: Exception) {
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) return@launch
                val reason = (e as? DiscoveryFailure)?.reason ?: "unexpected_discovery_error"
                if (!discovery.fail(ticket, reason)) return@launch
                fallbackReason = "Unable to refresh Immich photo inventory."
                val unavailable = ConnectionRetry.discoveryFailure(reason)
                if (unavailable != null) {
                    markConnectionFailure(config, unavailable)
                    nextRefreshAt = connection.retryAt
                } else {
                    nextRefreshAt = SystemClock.elapsedRealtime() + 60_000L
                }
                PlaybackDiagnostics.refresh(source, false, false, SystemClock.elapsedRealtime() - started)
                logRefresh(ticket, started, System.currentTimeMillis(), "failure",
                    "retained=${discovery.lastSuccess != null} reason=${discovery.lastFailure}")
            } finally {
                discovery.cancel(ticket)
            }
        }
    }

    private suspend fun prepareInventory(ids: List<String>): Map<String, Int> =
        withContext(Dispatchers.IO) { ids.withIndex().associate { it.value to it.index } }

    private fun applyInventory(ids: List<String>, positions: Map<String, Int>) {
        if (orderedIds == ids) return
        clearPrefetch()
        val nextFixed = orderedIds.getOrNull(fixedNextIndex)
        orderedIds = ids
        smartGeneration++
        smartNextCheck = 0L
        fixedPositions = positions
        if ((visibleAssets + incomingAssets).any { it !in fixedPositions }) {
            cancelFrame()
            clearDisplayed()
            scheduleNextFrame(0L)
        } else if (history.values().any { display -> display.assets.any { it !in fixedPositions } }) {
            history.clear()
            if (!transitioning) rememberDisplay()
        }
        fixedNextIndex = positions[nextFixed] ?: 0
        rotation?.reconcile(ids)
    }

    private fun clearDisplayed() {
        cancelForcedVideo("display_reset"); stopVideo("display_reset"); videoCadence.reset()
        history.clear()
        interactiveController?.close()
        paused = false
        transitioning = false
        manualAdvance = false
        handler.removeCallbacks(autoResume)
        interactiveOverlay?.paused(false)
        frameBackground.clear()
        pendingMotion = null
        visibleAssets = emptySet()
        incomingAssets = emptySet()
        visibleSplit = null
        incomingSplit = null
        for (view in listOf(primaryImageView, secondaryImageView)) {
            view.animate().withEndAction(null).cancel()
            view.dividerSplit = null
            view.setImageDrawable(null)
        }
        showingPrimaryImage = true
        resetTransitionState(primaryImageView, 1f)
        resetTransitionState(secondaryImageView, 0f)
    }

    private fun indexCache(config: DiscoveryConfig) {
        val source = config.shuffleScope() ?: return
        if (cacheIndexJob?.isActive == true) return
        cacheIndexJob = serviceScope?.launch {
            cachedAssets = withContext(Dispatchers.IO) { PhotoStorage.cache(applicationContext).assets(source) }
        }
    }

    private fun localPlayback(): Boolean =
        connection.failure != null || connection.lastSuccess == null && cachedAssets.any { it in fixedPositions }

    private fun offlineAsset(shuffle: ShuffleRotation?, primary: Boolean, avoid: Set<String>): String? {
        val eligible = cachedAssets.filter { it in fixedPositions }
        val ordered = if (shuffle != null) eligible else eligible.sortedBy {
            val position = fixedPositions.getValue(it)
            (position - fixedNextIndex + orderedIds.size) % orderedIds.size
        }
        val candidates = if (primary) offlineOrder.candidates(ordered, avoid)
            else ordered.filterNot { it in avoid }
        return if (shuffle != null) shuffle.nextOffline(candidates, primary) else candidates.firstOrNull()
    }

    private fun recoverConnection(config: DiscoveryConfig) {
        if (!localPlayback() || refreshJob?.isActive == true || recoveryJob?.isActive == true ||
            SystemClock.elapsedRealtime() < connection.retryAt) return
        val asset = cachedAssets.firstOrNull { it in fixedPositions } ?: orderedIds.getOrNull(fixedNextIndex)
        if (asset == null && discovery.lastSuccess == null) return
        recoveryJob = serviceScope?.launch {
            try {
                if (asset == null || connection.failure == null) {
                    playbackImages?.probe(config) ?: return@launch
                } else {
                    val result = requestImage(config, asset, primaryImageView, false, forceNetwork = true)
                    if (result.failure != null) {
                        markConnectionFailure(config, result.failure)
                        return@launch
                    }
                    if (!result.serverContact) playbackImages?.probe(config) ?: return@launch
                }
                markConnectionSuccess(System.currentTimeMillis())
                maybeRefreshRemotePhotos(config)
                if (activeImageView().drawable == null && primaryLoadingSince == null) scheduleNextFrame(0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = (e as? DiscoveryFailure)?.reason.orEmpty()
                markConnectionFailure(config,
                    ConnectionRetry.discoveryFailure(reason) ?: ConnectionRetry.UNAVAILABLE)
            } finally {
                if (serviceScope != null && config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) {
                    updateConnection(config, recovering = false)
                }
            }
        }
    }

    private fun markConnectionSuccess(wallTime: Long) {
        connection.succeeded(wallTime)
        handler.removeCallbacks(connectionRetryRunnable)
    }

    private fun markConnectionFailure(config: DiscoveryConfig, reason: String) {
        val now = SystemClock.elapsedRealtime()
        connection.failed(now, reason)
        updateConnection(config)
        handler.removeCallbacks(connectionRetryRunnable)
        handler.postDelayed(connectionRetryRunnable, connection.retryAt - now)
    }

    private fun updateConnection(config: DiscoveryConfig, recovering: Boolean = recoveryJob?.isActive == true) {
        val source = config.shuffleScope() ?: return
        val state = when {
            recovering -> "Recovering"
            connection.failure != null && localPlayback() && (visibleAssets + incomingAssets).isNotEmpty() -> "Offline playback"
            connection.failure != null -> connection.failure.orEmpty()
            connection.lastSuccess != null -> "Connected"
            else -> "Unknown"
        }
        PlaybackDiagnostics.connection(source, state, connection.failure)
        PlaybackDiagnostics.update(source) {
            it.copy(replenishment = when {
                localPlayback() -> "Paused"
                prefetchAsset != null -> "Replenishing"
                else -> "Idle"
            })
        }
    }

    private fun logRefresh(ticket: DiscoveryRefresh.Ticket, started: Long, completedAt: Long, result: String, detail: String) {
        Log.i(DISCOVERY_TAG, "event=refresh_end startMs=${ticket.startedAt} endMs=$completedAt " +
            "durationMs=${SystemClock.elapsedRealtime() - started} result=$result " +
            "active=${discovery.urls.size} successCount=${discovery.successes} failureCount=${discovery.failures} " +
            "incompleteCount=${discovery.incomplete} lastSuccessMs=${discovery.lastSuccess ?: "unavailable"} $detail")
    }

    private fun intervalSecondsForSlide(): Long {
        return ImmichSettingsStore.loadSlideshowSettings(this).intervalSeconds
            .coerceAtLeast(1)
            .toLong() * 1000L
    }

    private inner class SlideImageView : ImageView(this@MyDreamService) {
        var dividerSplit: Float? = null
            set(value) { field = value; invalidate() }
        private val dividerPaint = android.graphics.Paint().apply { color = 0xffd6c2a4.toInt() }
        var afterDraw: (() -> Unit)? = null
        override fun onDraw(canvas: Canvas) {
            drawable?.let { image ->
                val w = image.intrinsicWidth.toFloat()
                val h = image.intrinsicHeight.toFloat()
                if (w > 0f && h > 0f && width > 0 && height > 0) {
                    val scale = FrameFit.scale(w, h, width.toFloat(), height.toFloat())
                    val old = android.graphics.Rect(image.bounds)
                    canvas.save()
                    canvas.clipRect(0, 0, width, height)
                    canvas.translate((width - w * scale) / 2f, (height - h * scale) / 2f)
                    canvas.scale(scale, scale)
                    try {
                        image.setBounds(0, 0, w.toInt(), h.toInt())
                        image.draw(canvas)
                    } finally { image.bounds = old; canvas.restore() }
                    // Draw after the bitmap rather than baking a translucent line into it.
                    // The line follows the actual seam during existing pair motion and replay.
                    PhotoLayout.dividerX(width.toFloat(), w, scale, dividerSplit)?.let { x ->
                        dividerPaint.strokeWidth = PhotoLayout.dividerWidth(width.toFloat())
                        canvas.drawLine(x, 0f, x, height.toFloat(), dividerPaint)
                    }
                } else super.onDraw(canvas)
            }
            if (alpha <= 0f || !isShown) {
                if (afterDraw != null) postInvalidateOnAnimation()
                return
            }
            val callback = afterDraw ?: return
            afterDraw = null
            post { callback() }
        }
    }

    private fun newSlideImageView(): SlideImageView {
        return SlideImageView().apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 1f
        }
    }

    private fun activeImageView(): SlideImageView {
        return if (showingPrimaryImage) primaryImageView else secondaryImageView
    }

    private fun inactiveImageView(): SlideImageView {
        return if (showingPrimaryImage) secondaryImageView else primaryImageView
    }

    private fun transitionDurationMs(intervalMs: Long): Long {
        return (intervalMs / 4L).coerceIn(400L, 1500L)
    }

    private fun transitionModeForSlide(): SlideshowTransitionMode {
        val enabledTransitions = ImmichSettingsStore.loadSlideshowSettings(this).enabledTransitions
            .ifEmpty { SlideshowTransitionMode.values().toSet() }

        val candidates = enabledTransitions
            .filter { it != lastTransitionMode }
            .ifEmpty { enabledTransitions.toList() }

        val chosen = candidates.random(slideshowRandom)
        lastTransitionMode = chosen
        return chosen
    }

    private fun showRemoteStatus(message: String) {
        fallbackBanner.text = message
        fallbackBanner.visibility = View.VISIBLE
    }

    private fun displayRemoteImageWithTransition(
        asset: String,
        shuffle: ShuffleRotation?,
        config: DiscoveryConfig,
        offline: Boolean,
        intervalMs: Long,
        smart: SmartRotation? = null,
        smartChoice: SmartChoice? = null,
        smartSettings: SmartSettings? = null
    ) {
        val manualPresentation = manualAdvance
        val nextView = inactiveImageView()
        val previousView = activeImageView()
        val fadeDuration = transitionDurationMs(intervalMs)

        nextView.animate().cancel()
        nextView.alpha = 0f

        // Keep the active photograph visible until the replacement is decoded.
        nextView.dividerSplit = null
        nextView.setImageDrawable(null)
        primaryLoadingSince = SystemClock.elapsedRealtime()
        val frame = frameGeneration
        primaryRequest = loadPrepared(asset, config, offline, nextView, onSuccess = { primaryDrawable ->
                if (frame == frameGeneration) primaryLoadingSince = null
                if (frame == frameGeneration && asset in fixedPositions) {
                    incomingAssets = setOf(asset)
                    incomingSplit = null
                    nextView.setImageDrawable(primaryDrawable)
                    fallbackBanner.visibility = View.GONE
                    runTransition(previousView, nextView, fadeDuration, intervalMs)
                    // Give a slow successful load a full display interval.
                    scheduleNextFrame(intervalMs)
                    whenVisible(nextView, frame) {
                        recordVideoCadence(asset, config)
                        if (smart != null && smartChoice != null && smartSettings != null)
                            recordSmart(config, smart, smartChoice, smartSettings, offline, manual = manualPresentation)
                        else recordDisplayed(asset, shuffle, config, offline, manual = manualPresentation)
                        if ((!paused || manualAdvance) && shouldUseSideBySide(primaryDrawable)) {
                            val paired = if (smart != null && smartSettings != null)
                                smart.choose(smartSettings, visibleAssets + incomingAssets + asset, if (offline) cachedAssets else null, asset,allowNewCycle=false)
                            else null
                            val companion = if (smart != null) paired?.photo?.id
                                else if (config.smart) null
                                else if (offline) offlineAsset(shuffle, false, setOf(asset))
                                else if (shuffle != null) shuffle.nextCompanion()
                                else orderedIds.getOrNull(fixedNextIndex)?.takeIf { it != asset }
                            if (companion != null) {
                                loadCompanionIntoView(asset, companion, config, offline, primaryDrawable, nextView, frame, shuffle,
                                    smart, paired, smartSettings)
                                fillPrefetch(ImmichSettingsStore.discoveryConfig(this))
                            } else manualAdvance = false
                        } else manualAdvance = false
                        if (smart != null) fillPrefetch(config)
                    }
                } else manualAdvance = false
            }, onError = {
                if (frame == frameGeneration) {
                    primaryLoadingSince = null
                    manualAdvance = false
                    smart?.rejected(asset)
                    if (smart == null && !offline && shuffle == null && connection.failure == null &&
                        orderedIds.getOrNull(fixedNextIndex) == asset) nextFixedAsset()
                    config.shuffleScope()?.let { PlaybackDiagnostics.error(it, "Unable to load a photograph") }
                    fallbackReason = if (connection.failure != null) "Immich unavailable. Looking for cached photographs..."
                        else "Image load failed. Retrying..."
                    if (previousView.drawable == null) showRemoteStatus(fallbackReason)
                    Log.w(TAG, "event=image_load_failed")
                }
            })
    }

    private fun shouldUseSideBySide(primaryDrawable: android.graphics.drawable.Drawable): Boolean {
        val width = primaryDrawable.intrinsicWidth
        val height = primaryDrawable.intrinsicHeight
        if (width <= 0 || height <= 0) {
            return false
        }

        val photoAspect = width.toFloat() / height.toFloat()
        val screenAspect = resources.displayMetrics.widthPixels.toFloat() /
            resources.displayMetrics.heightPixels.toFloat()

        return photoAspect < (screenAspect * 0.72f)
    }

    private fun loadCompanionIntoView(
        primary: String,
        companion: String,
        config: DiscoveryConfig,
        offline: Boolean,
        primaryDrawable: Drawable,
        targetView: SlideImageView,
        frame: Long,
        shuffle: ShuffleRotation?,
        smart: SmartRotation?,
        smartChoice: SmartChoice?,
        smartSettings: SmartSettings?
    ) {
        if (companion !in fixedPositions) { manualAdvance = false; return }
        companionRequest = loadPrepared(companion, config, offline, targetView, onSuccess = { drawable ->
                if (frame == frameGeneration && primary in fixedPositions && companion in fixedPositions) {
                    val combined = composeSideBySideBitmap(primaryDrawable, drawable, targetView.width, targetView.height)
                    if (combined != null) {
                        if (showingPrimaryImage == (targetView === primaryImageView)) {
                            visibleAssets = setOf(primary, companion)
                            visibleSplit = composedSplit
                        } else {
                            incomingAssets = setOf(primary, companion)
                            incomingSplit = composedSplit
                        }
                        targetView.dividerSplit = composedSplit
                        targetView.setImageBitmap(combined)
                        frameBackground.show(PictureFrameBackground.createPair(primaryDrawable, drawable, targetView.width, targetView.height), if (paused) 0L else 400L)
                        whenVisible(targetView, frame) {
                            recordVideoCadence(companion, config)
                            if (smart != null && smartChoice != null && smartSettings != null)
                                recordSmart(config, smart, smartChoice, smartSettings, offline, primary)
                            else if (!offline && shuffle != null) {
                                runCatching {
                                    PresentationHistoryHooks.onlineShuffleCompanion(shuffle, primary, companion,
                                        config.shuffleScope(), manualAdvance, System.currentTimeMillis()) {
                                        MediaDiagnostics.recordRecent(applicationContext, it)
                                    }
                                }
                            }
                            else recordDisplayed(companion, shuffle, config, offline, primary)
                            if (!transitioning && targetView === activeImageView()) rememberDisplay(update = true)
                            manualAdvance = false
                        }
                    } else manualAdvance = false
                } else manualAdvance = false
            }, onError = {
                if (frame == frameGeneration) { manualAdvance = false; smart?.rejected(companion) }
                Log.w(TAG, "event=companion_load_failed")
            })
    }

    private fun recordDisplayed(asset: String, shuffle: ShuffleRotation?, config: DiscoveryConfig,
        offline: Boolean, primary: String? = null, manual: Boolean = false) {
        val tracked = shuffle != null
        val usedBefore = shuffle?.cycleUsed(asset) == true
        val repeat = offline && (shuffle?.isUsed(asset) ?: offlineOrder.hasPlayed(asset))
        if (offline) {
            offlineOrder.displayed(asset)
            if (primary == null) shuffle?.displayedOffline(asset)
            else shuffle?.displayedOffline(primary, asset)
        } else shuffle?.displayed(asset)
        if (!offline && shuffle == null && orderedIds.getOrNull(fixedNextIndex) == asset) nextFixedAsset()
        config.shuffleScope()?.let { source ->
            PlaybackDiagnostics.update(source) {
                it.copy(offline = offline, repeating = repeat || primary != null && it.repeating)
            }
        }
        runCatching {
            val mode = when {
                offline -> PresentationMode.OFFLINE
                primary != null -> PresentationMode.AUTOMATIC
                manual -> PresentationMode.MANUAL_NEXT
                else -> PresentationMode.AUTOMATIC
            }
            MediaDiagnostics.recordRecent(applicationContext, RecentMediaEntry(
                at = System.currentTimeMillis(), kind = MediaKind.PHOTO, assetId = asset,
                scope = config.shuffleScope(), mode = mode, counted = tracked,
                companion = primary != null, companionOf = primary, cycle = shuffle?.cycleNumber,
                photoRepeat = MediaClassification.shufflePhoto(offline, usedBefore, tracked,
                    shuffle?.cycleNumber ?: 1)))
        }
    }

    private fun clearPrefetch() {
        prefetchGeneration++
        prefetchRequest?.cancel()
        prefetchRequest = null
        prefetchAsset = null
        prefetched.clear()
        prefetchFailures.clear()
    }

    private fun fillPrefetch(config: DiscoveryConfig) {
        if (serviceScope == null || config.auth == null || orderedIds.isEmpty()) return
        if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this)) || localPlayback()) return
        val candidates = if (config.smart) {
            if (primaryLoadingSince != null || smartLoadedGeneration != smartGeneration) return
            val settings = RotationControls.read(this)
            listOfNotNull(smartRotation?.choose(settings, visibleAssets + incomingAssets,
                allowNewCycle=discovery.lastSuccess?.let { System.currentTimeMillis()-it in 0..120*60_000L }==true && discovery.lastFailure==null)?.photo?.id)
        } else if (config.shuffle) shuffleRotation(config)?.upcoming(3).orEmpty()
            else (0 until minOf(3, orderedIds.size)).map { orderedIds[(fixedNextIndex + it) % orderedIds.size] }
        prefetched.keys.retainAll(candidates.toSet())
        if (prefetchAsset != null || prefetched.size >= 3) return
        val now = SystemClock.elapsedRealtime()
        prefetchFailures.entries.removeAll { now - it.value >= 30_000L }
        val asset = candidates.firstOrNull { it !in prefetched && it !in prefetchFailures } ?: return
        if (asset !in fixedPositions) return
        val generation = prefetchGeneration
        prefetchAsset = asset
        prefetchRequest = serviceScope?.launch {
            val result = requestImage(config, asset, primaryImageView, false)
            if (generation == prefetchGeneration && prefetchAsset == asset) {
                prefetchAsset = null
                prefetchRequest = null
                acceptImageResult(config, result)
                val drawable = result.drawable
                if (drawable != null) prefetched[asset] = drawable
                else prefetchFailures[asset] = SystemClock.elapsedRealtime()
                handler.post { if (generation == prefetchGeneration) fillPrefetch(config) }
            }
        }
    }

    private fun loadPrepared(asset: String, config: DiscoveryConfig, offline: Boolean, view: ImageView,
        onSuccess: (Drawable) -> Unit, onError: () -> Unit): Job? {
        val ready = prefetched.remove(asset)
        if (ready != null) {
            val frame = frameGeneration
            Log.d(TAG, "event=prefetch_hit buffered=${prefetched.size}")
            handler.post { if (frame == frameGeneration) onSuccess(ready) }
            return null
        }
        if (prefetchAsset == asset) {
            prefetchGeneration++
            prefetchRequest?.cancel()
            prefetchRequest = null
            prefetchAsset = null
        }
        return serviceScope?.launch {
            val result = requestImage(config, asset, view, offline || localPlayback())
            acceptImageResult(config, result)
            val drawable = result.drawable
            if (drawable == null) onError() else onSuccess(drawable)
        }
    }

    private suspend fun requestImage(config: DiscoveryConfig, asset: String, view: ImageView,
        localOnly: Boolean, forceNetwork: Boolean = false): PlaybackImages.Load {
        val metrics = resources.displayMetrics
        val images = playbackImages ?: return PlaybackImages.Load(null)
        return images.load(config, asset,
            view.width.takeIf { it > 0 } ?: metrics.widthPixels,
            view.height.takeIf { it > 0 } ?: metrics.heightPixels,
            localOnly, forceNetwork, visibleAssets + incomingAssets + prefetched.keys)
    }

    private fun acceptImageResult(config: DiscoveryConfig, result: PlaybackImages.Load) {
        if (result.serverContact) markConnectionSuccess(System.currentTimeMillis())
        else if (result.failure != null && connection.failure == null) {
            markConnectionFailure(config, result.failure)
        }
        indexCache(config)
        updateConnection(config)
    }

    private fun whenVisible(view: SlideImageView, frame: Long, displayed: () -> Unit) {
        view.afterDraw = {
            if (frame == frameGeneration && view.isAttachedToWindow) {
                try {
                    displayed()
                } catch (_: android.database.SQLException) {
                    Log.e(TAG, "Unable to save slideshow progress")
                }
            }
        }
        view.invalidate()
    }

    private fun cancelFrame() {
        frameGeneration++
        primaryLoadingSince = null
        primaryRequest?.cancel()
        companionRequest?.cancel()
        primaryRequest = null
        companionRequest = null
        if (::primaryImageView.isInitialized) primaryImageView.afterDraw = null
        if (::secondaryImageView.isInitialized) secondaryImageView.afterDraw = null
    }

    private fun composeSideBySideBitmap(
        leftDrawable: android.graphics.drawable.Drawable,
        rightDrawable: android.graphics.drawable.Drawable,
        canvasWidth: Int, canvasHeight: Int
    ): Bitmap? {
        if (canvasWidth <= 0 || canvasHeight <= 0) {
            return null
        }

        val leftBitmap = drawableToBitmap(leftDrawable) ?: return null
        val rightBitmap = drawableToBitmap(rightDrawable) ?: return null

        val output = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val split = PhotoLayout.split(canvasWidth.toFloat(), leftBitmap.width.toFloat() / leftBitmap.height, rightBitmap.width.toFloat() / rightBitmap.height)
        composedSplit = split / canvasWidth
        val leftRect = RectF(0f, 0f, split, canvasHeight.toFloat())
        val rightRect = RectF(split, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())

        drawFitCenter(canvas, leftBitmap, leftRect, true)
        drawFitCenter(canvas, rightBitmap, rightRect, false)

        return output
    }

    private fun drawableToBitmap(drawable: android.graphics.drawable.Drawable): Bitmap? {
        if (drawable is android.graphics.drawable.BitmapDrawable) {
            return drawable.bitmap
        }

        val width = drawable.intrinsicWidth
        val height = drawable.intrinsicHeight
        if (width <= 0 || height <= 0) {
            return null
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun drawFitCenter(canvas: Canvas, bitmap: Bitmap, dst: RectF, alignRight: Boolean) {
        val srcWidth = bitmap.width.toFloat()
        val srcHeight = bitmap.height.toFloat()
        if (srcWidth <= 0f || srcHeight <= 0f) {
            return
        }

        val scale = FrameFit.scale(srcWidth, srcHeight, dst.width(), dst.height())
        val scaledWidth = srcWidth * scale
        val scaledHeight = srcHeight * scale
        val left = if (scaledWidth >= dst.width()) dst.left + (dst.width() - scaledWidth) / 2f else if (alignRight) dst.right - scaledWidth else dst.left
        val top = dst.top + (dst.height() - scaledHeight) / 2f
        val fitted = RectF(left, top, left + scaledWidth, top + scaledHeight)

        canvas.save()
        canvas.clipRect(dst)
        canvas.drawBitmap(bitmap, null, fitted, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    private fun displayFallbackImageWithTransition(fallbackResId: Int, intervalMs: Long) {
        val nextView = inactiveImageView()
        val previousView = activeImageView()
        val fadeDuration = transitionDurationMs(intervalMs)

        incomingAssets = emptySet()
        incomingSplit = null
        nextView.dividerSplit = null
        nextView.setImageResource(fallbackResId)
        nextView.alpha = 0f
        runTransition(previousView, nextView, fadeDuration, intervalMs)
    }

    private fun runTransition(
        previousView: ImageView,
        nextView: ImageView,
        transitionDurationMs: Long,
        intervalMs: Long
    ) {
        transitioning = true
        nextView.animate().cancel()
        previousView.animate().cancel()

        // Preserve the visible outgoing transform; only reset the hidden incoming view.
        resetTransitionState(nextView, 0f)
        val motion = PhotoMotion.choose(slideshowRandom, pendingMotion)
        pendingMotion = motion
        nextView.pivotX = nextView.width * (if (motion.kind == PhotoMotion.Kind.PAN) 0.5f else motion.x)
        nextView.pivotY = nextView.height * (if (motion.kind == PhotoMotion.Kind.PAN) 0.5f else motion.y)
        nextView.scaleX = motion.start
        nextView.scaleY = motion.start
        val travel = motion.travel(nextView.width.toFloat(), nextView.height.toFloat())
        nextView.translationX = travel.startX
        nextView.translationY = travel.startY
        val mode = transitionModeForSlide()
        if (photoDeck.alpha == 0f || displayHandoff.holding) {
            // The decoded incoming photograph is ready underneath the still before we reveal it.
            nextView.drawable?.let { frameBackground.show(PictureFrameBackground.create(it),0L) }
            previousView.alpha = 0f
            nextView.alpha = 1f
            photoDeck.alpha = 1f
            displayHandoff.reveal(mode,transitionDurationMs,paused && !manualAdvance) { finishTransition(intervalMs) }
            return
        }
        nextView.drawable?.let { frameBackground.show(PictureFrameBackground.create(it), transitionDurationMs) }

        when (mode) {
            SlideshowTransitionMode.CROSSFADE -> {
                nextView.animate()
                    .alpha(1f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.SLIDE_LEFT -> {
                val screenWidth = resources.displayMetrics.widthPixels.toFloat()
                nextView.translationX = travel.startX + (-screenWidth * 0.25f)

                nextView.animate()
                    .alpha(1f)
                    .translationX(travel.startX)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .translationX(previousView.translationX + screenWidth * 0.25f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.SLIDE_RIGHT -> {
                val screenWidth = resources.displayMetrics.widthPixels.toFloat()
                nextView.translationX = travel.startX + (screenWidth * 0.25f)

                nextView.animate()
                    .alpha(1f)
                    .translationX(travel.startX)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .translationX(previousView.translationX + -screenWidth * 0.25f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.SLIDE_UP -> {
                val screenHeight = resources.displayMetrics.heightPixels.toFloat()
                nextView.translationY = travel.startY + (screenHeight * 0.25f)

                nextView.animate()
                    .alpha(1f)
                    .translationY(travel.startY)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .translationY(previousView.translationY + -screenHeight * 0.25f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.SLIDE_DOWN -> {
                val screenHeight = resources.displayMetrics.heightPixels.toFloat()
                nextView.translationY = travel.startY + (-screenHeight * 0.25f)

                nextView.animate()
                    .alpha(1f)
                    .translationY(travel.startY)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .translationY(previousView.translationY + screenHeight * 0.25f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.CENTER_EXPAND -> {
                nextView.scaleX = motion.start * 0.82f
                nextView.scaleY = motion.start * 0.82f

                nextView.animate()
                    .alpha(1f)
                    .scaleX(motion.start)
                    .scaleY(motion.start)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .scaleX(1.08f)
                    .scaleY(1.08f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.PUSH_LEFT -> {
                val screenWidth = resources.displayMetrics.widthPixels.toFloat()
                nextView.translationX = travel.startX + (screenWidth * 0.40f)
                nextView.alpha = 1f

                nextView.animate()
                    .translationX(travel.startX)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .translationX(previousView.translationX + -screenWidth * 0.40f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.PUSH_RIGHT -> {
                val screenWidth = resources.displayMetrics.widthPixels.toFloat()
                nextView.translationX = travel.startX + (-screenWidth * 0.40f)
                nextView.alpha = 1f

                nextView.animate()
                    .translationX(travel.startX)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .translationX(previousView.translationX + screenWidth * 0.40f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }

            SlideshowTransitionMode.ZOOM_FADE -> {
                nextView.scaleX = motion.start * 1.12f
                nextView.scaleY = motion.start * 1.12f

                nextView.animate()
                    .alpha(1f)
                    .scaleX(motion.start)
                    .scaleY(motion.start)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .start()

                previousView.animate()
                    .alpha(0f)
                    .scaleX(0.92f)
                    .scaleY(0.92f)
                    .setDuration(transitionDurationMs)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { finishTransition(intervalMs) }
                    .start()
            }
        }
    }

    private fun resetTransitionState(view: ImageView, alpha: Float) {
        view.alpha = alpha
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.pivotX = view.width / 2f
        view.pivotY = view.height / 2f
    }

    private fun finishTransition(intervalMs: Long) {
        showingPrimaryImage = !showingPrimaryImage
        visibleAssets = incomingAssets
        visibleSplit = incomingSplit
        incomingSplit = null
        incomingAssets = emptySet()
        inactiveImageView().dividerSplit = null
        inactiveImageView().setImageDrawable(null)
        resetTransitionState(inactiveImageView(), 0f)
        transitioning = false
        rememberDisplay()
        if (paused) {
            activeImageView().animate().withEndAction(null).cancel()
            frameBackground.pauseMotion()
            if (!manualAdvance) handler.post { if (paused && !transitioning && !manualAdvance) cancelFrame() }
        } else startPhotoMotionOnView(activeImageView(), (intervalMs - transitionDurationMs(intervalMs)).coerceAtLeast(1000L))
        if (manualAdvance && visibleAssets.isEmpty()) manualAdvance = false

    }

    private fun startPhotoMotionOnView(targetView: ImageView, durationMs: Long) {
        targetView.animate().cancel()

        val motion = pendingMotion ?: return
        val travel = motion.travel(targetView.width.toFloat(), targetView.height.toFloat())
        Log.d(TAG, "Photo motion=${motion.kind} direction=${motion.direction} scale=${motion.start}->${motion.end} start=(${travel.startX},${travel.startY}) end=(${travel.endX},${travel.endY}) durationMs=$durationMs")
        targetView.animate()
            .scaleX(motion.end)
            .scaleY(motion.end)
            .translationX(travel.endX)
            .translationY(travel.endY)
            .setDuration(durationMs.coerceAtLeast(1000L))
            .setInterpolator(LinearInterpolator())
            .start()
    }

    private fun resetSmart() {
        smartLoading?.cancel()
        smartEnriching?.cancel()
        smartLoading = null
        smartEnriching = null
        smartRotation = null
        smartFallback = false
        smartRetryAt = 0L
        smartGeneration++
        smartLoadedGeneration = -1
        smartNextCheck = 0L
    }

    private fun loadSmart(config: DiscoveryConfig, offline: Boolean): SmartRotation? {
        val key = config.shuffleScope() ?: return null
        val ids = orderedIds
        val now = SystemClock.elapsedRealtime()
        if (!offline && now >= smartNextCheck && smartEnriching?.isActive != true) {
            smartNextCheck = now + 300_000L
            smartEnriching = serviceScope?.launch {
                try {
                    if (SmartEnrichment().refresh(applicationContext, config, ids) && ids === orderedIds) smartGeneration++
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { PlaybackDiagnostics.error(key, "Smart metadata refresh failed; retained previous data") }
            }
        }
        if (smartLoadedGeneration == smartGeneration) return smartRotation
        if (now < smartRetryAt || smartLoading?.isActive == true) return null
        val generation = smartGeneration
        smartLoading = serviceScope?.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    SmartPlaybackWriter.flush()
                    SmartStore(applicationContext).use { it.load(key, ids).rotation }
                }
                if (ids === orderedIds && generation==smartGeneration) {
                    smartRotation = loaded
                    smartLoadedGeneration = generation
                    smartFallback = false
                    if (activeImageView().drawable == null && !manualAdvance) scheduleNextFrame(0)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                smartFallback = offline
                smartRetryAt = SystemClock.elapsedRealtime()+30_000L
                smartLoadedGeneration = -1
                smartRotation = null
                PlaybackDiagnostics.error(key, "Smart history unavailable; retaining visible photo and retrying history")
            }
        }
        return null
    }

    private fun recordSmart(config: DiscoveryConfig, smart: SmartRotation, choice: SmartChoice, settings: SmartSettings,
        offline: Boolean, primary: String? = null, manual: Boolean = false) {
        val key = config.shuffleScope() ?: return
        val display = smart.displayed(choice, offline, primary)
        SmartPlaybackWriter.record(applicationContext, key, choice, display, settings.similarity)
        PlaybackDiagnostics.update(key) { it.copy(offline = offline) }
        runCatching {
            val companion = primary != null
            val mode = when {
                offline -> PresentationMode.OFFLINE
                companion -> PresentationMode.AUTOMATIC
                manual -> PresentationMode.MANUAL_NEXT
                else -> PresentationMode.AUTOMATIC
            }
            MediaDiagnostics.recordRecent(applicationContext, RecentMediaEntry(
                at = System.currentTimeMillis(), kind = MediaKind.PHOTO, assetId = choice.photo.id,
                scope = key, mode = mode, counted = true, companion = companion, companionOf = primary,
                cycle = display.cycle, photoRepeat = MediaClassification.smartPhoto(display, companion)))
        }
    }

    private fun shuffleRotation(config: DiscoveryConfig): ShuffleRotation? {
        rotation?.let { return it }
        val key = config.shuffleScope() ?: return null
        if (rotationLoad?.isActive == true) return null
        val db = rotationDatabase ?: ShuffleDatabase(applicationContext).also { rotationDatabase = it }
        val ids = orderedIds
        rotationLoad = serviceScope?.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val saved = ShuffleDatabase(applicationContext).use { it.progress(key).read() }
                    ShuffleRotation(db.progress(key), saved = saved).apply { reconcile(ids) }
                }
                if (ids !== orderedIds) loaded.reconcile(orderedIds)
                rotation = loaded
                if (activeImageView().drawable == null) scheduleNextFrame(0)
            } catch (e: CancellationException) {
                throw e
            } catch (_: android.database.SQLException) {
                PlaybackDiagnostics.error(key, "Unable to load shuffle progress")
            }
        }
        return null
    }

    private fun nextFixedAsset(): String? {
        val id = orderedIds.getOrNull(fixedNextIndex) ?: return null
        fixedNextIndex = (fixedNextIndex + 1) % orderedIds.size
        return id
    }

    private fun dp(value: Int): Int {
        val density = resources.displayMetrics.density
        return (value * density).toInt()
    }

    private fun decodeScaledBitmap(resId: Int): Bitmap {

        val options = BitmapFactory.Options()

        options.inJustDecodeBounds = true

        BitmapFactory.decodeResource(
            resources,
            resId,
            options
        )

        val reqWidth = 1280
        val reqHeight = 720

        options.inSampleSize =
            calculateInSampleSize(
                options,
                reqWidth,
                reqHeight
            )

        options.inJustDecodeBounds = false

        options.inPreferredConfig =
            Bitmap.Config.RGB_565

        return BitmapFactory.decodeResource(
            resources,
            resId,
            options
        )
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {

        val height = options.outHeight
        val width = options.outWidth

        var inSampleSize = 1

        if (height > reqHeight ||
            width > reqWidth
        ) {

            val halfHeight = height / 2
            val halfWidth = width / 2

            while (
                (halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {

                inSampleSize *= 2
            }
        }

        return inSampleSize
    }
}
