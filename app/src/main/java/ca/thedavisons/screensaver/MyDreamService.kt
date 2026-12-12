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
import android.widget.Toast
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
    private var pendingMotion: PhotoMotion? = null
    private data class RememberedDisplay(val image: Bitmap, val background: Bitmap?, val assets: List<String>, val split: Float?)
    private val history = DisplayHistory<RememberedDisplay>()
    private var interactiveController: InteractiveController? = null
    private var musicSession: SpotifyMusicSession? = null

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
            if(event.action==KeyEvent.ACTION_DOWN) musicSession?.userVolume()
            return super.dispatchKeyEvent(event)
        }
        val controller = interactiveController
        val navigation = event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        if (isInteractive && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                backClosesMusic = musicSession?.isOpen == true
                backClosesPanel = controller?.isOpen == true
            }
            if (event.action == KeyEvent.ACTION_UP) {
                if (!event.isCanceled) {
                    if (backClosesMusic) musicSession?.key(event.keyCode)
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
                else if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && controller.isOpen.not() && music != null) music.open()
                else controller.key(event.keyCode)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun freezePlayback() {
        if (paused || activeImageView().drawable == null && !transitioning) return
        paused = true
        interactiveOverlay?.paused(true)
        handler.removeCallbacks(slideshowRunnable)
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
        if (!isInteractive || !history.atLatest) return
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
        cancelFrame()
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
        val parent = view.parent as? View ?: return
        if (rect.intersect(parent.paddingLeft.toFloat(), parent.paddingTop.toFloat(), (parent.width-parent.paddingRight).toFloat(), (parent.height-parent.paddingBottom).toFloat())) overlay.highlight(rect)
        else overlay.highlight(null)
    }

    private fun previousDisplay() {
        if (transitioning || manualAdvance) { Toast.makeText(this, "Wait for the next photo", Toast.LENGTH_SHORT).show(); return }
        freezePlayback()
        history.back()?.let(::showRemembered) ?: Toast.makeText(this, "No earlier photo in history", Toast.LENGTH_SHORT).show()
    }

    private fun nextDisplay() {
        if (transitioning || manualAdvance) { Toast.makeText(this, "Wait for the next photo", Toast.LENGTH_SHORT).show(); return }
        history.forward()?.let { showRemembered(it); return }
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
        if (ImmichSettingsStore.isDiscoverySourceKey(key) && serviceScope != null) {
            maybeRefreshRemotePhotos(ImmichSettingsStore.discoveryConfig(this))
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

                val activeRemoteImages = discovery.urls

                if (activeRemoteImages.isNotEmpty()) {
                    if (activeImageView().drawable != null) fallbackBanner.visibility = View.GONE
                    val offline = localPlayback()
                    val smart = if (config.smart) loadSmart(config, offline) else null
                    if (config.smart && smart == null && !smartFallback) return
                    val settings = if (smart == null) null else RotationControls.read(this@MyDreamService)
                    val local = if (offline) cachedAssets else null
                    val blocked = visibleAssets + incomingAssets
                    val choice = if (settings == null) null else smart?.choose(settings, blocked, local)
                        ?: smart?.choose(settings, emptySet(), local)
                    val shuffle = if (config.shuffle && !config.smart) shuffleRotation(config) else null
                    if (config.shuffle && !config.smart && shuffle == null) return
                    val asset = if (smart != null) choice?.photo?.id
                        else if (offline) offlineAsset(shuffle, true, blocked)
                        else if (shuffle != null) shuffle.nextPrimary() else orderedIds.getOrNull(fixedNextIndex)
                    if (asset != null) displayRemoteImageWithTransition(
                        asset = asset,
                        shuffle = shuffle,
                        config = config,
                        offline = offline,
                        intervalMs = intervalMs,
                        smart = smart, smartChoice = choice, smartSettings = settings
                    ) else if (activeImageView().drawable == null) {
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
        if (serviceScope != null && !paused) handler.postDelayed(slideshowRunnable, delayMs)
    }

    override fun onAttachedToWindow() {

        super.onAttachedToWindow()
        Log.d(TAG, "onAttachedToWindow")

        isInteractive = InteractiveSettings.enabled(this)
        isFullscreen = true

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

        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            val rim = dp(24)
            setPadding(rim, rim, rim, rim)
            clipToPadding = true
            foreground = PictureFrameRim(rim)
            addView(frameBackground, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(
                primaryImageView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                secondaryImageView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                fallbackBanner,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP
                )
            )
        }

        setContentView(container)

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
                    val ready = !transitioning && !manualAdvance && activeImageView().drawable != null
                    if (!ready) Toast.makeText(this, "Wait for the current photograph", Toast.LENGTH_SHORT).show()
                    ready
                }, highlight = ::highlightPhoto)
        }
        musicSession = SpotifyMusicSession(this, container, { addAccount ->
            // Launch while the dream is visible, then finish so it cannot cover Settings.
            try {
                startActivity(android.content.Intent(this,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("settings_category",7).putExtra("spotify_add_account",addAccount))
                finish()
            } catch (_:Exception) { Toast.makeText(this,"Open ScreenSaver settings from TV Home.",Toast.LENGTH_LONG).show() }
        }) { interactiveController?.isOpen == true }
        musicSession?.begin()
        ImmichSettingsStore.discoveryPreferences(this).registerOnSharedPreferenceChangeListener(sourceListener)
        Log.i(DISCOVERY_TAG, "event=startup appVersion=${BuildConfig.VERSION_NAME} buildCode=${BuildConfig.VERSION_CODE} fallbackCount=${fallbackImages.size}")
        nextRefreshAt = 0L
        slideshowRunnable.run()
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
        musicSession?.end()
        musicSession = null
        super.onDestroy()
    }

    private fun stopDiscovery() {
        musicSession?.end()
        musicSession = null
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
                        if (smart != null && smartChoice != null && smartSettings != null)
                            recordSmart(config, smart, smartChoice, smartSettings, offline)
                        else recordDisplayed(asset, shuffle, config, offline)
                        if ((!paused || manualAdvance) && shouldUseSideBySide(primaryDrawable)) {
                            val paired = if (smart != null && smartSettings != null)
                                smart.choose(smartSettings, setOf(asset), if (offline) cachedAssets else null, asset)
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
                            if (smart != null && smartChoice != null && smartSettings != null)
                                recordSmart(config, smart, smartChoice, smartSettings, offline, primary)
                            else if (!offline && shuffle != null) shuffle.displayed(primary, companion)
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
        offline: Boolean, primary: String? = null) {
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
            listOfNotNull(smartRotation?.choose(settings, visibleAssets + incomingAssets)?.photo?.id)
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
        nextView.drawable?.let { frameBackground.show(PictureFrameBackground.create(it), transitionDurationMs) }

        when (transitionModeForSlide()) {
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
        if (smartLoading?.isActive == true) return null
        val generation = smartGeneration
        smartLoading = serviceScope?.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    SmartPlaybackWriter.flush()
                    SmartStore(applicationContext).use { it.load(key, ids).rotation }
                }
                if (ids === orderedIds) {
                    smartRotation = loaded
                    smartLoadedGeneration = generation
                    smartFallback = false
                    if (activeImageView().drawable == null && !manualAdvance) scheduleNextFrame(0)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                smartFallback = true
                smartLoadedGeneration = generation
                smartRotation = null
                PlaybackDiagnostics.error(key, "Smart history unavailable; playing fixed order")
            }
        }
        return null
    }

    private fun recordSmart(config: DiscoveryConfig, smart: SmartRotation, choice: SmartChoice, settings: SmartSettings,
        offline: Boolean, primary: String? = null) {
        val key = config.shuffleScope() ?: return
        val display = smart.displayed(choice, offline, primary)
        SmartPlaybackWriter.record(applicationContext, key, choice, display, settings.similarity)
        PlaybackDiagnostics.update(key) { it.copy(offline = offline) }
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
