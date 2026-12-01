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
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import coil.imageLoader
import coil.request.Disposable
import coil.request.ImageRequest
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
import kotlin.random.Random

class MyDreamService : DreamService() {

    private companion object {
        const val TAG = "MyDreamService"
    }

    private lateinit var primaryImageView: SlideImageView
    private lateinit var secondaryImageView: SlideImageView
    private lateinit var fallbackBanner: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var serviceScope: CoroutineScope? = null
    private val discovery = DiscoveryRefresh()
    private var refreshJob: Job? = null
    private var nextRefreshAt = 0L
    private var failureStreak = 0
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
    private var urlsById = emptyMap<String, String>()
    private var orderedIds = emptyList<String>()
    private var fixedNextIndex = 0
    private var frameGeneration = 0L
    private var primaryLoadingSince: Long? = null
    private var primaryRequest: Disposable? = null
    private var companionRequest: Disposable? = null
    private val prefetched = linkedMapOf<String, Drawable>()
    private var prefetchRequest: Disposable? = null
    private var prefetchAsset: String? = null
    private var prefetchGeneration = 0L
    private val prefetchFailures = mutableMapOf<String, Long>()
    private var lastTransitionMode: SlideshowTransitionMode? = null
    private val slideshowRandom = Random(System.currentTimeMillis())
    @Volatile
    private var fallbackReason: String = "Loading Immich photos..."
    private var showingPrimaryImage = true

    private val immichRepository = ImmichRepository()

