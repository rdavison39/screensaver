package ca.thedavisons.screensaver

import android.content.Context
import android.os.SystemClock
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.VideoScope
import ca.thedavisons.screensaver.immich.VideoDiscovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.EditText
import android.text.InputType
import ca.thedavisons.screensaver.immich.ImmichRepository
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal data class VideoSettings(val enabled: Boolean, val source: String, val album: String, val albumName: String,
    val every: Int, val seconds: Int, val clipStart: VideoClipStart, val motion: Boolean, val durationMode: VideoDurationMode,
    val shortClips: VideoShortPolicy, val customFrequency: Boolean,
    val cinematic: Boolean = true, val cinematicMs: Int = CinematicEnding.defaultMs) {
    fun effectiveDuration(photoMillis: Long) = durationMode.effectiveMillis(photoMillis, seconds)
    companion object {
        const val PREFIX = "video_"
        val frequencies = listOf(1,2,5,10,20,50)
        fun read(context: Context): VideoSettings {
            val p = ImmichSettingsStore.discoveryPreferences(context)
            fun str(k: String, d: String) = runCatching { p.getString(PREFIX+k,d) ?: d }.getOrDefault(d)
            fun bool(k: String, d: Boolean) = runCatching { p.getBoolean(PREFIX+k,d) }.getOrDefault(d)
            fun num(k: String, d: Int, allowed: List<Int>) = runCatching { p.getInt(PREFIX+k,d) }.getOrDefault(d).takeIf { it in allowed } ?: d
            return VideoSettings(bool("enabled",false),str("source","same").takeIf { it in listOf("same","people","album","all") } ?: "same",
                str("album",""),str("album_name",""),videoFrequency(runCatching { p.getInt("video_every",10) }.getOrNull()),num("seconds",15,VideoDurationMode.customSeconds),
                VideoClipStart.read(str("clip_start", ""), bool("random",false).takeIf { p.contains("video_random") }),bool("motion",true),
                VideoDurationMode.read(str("duration_mode","match")),
                VideoShortPolicy.read(str("short_handling", ""), num("minimum_seconds", 2, VideoShortPolicy.minimumChoices)), bool("frequency_custom",false),
                bool("cinematic",true),num("cinematic_ms",CinematicEnding.defaultMs,CinematicEnding.durations))
        }
    }
}

internal fun videoScopeFor(config: DiscoveryConfig, settings: VideoSettings): VideoScope? {
    if (!settings.enabled) return null
    val auth=config.auth ?: return null
    val selection=VideoSourcePolicy.resolve(settings.source,settings.album,config.source,config.albums) ?: return null
    return VideoScope(auth,selection.albums,selection.peopleOnly)
}

internal val videoTestRequest = VideoTestRequest

internal object VideoDiagnostics {
    var available: VideoDurationCounts? = null
    var scope = "Not selected"
    var status = "Not started"
    var attempts = 0
    var plays = 0
    var skips = 0
    var surface = "—"
    private val recent = ArrayDeque<String>()
    var testResults = ""
    @Synchronized fun event(stage: String, elapsedMs: Long, reason: String = "") {
        val line = "$stage +${elapsedMs}ms" + if (reason.isBlank()) "" else " $reason"
        if (recent.size >= 16) recent.removeFirst()
        recent.addLast(line)
        android.util.Log.i("ScreenSaverVideo", line)
    }

    @Synchronized fun reset() {
        available = null
        scope = "Not selected"
        status = "Not started"
        attempts = 0
        plays = 0
        skips = 0
        surface = "—"
        recent.clear()
        testResults = ""
    }
    @Synchronized fun report() = "Video playback: $status\nVideo scope: $scope\nEligible videos in source: ${available?.label() ?: "Unavailable"}\nVideo attempts: $attempts; played: $plays; skipped: $skips\nVideo surface: $surface\nRecent video stages: ${recent.joinToString(" | ")}\n$testResults"
}

internal fun videoFrequency(value: Int?) = value?.takeIf { it in 1..100 } ?: 10
internal fun parseVideoFrequency(value: String) = value.trim().toIntOrNull()?.takeIf { it in 1..100 }