    private val slideshowRunnable = object : Runnable {

        override fun run() {
            val intervalMs = intervalSecondsForSlide()

            try {
                Log.d(TAG, "Frame tick: idx=$currentImageIndex remoteCount=${discovery.urls.size} intervalMs=$intervalMs")
                val config = ImmichSettingsStore.discoveryConfig(this@MyDreamService)
                maybeRefreshRemotePhotos(config)
                val loadingSince = primaryLoadingSince
                if (loadingSince != null && SystemClock.elapsedRealtime() - loadingSince < 30_000L) return
                cancelFrame()

                val activeRemoteImages = discovery.urls

                if (activeRemoteImages.isNotEmpty()) {
                    if (activeImageView().drawable != null) fallbackBanner.visibility = View.GONE
                    val shuffle = if (config.shuffle) shuffleRotation(config) else null
                    val asset = if (shuffle != null) shuffle.nextPrimary() else nextFixedAsset()
                    val apiKey = config.auth?.apiKey.orEmpty()
                    if (asset != null) displayRemoteImageWithTransition(
                        asset = asset,
                        shuffle = shuffle,
                        apiKey = apiKey,
                        intervalMs = intervalMs
                    ) else showRemoteStatus("Waiting for an eligible photograph...")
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
                scheduleNextFrame(intervalMs)
            }
        }
    }

    private fun scheduleNextFrame(delayMs: Long) {
        handler.removeCallbacks(slideshowRunnable)
        if (serviceScope != null) handler.postDelayed(slideshowRunnable, delayMs)
    }

    override fun onAttachedToWindow() {

        super.onAttachedToWindow()
        Log.d(TAG, "onAttachedToWindow")

        isInteractive = false
        isFullscreen = true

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

        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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

    private fun stopDiscovery() {
        handler.removeCallbacks(slideshowRunnable)
        ImmichSettingsStore.discoveryPreferences(this).unregisterOnSharedPreferenceChangeListener(sourceListener)
        serviceScope?.cancel()
        serviceScope = null
        refreshJob = null
        clearPrefetch()
        cancelFrame()
        rotation = null
        rotationDatabase?.close()
        rotationDatabase = null
    }

    private fun maybeRefreshRemotePhotos(config: DiscoveryConfig) {
        val scope = serviceScope ?: return
        if (discovery.updateConfig(config)) {
            refreshJob?.cancel()
            clearPrefetch()
            cancelFrame()
            rotation = null
            urlsById = emptyMap()
            orderedIds = emptyList()
            fixedNextIndex = 0
            for (view in listOf(primaryImageView, secondaryImageView)) {
                view.animate().withEndAction(null).cancel()
                view.setImageDrawable(null)
            }
            showingPrimaryImage = true
            resetTransitionState(primaryImageView, 1f)
            resetTransitionState(secondaryImageView, 0f)
            showRemoteStatus("Loading Immich photos...")
            failureStreak = 0
            nextRefreshAt = 0L
            fallbackReason = "Loading Immich photos..."
        }
        if (config.auth == null || !config.hasSelection()) {
            fallbackReason = if (config.auth == null) "Immich is not configured in app setup."
                else "No Immich albums selected in app setup."
            return
        }
        if (SystemClock.elapsedRealtime() < nextRefreshAt) return
        val ticket = discovery.begin(config, System.currentTimeMillis()) ?: return
        val started = SystemClock.elapsedRealtime()
        Log.i(DISCOVERY_TAG, "event=refresh_start startMs=${ticket.startedAt} albums=${config.albums.size} active=${discovery.urls.size}")
        refreshJob = scope.launch {
            try {
                if (discovery.lastSuccess == null && discovery.urls.isEmpty()) {
                    val cached = try { immichRepository.cached(this@MyDreamService, config) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    if (cached != null && config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) {
                        discovery.restore(ticket, cached.second, cached.third)
                        orderedIds = cached.first
                        urlsById = cached.first.zip(cached.second).toMap()
                        rotation?.reconcile(orderedIds)
                        fallbackReason = if (cached.first.isEmpty()) "No eligible photographs." else ""
                        fillPrefetch(config)
                        val age = System.currentTimeMillis() - cached.third
                        val interval = config.refreshMinutes * 60_000L
                        Log.i(DISCOVERY_TAG, "event=inventory_restored eligible=${cached.first.size} ageMs=$age")
                        if (age >= 0 && age < interval) {
                            nextRefreshAt = SystemClock.elapsedRealtime() + interval - age
                            Log.i(DISCOVERY_TAG, "event=refresh_skipped reason=fresh_cache eligible=${cached.first.size}")
                            return@launch
                        }
                    }
                }
                val (result, urls) = immichRepository.discoverSelectedAlbums(config, shufflePreview = false, context = this@MyDreamService)
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) return@launch
                val completedAt = System.currentTimeMillis()
                if (!discovery.success(ticket, urls, completedAt)) return@launch
                if (orderedIds != result.ids || urlsById != result.ids.zip(urls).toMap()) {
                    clearPrefetch()
                    val nextFixed = orderedIds.getOrNull(fixedNextIndex)
                    orderedIds = result.ids
                    urlsById = orderedIds.zip(urls).toMap()
                    fixedNextIndex = orderedIds.indexOf(nextFixed).coerceAtLeast(0)
                    rotation?.reconcile(orderedIds)
                }
                if (urls.isNotEmpty() && currentImageIndex >= urls.size) currentImageIndex = 0
                fallbackReason = if (urls.isEmpty()) "Immich returned no playable images from selected source." else ""
                failureStreak = 0
                nextRefreshAt = SystemClock.elapsedRealtime() + config.refreshMinutes * 60_000L
                logRefresh(ticket, started, completedAt, "success", "retained=false ${result.summary()}")
                fillPrefetch(config)
            } catch (e: CancellationException) {
                logRefresh(ticket, started, System.currentTimeMillis(), "cancelled", "")
                throw e
            } catch (e: Exception) {
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MyDreamService))) return@launch
                val reason = (e as? DiscoveryFailure)?.reason ?: "unexpected_discovery_error"
                if (!discovery.fail(ticket, reason)) return@launch
                fallbackReason = "Immich discovery failed ($reason)."
                failureStreak = (failureStreak + 1).coerceAtMost(5)
                nextRefreshAt = SystemClock.elapsedRealtime() + (30_000L shl (failureStreak - 1)).coerceAtMost(300_000L)
                logRefresh(ticket, started, System.currentTimeMillis(), "failure",
                    "retained=${discovery.lastSuccess != null} reason=${discovery.lastFailure}")
            } finally {
                discovery.cancel(ticket)
            }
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
        var afterDraw: (() -> Unit)? = null

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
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
            setBackgroundColor(Color.BLACK)
            alpha = 1f
        }
    }

    private fun activeImageView(): ImageView {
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
        apiKey: String,
        intervalMs: Long
    ) {
        val nextView = inactiveImageView()
        val previousView = activeImageView()
        val fadeDuration = transitionDurationMs(intervalMs)

        nextView.animate().cancel()
        nextView.alpha = 0f

        // Keep the active photograph visible until the replacement is decoded.
        nextView.setImageDrawable(null)
        primaryLoadingSince = SystemClock.elapsedRealtime()
        val frame = frameGeneration
        primaryRequest = loadPrepared(asset, apiKey, nextView, onSuccess = { primaryDrawable ->
                if (frame == frameGeneration) primaryLoadingSince = null
                if (frame == frameGeneration && asset in urlsById) {
                    nextView.setImageDrawable(primaryDrawable)
                    fallbackBanner.visibility = View.GONE
                    runTransition(previousView, nextView, fadeDuration, intervalMs)
                    // Give a slow successful load a full display interval.
                    scheduleNextFrame(intervalMs)
                    whenVisible(nextView, frame) {
                        shuffle?.displayed(asset)
                        shuffle?.let { Log.d(TAG, it.diagnostics()) }
                        Log.d(TAG, "event=displayed primary=$asset")
                        if (shouldUseSideBySide(primaryDrawable)) {
                            val companion = if (shuffle != null) shuffle.nextCompanion()
                                else orderedIds.getOrNull(fixedNextIndex)?.takeIf { it != asset }
                            if (companion != null) {
                                loadCompanionIntoView(asset, companion, apiKey, primaryDrawable, nextView, frame, shuffle)
                                fillPrefetch(ImmichSettingsStore.discoveryConfig(this))
                            }
                        }
                    }
                }
            }, onError = {
                if (frame == frameGeneration) {
                    primaryLoadingSince = null
                    fallbackReason = "Image load failed. Retrying..."
                    if (previousView.drawable == null) showRemoteStatus(fallbackReason)
                    Log.w(TAG, "event=image_load_failed asset=$asset")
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
        apiKey: String,
        primaryDrawable: Drawable,
        targetView: SlideImageView,
        frame: Long,
        shuffle: ShuffleRotation?
    ) {
        val url = urlsById[companion] ?: return
        companionRequest = loadPrepared(companion, apiKey, targetView, onSuccess = { drawable ->
                if (frame == frameGeneration && primary in urlsById && companion in urlsById) {
                    val combined = composeSideBySideBitmap(primaryDrawable, drawable)
                    if (combined != null) {
                        targetView.setImageBitmap(combined)
                        whenVisible(targetView, frame) {
                            if (shuffle != null) {
                                shuffle.displayed(primary, companion)
                                Log.d(TAG, shuffle.diagnostics())
                            }
                            else if (orderedIds.getOrNull(fixedNextIndex) == companion) nextFixedAsset()
                            Log.d(TAG, "event=displayed primary=$primary companion=$companion")
                        }
                    }
                }
            }, onError = { Log.w(TAG, "event=companion_load_failed asset=$companion") })
    }

    private fun clearPrefetch() {
        prefetchGeneration++
        prefetchRequest?.dispose()
        prefetchRequest = null
        prefetchAsset = null
        prefetched.clear()
        prefetchFailures.clear()
    }

    private fun fillPrefetch(config: DiscoveryConfig) {
        if (serviceScope == null || config.auth == null || orderedIds.isEmpty()) return
        if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this))) return
        val candidates = if (config.shuffle) shuffleRotation(config)?.upcoming(3).orEmpty()
            else (0 until minOf(3, orderedIds.size)).map { orderedIds[(fixedNextIndex + it) % orderedIds.size] }
        prefetched.keys.retainAll(candidates.toSet())
        if (prefetchAsset != null || prefetched.size >= 3) return
        val now = SystemClock.elapsedRealtime()
        prefetchFailures.entries.removeAll { now - it.value >= 30_000L }
        val asset = candidates.firstOrNull { it !in prefetched && it !in prefetchFailures } ?: return
        val url = urlsById[asset] ?: return
        val generation = prefetchGeneration
        prefetchAsset = asset
        val started = SystemClock.elapsedRealtime()
        prefetchRequest = loadSlide(url, primaryImageView) {
            addHeader("x-api-key", config.auth.apiKey)
            target(onSuccess = { drawable ->
                if (generation == prefetchGeneration && prefetchAsset == asset) {
                    prefetchAsset = null
                    prefetchRequest = null
                    prefetched[asset] = drawable
                    Log.d(TAG, "event=prefetch_ready asset=$asset buffered=${prefetched.size} durationMs=${SystemClock.elapsedRealtime() - started}")
                    handler.post { if (generation == prefetchGeneration) fillPrefetch(config) }
                }
            }, onError = {
                if (generation == prefetchGeneration && prefetchAsset == asset) {
                    prefetchAsset = null
                    prefetchRequest = null
                    prefetchFailures[asset] = SystemClock.elapsedRealtime()
                    Log.w(TAG, "event=prefetch_failed asset=$asset")
                    handler.post { if (generation == prefetchGeneration) fillPrefetch(config) }
                }
            })
        }
    }

    private fun loadPrepared(asset: String, apiKey: String, view: ImageView,
        onSuccess: (Drawable) -> Unit, onError: () -> Unit): Disposable? {
        val ready = prefetched.remove(asset)
        if (ready != null) {
            val frame = frameGeneration
            Log.d(TAG, "event=prefetch_hit asset=$asset buffered=${prefetched.size}")
            handler.post { if (frame == frameGeneration) onSuccess(ready) }
            return null
        }
        if (prefetchAsset == asset) {
            prefetchGeneration++
            prefetchRequest?.dispose()
            prefetchRequest = null
            prefetchAsset = null
        }
        Log.d(TAG, "event=prefetch_miss asset=$asset")
        return loadSlide(urlsById.getValue(asset), view) {
            if (apiKey.isNotBlank()) addHeader("x-api-key", apiKey)
            target(onSuccess = onSuccess, onError = { onError() })
        }
    }

    private fun loadSlide(url: String, view: ImageView, configure: ImageRequest.Builder.() -> Unit): Disposable {
        val metrics = resources.displayMetrics
        val request = ImageRequest.Builder(this)
            .data(url)
            .allowHardware(false) // Side-by-side composition uses a software Canvas.
            .size(view.width.takeIf { it > 0 } ?: metrics.widthPixels,
                view.height.takeIf { it > 0 } ?: metrics.heightPixels)
            .apply(configure)
            .build()
        return imageLoader.enqueue(request)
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
        primaryRequest?.dispose()
        companionRequest?.dispose()
        primaryRequest = null
        companionRequest = null
        if (::primaryImageView.isInitialized) primaryImageView.afterDraw = null
        if (::secondaryImageView.isInitialized) secondaryImageView.afterDraw = null
    }

    private fun composeSideBySideBitmap(
        leftDrawable: android.graphics.drawable.Drawable,
        rightDrawable: android.graphics.drawable.Drawable
    ): Bitmap? {
        val canvasWidth = resources.displayMetrics.widthPixels
        val canvasHeight = resources.displayMetrics.heightPixels
        if (canvasWidth <= 0 || canvasHeight <= 0) {
            return null
        }

        val leftBitmap = drawableToBitmap(leftDrawable) ?: return null
        val rightBitmap = drawableToBitmap(rightDrawable) ?: return null

        val output = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)

        val split = PhotoLayout.split(canvasWidth.toFloat(), leftBitmap.width.toFloat() / leftBitmap.height, rightBitmap.width.toFloat() / rightBitmap.height)
        val leftRect = RectF(0f, 0f, split, canvasHeight.toFloat())
        val rightRect = RectF(split, 0f, canvasWidth.toFloat(), canvasHeight.toFloat())

        drawFitCenter(canvas, leftBitmap, leftRect)
        drawFitCenter(canvas, rightBitmap, rightRect)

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

    private fun drawFitCenter(canvas: Canvas, bitmap: Bitmap, dst: RectF) {
        val srcWidth = bitmap.width.toFloat()
        val srcHeight = bitmap.height.toFloat()
        if (srcWidth <= 0f || srcHeight <= 0f) {
            return
        }

        val scale = PhotoLayout.fitScale(srcWidth, srcHeight, dst.width(), dst.height())
        val scaledWidth = srcWidth * scale
        val scaledHeight = srcHeight * scale
        val left = dst.left + (dst.width() - scaledWidth) / 2f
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
        nextView.animate().cancel()
        previousView.animate().cancel()

        // Preserve the visible outgoing transform; only reset the hidden incoming view.
        resetTransitionState(nextView, 0f)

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
                nextView.translationX = -screenWidth * 0.25f

                nextView.animate()
                    .alpha(1f)
                    .translationX(0f)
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
                nextView.translationX = screenWidth * 0.25f

                nextView.animate()
                    .alpha(1f)
                    .translationX(0f)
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
                nextView.translationY = screenHeight * 0.25f

                nextView.animate()
                    .alpha(1f)
                    .translationY(0f)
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
                nextView.translationY = -screenHeight * 0.25f

                nextView.animate()
                    .alpha(1f)
                    .translationY(0f)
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
                nextView.scaleX = 0.82f
                nextView.scaleY = 0.82f

                nextView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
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
                nextView.translationX = screenWidth * 0.40f
                nextView.alpha = 1f

                nextView.animate()
                    .translationX(0f)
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
                nextView.translationX = -screenWidth * 0.40f
                nextView.alpha = 1f

                nextView.animate()
                    .translationX(0f)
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
                nextView.scaleX = 1.12f
                nextView.scaleY = 1.12f

                nextView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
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
    }

    private fun finishTransition(intervalMs: Long) {
        showingPrimaryImage = !showingPrimaryImage
        inactiveImageView().alpha = 0f
        resetTransitionState(inactiveImageView(), 0f)
        startPhotoMotionOnView(activeImageView(), intervalMs)
    }

    private fun startPhotoMotionOnView(targetView: ImageView, durationMs: Long) {
        targetView.animate().cancel()

        val targetScale = 0.94f + (Random.nextFloat() * 0.02f)
        val maxTranslationX = targetView.width * (1f - targetScale) / 2f
        val maxTranslationY = targetView.height * (1f - targetScale) / 2f
        val targetTranslationX = (Random.nextFloat() * 2f - 1f) * maxTranslationX
        val targetTranslationY = (Random.nextFloat() * 2f - 1f) * maxTranslationY

        targetView.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .translationX(targetTranslationX)
            .translationY(targetTranslationY)
            .setDuration(durationMs.coerceAtLeast(1000L))
            .setInterpolator(LinearInterpolator())
            .start()
    }

    private fun shuffleRotation(config: DiscoveryConfig): ShuffleRotation? {
        rotation?.let { return it }
        val key = config.shuffleScope() ?: return null
        val db = rotationDatabase ?: ShuffleDatabase(applicationContext).also { rotationDatabase = it }
        return ShuffleRotation(db.progress(key)).also {
            it.reconcile(orderedIds)
            rotation = it
        }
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