internal fun preparationMessage(reason: String): String = when (reason) {
    "segment_changed" -> "The source duration changed. Rotation will try another valid segment on a later attempt."
    "vpn_unavailable" -> "The VPN is unavailable. Reconnect it or use a verified HTTPS endpoint."
    "vpn_unverified", "transport_unverified" -> "This Android version or transport cannot safely bind this HTTP connection. Use HTTPS."
    "vpn_route", "vpn_dns", "route_unavailable" -> "The configured endpoint has no verified route. Check the endpoint and VPN routes."
    "timeout" -> "The connection timed out. Check the network and try again."
    "service_auth" -> "The preparation service rejected the access key."
    "tls_unverified" -> "The HTTPS certificate or hostname could not be verified."
    "service_endpoint", "redirect_rejected" -> "Use the direct preparation service endpoint. The request could not be verified."
    else -> "The preparation service is unavailable. Check system health."
}

internal fun createVideoSettings(context: Context, shell: TvSettingsShell, page: LinearLayout, scope: CoroutineScope, launchTest: () -> Unit): (Boolean) -> Unit {
    val prefs = ImmichSettingsStore.discoveryPreferences(context)
    val controls = mutableListOf<android.view.View>()
    var countJob: Job? = null
    var setupJob: Job? = null
    var loaded: Collection<Long?>? = null
    var shownChoices: LinearLayout? = null
    var update: () -> Unit = {}
    fun saved() = VideoSettings.read(context)
    fun selectedScope() = videoScopeFor(ImmichSettingsStore.discoveryConfig(context), saved())
    fun box(parent: LinearLayout) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        parent.addView(this)
    }
    fun button(parent: LinearLayout, label: String, action: () -> Unit) = Button(context).apply {
        text = label
        setOnClickListener { action() }
        parent.addView(this)
        shell.style(this)
    }
    fun field(parent: LinearLayout, label: String, type: Int) = EditText(context).apply {
        setSingleLine()
        inputType = type
        hint = label
        parent.addView(this)
        shell.style(this)
    }
    fun save(key: String, value: Any) {
        prefs.edit().apply {
            when (value) {
                is Boolean -> putBoolean(VideoSettings.PREFIX + key, value)
                is Int -> putInt(VideoSettings.PREFIX + key, value)
                is String -> putString(VideoSettings.PREFIX + key, value)
            }
        }.apply()
        videoTestRequest.clear()
    }

    val enable = CheckBox(context).apply {
        text = "Include videos in slideshow"
        isChecked = saved().enabled
        page.addView(this)
    }
    val feedback = shell.note(page, "")
    val count = shell.metric(page, "Eligible videos in selected source")
    fun photoMillis() = ImmichSettingsStore.loadSlideshowSettings(context).intervalSeconds * 1000L
    fun showCount() {
        val values = loaded ?: return
        val settings = saved()
        count.text = values.videoDurationCounts(settings.shortClips.threshold(settings.effectiveDuration(photoMillis()))).label()
    }
    fun refreshCount() {
        countJob?.cancel()
        loaded = null
        val requested = selectedScope()
        if (requested == null) {
            count.text = if (saved().enabled) "Select a valid source" else "Video playback off"
            return
        }
        count.text = "Checking…"
        countJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { withTimeout(60_000L) { VideoDiscovery().load(requested) } }
                if (requested == selectedScope()) { loaded = result.durations.values; showCount() }
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                count.text = "Timed out. Refresh to retry."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { count.text = "Unavailable. Refresh to retry." }
        }
    }
    fun hideChoices() {
        shownChoices?.visibility = android.view.View.GONE
        shownChoices = null
    }
    fun <T> choices(label: String, values: List<T>, names: List<String>, read: () -> T, select: (T) -> Unit): Button {
        val parent = box(page)
        lateinit var trigger: Button
        lateinit var panel: LinearLayout
        fun caption() { trigger.text = "$label  •  ${names.getOrElse(values.indexOf(read())) { "Choose" }}" }
        trigger = button(parent, label) {
            val wasOpen = shownChoices === panel
            hideChoices()
            if (!wasOpen) {
                panel.visibility = android.view.View.VISIBLE
                shownChoices = panel
                panel.getChildAt(values.indexOf(read()).coerceAtLeast(0))?.requestFocus()
            }
        }
        panel = box(parent).apply { visibility = android.view.View.GONE }
        values.forEachIndexed { i, value ->
            button(panel, names[i]) {
                select(value)
                caption()
                hideChoices()
                trigger.requestFocus()
                update()
            }
        }
        button(panel, "Cancel") { hideChoices(); trigger.requestFocus() }
        caption()
        controls.add(trigger)
        return trigger
    }

    shell.heading(page,"Video selection")
    choices("Video source",listOf("same","people","album","all"),
        listOf("Match photograph source","Videos containing people","Separate video album","All eligible videos"),
        { saved().source }, { save("source",it); refreshCount() })
    lateinit var album: Button
    val albumOptions = box(page)
    album = button(albumOptions, "Video album") {
        album.isEnabled = false
        feedback.text = "Loading albums…"
        scope.launch {
            try {
                val albums = ImmichRepository().fetchAlbumsDetailed(context).albums.sortedBy { it.albumName.lowercase() }
                feedback.text = if (albums.isEmpty()) "No albums available. Check the Immich connection." else "Choose a video album."
                if (albums.isNotEmpty()) {
                    hideChoices()
                    val list = box(albumOptions)
                    shownChoices = list
                    albums.forEach { item ->
                        button(list, item.albumName) {
                            prefs.edit().putString("video_album", item.id).putString("video_album_name", item.albumName).apply()
                            hideChoices(); album.requestFocus()
                            albumOptions.removeView(list)
                            videoTestRequest.clear(); update(); refreshCount()
                        }
                    }
                    button(list, "Cancel") { hideChoices(); albumOptions.removeView(list); album.requestFocus() }
                    list.getChildAt(0)?.requestFocus()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { feedback.text = "Could not load albums. Check Immich connectivity." }
            finally { update() }
        }
    }
    shell.note(page,"Counts use scoped Immich duration metadata. The player checks pending candidates.")
    controls.add(button(page,"Refresh eligible video count",::refreshCount))

    shell.heading(page,"Video tests")
    val testStatus = shell.note(page,"")
    fun test(mode: VideoTestMode) {
        val requested = selectedScope()
        if (mode == VideoTestMode.CONTINUOUS && requested == null) {
            testStatus.text = "Enable videos and select a valid source to run the continuous test."
        } else if (mode == VideoTestMode.SUITE && VideoPrepConfig.read(context) == null) {
            testStatus.text = "Configure the preparation service below to run the acceptance suite."
        } else {
            videoTestRequest.arm(mode, requested, SystemClock.elapsedRealtime())
            launchTest()
        }
    }
    button(page,"Continuous video test") { test(VideoTestMode.CONTINUOUS) }
    button(page,"Run video acceptance test suite") { test(VideoTestMode.SUITE) }

    shell.heading(page,"Playback and appearance")
    val frequencyStatus = shell.metric(page, "Video frequency")
    val frequencyEditor = box(page)
    val frequency = field(frequencyEditor, "Custom frequency from 1 to 100 photos", InputType.TYPE_CLASS_NUMBER)
    lateinit var custom: Button
    val customEntry = box(frequencyEditor).apply { visibility = android.view.View.GONE }
    frequencyEditor.removeView(frequency)
    customEntry.addView(frequency)
    choices("Frequency preset", VideoSettings.frequencies, VideoSettings.frequencies.map { "Every $it photos" },
        { saved().every.takeUnless { saved().customFrequency } ?: 0 }, {
            prefs.edit().putInt("video_every",it).putBoolean("video_frequency_custom",false).apply()
            customEntry.visibility = android.view.View.GONE
        })
    custom = button(page,"Custom frequency") {
        customEntry.visibility = android.view.View.VISIBLE
        frequency.setText(saved().every.toString())
        frequency.requestFocus()
    }
    page.removeView(frequencyEditor)
    page.addView(frequencyEditor)
    controls.add(custom)
    val frequencyNote = shell.note(customEntry, "Counts individual photographs. A pair counts as two.")
    button(customEntry,"Save frequency") {
        val value = parseVideoFrequency(frequency.text.toString())
        if (value == null) frequencyNote.text = "Enter a whole number from 1 to 100."
        else {
            prefs.edit().putInt("video_every",value).putBoolean("video_frequency_custom",true).apply()
            customEntry.visibility = android.view.View.GONE
            custom.requestFocus(); update()
        }
    }
    button(customEntry,"Cancel") { customEntry.visibility = android.view.View.GONE; custom.requestFocus() }
    choices("Video playback duration", VideoDurationMode.entries, listOf("Match photograph duration","Custom video duration"),
        { saved().durationMode }, { save("duration_mode",it.setting) })
    val customDuration = choices("Custom video duration", VideoDurationMode.customSeconds,
        VideoDurationMode.customSeconds.map { "$it seconds" }, { saved().seconds }, { save("seconds",it) })
    val duration = shell.metric(page,"Effective video duration")
    shell.heading(page,"Cinematic video ending")
    choices("Cinematic ending",listOf(true,false),listOf("On","Off"),{saved().cinematic},{save("cinematic",it)})
    val endingDuration = choices("Slow-motion duration",CinematicEnding.durations,
        CinematicEnding.durations.map { "${it / 1000.0} seconds" }, {saved().cinematicMs},{save("cinematic_ms",it)})
    val endingPreview = shell.metric(page,"Playback timing")
    val timingBar = android.widget.ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=1000; progress=0; contentDescription="Cinematic ending timing preview"
        page.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
    val timingStatus = shell.note(page,"Preview only · no video is played")
    var previewAnimator: android.animation.ValueAnimator? = null
    fun stopTimingPreview() {
        previewAnimator?.cancel(); previewAnimator=null; timingBar.progress=0
        timingStatus.text="Preview only · no video is played"
    }
    val previewButton=button(page,"Play timing preview") {
        stopTimingPreview()
        val settings=saved()
        val total=settings.effectiveDuration(photoMillis()).coerceAtLeast(1L)
        val ramp=CinematicEnding.duration(settings.cinematic,settings.cinematicMs,total)
        previewAnimator=android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            this.duration=total; interpolator=android.view.animation.LinearInterpolator()
            addUpdateListener { animation ->
                val fraction=animation.animatedValue as Float
                val elapsed=(fraction*total).toLong()
                timingBar.progress=(fraction*1000).toInt()
                timingStatus.text=if(fraction>=1f) "Transition to next photograph" else
                    "${elapsed/100/10.0}s · ${(CinematicEnding.speed(1f,elapsed,total,ramp)*100).toInt()}% speed"
            }
            start()
        }
    }
    val stopPreviewButton=button(page,"Stop timing preview") { stopTimingPreview() }
    controls.add(previewButton); controls.add(stopPreviewButton)
    timingBar.addOnAttachStateChangeListener(object: android.view.View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: android.view.View) = Unit
        override fun onViewDetachedFromWindow(v: android.view.View) { stopTimingPreview() }
    })
    shell.note(page,"Gradually slows to 25% speed before the next photograph. Total screen time is unchanged; short clips may use a shorter ending. Settings save automatically.")
    choices("Short video handling", ShortVideoHandling.entries, ShortVideoHandling.entries.map { it.label },
        { saved().shortClips.handling }, { save("short_handling",it.preference) })
    choices("Minimum original video duration", VideoShortPolicy.minimumChoices,
        listOf("No minimum","1 second","2 seconds","3 seconds","5 seconds","7 seconds"),
        { saved().shortClips.minimumSeconds }, { save("minimum_seconds",it) })
    shell.note(page,"Short-clip intelligent slow motion uses a base speed of 0.5× or faster. The separate cinematic ending can slow to 0.25×. Skip short videos uses the longer of the effective duration and your minimum.")
    choices("Clip start", VideoClipStart.entries, VideoClipStart.entries.map { it.label },
        { saved().clipStart }, { save("clip_start",it.key) })
    choices("Video motion",listOf(true,false),listOf("Match photo motion","Stationary frame"),
        { saved().motion }, { save("motion",it) })
    shell.note(page,"Video is muted. Spotify continues independently.")

    shell.heading(page,"Video preparation service")
    val setupStatus = shell.metric(page,"Saved preparation endpoint")
    val editor = box(page).apply { visibility = android.view.View.GONE }
    lateinit var edit: Button
    val url = field(editor,"Preparation service URL",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    val key = field(editor,"Access key",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    val setupFeedback = shell.note(page,"")
    var editingExisting = false
    fun draft(): VideoPrepConfig? {
        val current = VideoPrepConfig.read(context)
        val entered = key.text.toString().trim()
        val endpoint = VideoPrepConfig.endpoint(url.text.toString()) ?: return null
        val value = if (entered.isEmpty() && current?.endpoint == endpoint) current?.token.orEmpty() else entered
        return VideoPrepConfig.parse(endpoint.toString(), value)
    }
    fun check(saveDraft: Boolean) {
        if (setupJob?.isActive == true) return
        val candidate = if (editor.visibility == android.view.View.VISIBLE) draft() else VideoPrepConfig.read(context)
        if (candidate == null) {
            setupFeedback.text = "Enter a valid endpoint and matching access key. A changed endpoint requires its own key."
            return
        }
        setupFeedback.text = "Checking secure connection and authentication…"
        setupJob = scope.launch {
            try {
                VideoPrepClient(context,candidate).testConnection()
                if (saveDraft) {
                    val committed = withContext(Dispatchers.IO) { VideoPrepConfig.save(context,candidate) }
                    if (!committed) {
                        setupFeedback.text = "Unable to save the pair. Retry before leaving settings."
                        return@launch
                    }
                    videoTestRequest.clear()
                    key.text.clear()
                    editor.visibility = android.view.View.GONE
                    edit.requestFocus(); update()
                }
                setupFeedback.text = if (saveDraft) "Verified and saved." else "Secure transport and service authentication verified."
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                setupFeedback.text = preparationMessage("timeout")
            } catch (e: CancellationException) { throw e }
            catch (e: VideoPrepException) { setupFeedback.text = preparationMessage(e.reason) }
            catch (_: Exception) { setupFeedback.text = preparationMessage("service_unavailable") }
        }
    }
    shell.note(editor,"Saving a different endpoint replaces the saved pair only after authentication. Enter the new matching key.")
    if (BuildConfig.DEBUG) {
        button(editor,"Import private setup") {
            val imported = readPrivateVideoSetup(context)
            if (imported == null) setupFeedback.text = "No fresh private setup file is available. See the installation guide."
            else {
                url.setText(imported.endpoint.toString()); key.setText(imported.token)
                setupFeedback.text = "Private setup staged. Choose Save to verify and commit it."
            }
        }
    }
    button(editor,"Save endpoint and key") { check(true) }
    button(editor,"Cancel") {
        setupJob?.cancel()
        key.text.clear()
        editor.visibility = android.view.View.GONE
        edit.requestFocus()
        setupFeedback.text = "Saved preparation settings retained."
    }
    edit = button(page,"Set up preparation service") {
        val existing = VideoPrepConfig.read(context)
        editingExisting = existing != null
        editor.visibility = android.view.View.VISIBLE
        url.setText(existing?.endpoint?.toString().orEmpty())
        key.text.clear()
        setupFeedback.text = if (editingExisting) "The existing pair stays active until a replacement is verified and saved." else
            "Use HTTPS, or an HTTP endpoint routed through your trusted VPN. ScreenSaver checks the route, not the VPN provider identity."
        url.requestFocus()
    }
    page.removeView(editor)
    page.addView(editor)
    button(page,"Test Connection") { check(false) }

    update = {
        val settings = saved()
        stopTimingPreview()
        controls.forEach { it.isEnabled = enable.isChecked }
        album.isEnabled = enable.isChecked && settings.source == "album"
        album.text = "Video album  •  ${settings.albumName.ifBlank { "Choose album" }}"
        customDuration.isEnabled = enable.isChecked && settings.durationMode == VideoDurationMode.CUSTOM
        frequencyStatus.text = "${if (settings.customFrequency) "Custom" else "Preset"}  •  Every ${settings.every} photos"
        duration.text = "${settings.effectiveDuration(photoMillis()) / 1000L} seconds maximum"
        endingDuration.isEnabled=enable.isChecked && settings.cinematic
        val total=settings.effectiveDuration(photoMillis())
        val slow=CinematicEnding.duration(settings.cinematic,settings.cinematicMs,total)
        endingPreview.text=if(slow>0) "${(total-slow)/1000.0}s normal + ${slow/1000.0}s ending · ${total/1000.0}s total" else "Off · ${total/1000.0}s maximum"
        setupStatus.text = VideoPrepConfig.read(context)?.endpoint?.toString() ?: "Not configured"
        if (VideoPrepConfig.read(context) == null) testStatus.text = "The acceptance suite needs a configured preparation service."
        showCount()
    }
    enable.setOnCheckedChangeListener { _, checked ->
        save("enabled",checked)
        if (!checked) { hideChoices(); customEntry.visibility = android.view.View.GONE }
        update(); refreshCount()
    }
    update()
    return { refresh -> update(); if (refresh) refreshCount() }
}

private fun readPrivateVideoSetup(context: Context): VideoPrepConfig? {
    if (!BuildConfig.DEBUG) return null
    val file = java.io.File(context.noBackupFilesDir, "video-prep-setup.json")
    return try {
        val age = System.currentTimeMillis() - file.lastModified()
        if (!file.isFile || file.canonicalFile != file.absoluteFile || age !in 0L..120_000L || file.length() !in 1L..4096L) null
        else org.json.JSONObject(file.readText()).let { VideoPrepConfig.parse(it.getString("endpoint"), it.getString("token")) }
    } catch (_: Exception) { null }
    finally { file.delete() }
}
