package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class HealthComponent(val key: String, val label: String, val icon: String,
                                   val impact: String, val action: String) {
    TV("tv","TV app","▣","The TV runs the slideshow and its independent music controls.",
        "Check the TV network and ScreenSaver settings."),
    VPN("vpn","VPN route","◇","VPN-based preparation depends on this route. Photos and Spotify have independent checks.",
        "Check the configured VPN on the TV and the preparation endpoint."),
    HOST("host","Pi / host","▤","Without a current host snapshot, storage and host services have no new measurement.",
        "Check the ScreenSaver collector timer and its read-only snapshot mount."),
    IMMICH("tv_immich","Immich","▧","The TV and preparation server request Immich independently. New media may be affected if their own links fail.",
        "Check the affected API endpoint and its scoped access."),
    PREP("prep","Video Prep","▷","Prepared segments may be delayed or unavailable. Compatible direct videos, photos and music have independent paths.",
        "Use Test Connection in Video playback and review the service readiness."),
    SPOTIFY("spotify","Spotify","♫","Music authorization, player observations and track controls are independent of photo and video playback.",
        "Check Background Music for the selected account, playlist and device."),
    STORAGE("storage_mount","NAS storage","▰","Mount identity covers the collector context. Missing read evidence does not establish an Immich outage.",
        "Check the effective mount first. If configured, verify the selected sample is readable from the collector.")
}

private data class DiagramLink(val reading: String, val x: FloatArray)

private val diagramLinks = listOf(
    DiagramLink("spotify",floatArrayOf(.67f,.095f,.70f,.095f,.70f,.113f,.73f,.113f)),
    DiagramLink("vpn",floatArrayOf(.30f,.17f,.30f,.24f,.21f,.24f,.21f,.28f)),
    DiagramLink("tv_immich",floatArrayOf(.22f,.095f,.018f,.095f,.018f,.633f,.04f,.633f)),
    DiagramLink("prep",floatArrayOf(.21f,.46f,.21f,.51f,.67f,.51f,.67f,.55f)),
    DiagramLink("host",floatArrayOf(.83f,.46f,.83f,.55f)),
    DiagramLink("upstream",floatArrayOf(.59f,.633f,.39f,.633f)),
    DiagramLink("storage_mount",floatArrayOf(.96f,.37f,.982f,.37f,.982f,.884f,.77f,.884f))
)

private fun HealthState.marker() = when (this) {
    HealthState.HEALTHY -> "✓"
    HealthState.DEGRADED, HealthState.STALE -> "▲"
    HealthState.OFFLINE -> "✕"
    else -> "○"
}

private class InteractiveHealthMap(context: Context, private val state: (String) -> HealthState,
                                    private val useHttps: () -> Boolean) : ViewGroup(context) {
    private val bounds = listOf(
        floatArrayOf(.22f,.02f,.67f,.17f), floatArrayOf(.04f,.28f,.39f,.46f),
        floatArrayOf(.59f,.28f,.96f,.46f), floatArrayOf(.04f,.55f,.39f,.72f),
        floatArrayOf(.59f,.55f,.96f,.72f), floatArrayOf(.73f,.025f,.99f,.20f),
        floatArrayOf(.24f,.80f,.77f,.97f)
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    init { setWillNotDraw(false); clipChildren=false }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        for (i in bounds.indices) {
            val b = bounds[i]
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(((b[2]-b[0])*w).toInt(),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(((b[3]-b[1])*h).toInt(),MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w,h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (i in bounds.indices) {
            val b = bounds[i]
            getChildAt(i).layout((b[0]*width).toInt(),(b[1]*height).toInt(),
                (b[0]*width).toInt()+getChildAt(i).measuredWidth,(b[1]*height).toInt()+getChildAt(i).measuredHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val links = if (useHttps()) diagramLinks.filterNot { it.reading == "prep" } +
            DiagramLink("prep",floatArrayOf(.57f,.17f,.57f,.49f,.67f,.49f,.67f,.55f)) else diagramLinks
        for ((reading,points) in links) {
            val status = state(reading)
            paint.color = status.tint
            paint.strokeWidth = 2f * resources.displayMetrics.density
            paint.pathEffect = if (status in setOf(HealthState.UNKNOWN,HealthState.NOT_MONITORED,HealthState.UNCONFIGURED))
                android.graphics.DashPathEffect(floatArrayOf(7f,5f),0f) else null
            var longest = 0f
            var middleX = 0f
            var middleY = 0f
            for (j in 0 until points.size-2 step 2) {
                val x1=points[j]*width; val y1=points[j+1]*height
                val x2=points[j+2]*width; val y2=points[j+3]*height
                canvas.drawLine(x1,y1,x2,y2,paint)
                val length=kotlin.math.abs(x1-x2)+kotlin.math.abs(y1-y2)
                if (length>longest) { longest=length; middleX=(x1+x2)/2; middleY=(y1+y2)/2 }
            }
            paint.pathEffect = null
            val density=resources.displayMetrics.density
            paint.color=0xff151e2e.toInt()
            canvas.drawCircle(middleX,middleY,6f*density,paint)
            paint.color=status.tint
            paint.textSize=10f*density
            paint.textAlign=Paint.Align.CENTER
            canvas.drawText(status.marker(),middleX,middleY-(paint.ascent()+paint.descent())/2,paint)
        }
        paint.pathEffect = null
    }
}

internal fun createSystemHealth(
    context: Context, shell: TvSettingsShell, page: LinearLayout, guide: LinearLayout, scope: CoroutineScope
): () -> Unit {
    val histories = healthInventory.mapValues { HealthHistory() }
    fun clock() = System.currentTimeMillis()
    fun observe(id: String, reading: HealthReading) { histories.getValue(id).update(reading,clock()) }
    fun state(id: String) = histories.getValue(id).state(clock())
    fun format(time: Long?) = time?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "—"
    val density = context.resources.displayMetrics.density
    fun dp(n: Int) = (n*density+.5f).toInt()
    fun shape(fill: Int, outline: Int = 0xff35435b.toInt(), stroke: Int = 1) = GradientDrawable().apply {
        setColor(fill); cornerRadius=dp(9).toFloat(); setStroke(dp(stroke),outline)
    }
    fun action(parent: LinearLayout, label: String, run: () -> Unit) = Button(context).apply {
        id=View.generateViewId()
        text=label
        setOnClickListener { run() }
        parent.addView(this)
        shell.style(this)
    }
    fun markFocus(normal: Int = 0xff151e2e.toInt()) = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused),shape(0xff253d5b.toInt(),0xff97c7ff.toInt(),2))
        addState(intArrayOf(),shape(normal))
    }
    val bar = LinearLayout(context).apply {
        orientation=LinearLayout.HORIZONTAL
        gravity=Gravity.CENTER_VERTICAL
        page.addView(this)
    }
    val stamp = shell.note(bar,"No health check yet.").apply {
        layoutParams=LinearLayout.LayoutParams(0,-2,1f)
    }
    val section = LinearLayout(context).apply {
        orientation=LinearLayout.HORIZONTAL
        page.addView(this,LinearLayout.LayoutParams(-1,dp(293)))
    }
    val mapPanel = LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        background=shape(0xff151e2e.toInt())
        setPadding(dp(8),dp(7),dp(8),dp(5))
        section.addView(this,LinearLayout.LayoutParams(0,-1,1.14f).apply { marginEnd=dp(8) })
    }
    val map = InteractiveHealthMap(context,::state) { VideoPrepConfig.read(context)?.endpoint?.isHttps == true }
    mapPanel.addView(map,LinearLayout.LayoutParams(-1,0,1f))
    shell.note(mapPanel,"✓ Healthy  ▲ Degraded / stale  ✕ Offline  ○ Unverified").apply {
        tag="tv-label"
        textSize=11.5f
        setPadding(dp(4),0,0,0)
    }
    val detailPanel = LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        background=shape(0xff151e2e.toInt())
        setPadding(dp(10),dp(3),dp(10),dp(4))
        section.addView(this,LinearLayout.LayoutParams(0,-1,1f))
    }
    val title = TextView(context).apply {
        tag="tv-label"
        textSize=19f; setTypeface(null,Typeface.BOLD); setTextColor(0xffedf3ff.toInt())
        setPadding(dp(2),dp(4),0,dp(2))
        detailPanel.addView(this)
    }
    val detailScroll = ScrollView(context).apply {
        isFocusable=false; isFillViewport=false
        detailPanel.addView(this,LinearLayout.LayoutParams(-1,0,1f))
    }
    val details = LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; detailScroll.addView(this) }
    val buttons = linkedMapOf<HealthComponent,Button>()
    var selection: HealthComponent? = null
    var displayed: HealthComponent? = null
    var rotationMode=false
    var displayedRotation=false
    var rotationLoading=false
    var rotationPhotoFields: Map<String,String> = emptyMap()
    var rotationSavedVideoFields: Map<String,String> = emptyMap()
    var rotationDataScope: String? = null
    var rotationVideoDataScope: String? = null
    var rotationJob: Job? = null
    lateinit var rotationButton: Button
    var job: Job? = null
    var checked: Long? = null
    var canceled = false
    lateinit var refresh: Button
    lateinit var cancel: Button
    fun connectionFields(id: String) = state(id).label + " · " + histories.getValue(id).reading.detail

    fun fields(node: HealthComponent): Map<String,String> = buildMap {
        val history = histories.getValue(node.key)
        val reading = history.reading
        put("Status", "${state(node.key).marker()}  ${state(node.key).label}")
        put("Reason",reading.detail)
        when (node) {
            HealthComponent.TV -> healthAddresses(context,false)?.let { put("Observed LAN addresses",it) }
            HealthComponent.VPN -> {
                wireGuardVersion(context)?.let { put("Installed WireGuard",it) }
                healthAddresses(context,true)?.let { put("Observed local tunnel",it) }
                VideoPrepConfig.read(context)?.endpoint?.takeUnless { it.isHttps }?.let { put("Configured VPN destination",it.host) }
                put("Verification","Active configured VPN and bound socket when preparation succeeds.")
            }
            HealthComponent.HOST -> {
                putAll(reading.fields)
                putIfAbsent("Configured LAN address","Not configured in the collector")
                put("Supporting services","Host observations")
                put("Docker",connectionFields("docker"))
                put("Nginx / proxy",connectionFields("nginx"))
            }
            HealthComponent.IMMICH -> {
                configuredImmichEndpoint(context)?.let { put("Configured endpoint",it.toString()) }
                val source=ImmichSettingsStore.discoveryConfig(context)
                put("Selected collection",source.source.label + if (source.source.name == "ALBUMS") " · ${source.albums.size} selected" else "")
                put("TV → Immich",connectionFields("tv_immich"))
                put("Video Prep → Immich",connectionFields("upstream"))
                val scope=videoScopeFor(source,VideoSettings.read(context))
                val rotation=scope?.let { videoScopeIdentity(it) }?.let { identity ->
                    VideoRotationDiagnostics.latest?.takeIf { it.scopeIdentity == identity }
                }
                if (rotation != null) putAll(rotation.detail(clock()))
                else put("Video rotation",if (scope == null) "Video rotation is not configured for this source."
                    else "Unknown · no video inventory from this scope in the current process.")
                put("Supporting services","Authorized observations")
                for ((key,label) in listOf("immich_server" to "Server container","immich_machine_learning" to "Machine learning",
                    "immich_redis" to "Redis","immich_postgres" to "PostgreSQL")) put(label,connectionFields(key))
            }
            HealthComponent.PREP -> {
                VideoPrepConfig.read(context)?.endpoint?.let { put("Configured endpoint",it.toString()) }
                putAll(reading.fields)
                put("Prep → Immich",connectionFields("upstream"))
            }
            HealthComponent.SPOTIFY -> {
                put("Active account",SpotifyAudio.savedAccount(context)?.name ?: "Not configured")
                put("Selected playlist",SpotifyAudio.selected(context)?.name ?: "Not selected")
                put("Configured player",if (SpotifyAudio.connected(context)) SpotifyAudio.deviceName(context) else "Not configured")
                put("Authorization / renewal",if (SpotifyAudio.connected(context)) SpotifyAudio.renewalStatus(context) else "Not configured")
                val evidence = SpotifyAudio.healthEvidence(context)
                put("Playback observation",evidence[SpotifySignal.PLAYBACK]?.detail(clock()) ?: "No current player measurement")
                put("Track controls",evidence[SpotifySignal.CONTROLS]?.detail(clock()) ?: "No track control observed")
            }
            HealthComponent.STORAGE -> {
                putAll(reading.fields)
                put("Media readability",connectionFields("media_read"))
            }
        }
        put("Impact",node.impact)
        put("Next action",node.action)
        put("Last check",format(history.lastChecked))
        put("Last success",format(history.lastSuccess))
        reading.observedAt?.let { put("Observed at",format(it)) }
        history.lastError?.takeIf { it!=reading.detail }?.let { put("Recent issue",it) }
    }

    fun presentDetails() {
        val chosen = selection
        val same=displayed==chosen && displayedRotation==rotationMode
        val scroll = if (same) detailScroll.scrollY else 0
        val old=details.indexOfChild(details.findFocus())
        displayed=chosen
        displayedRotation=rotationMode
        title.text = if(rotationMode) "↻ Media rotation" else chosen?.let { "${it.icon}  ${it.label}" } ?: "Component details"
        details.removeAllViews()
        if (chosen == null && !rotationMode) {
            shell.note(details,"Select a component on the diagram to inspect its checks and configuration.")
            return
        }
        val rows=if(rotationMode) {
            val config=ImmichSettingsStore.discoveryConfig(context)
            val videoScope=videoScopeFor(config,VideoSettings.read(context))
            val live=videoScope?.let { videoScopeIdentity(it) }?.let { key ->
                VideoRotationDiagnostics.latest?.takeIf { it.scopeIdentity==key }
            }
            linkedMapOf<String,String>().apply {
                put("Photo rotation",config.source.label)
                if(rotationDataScope==config.shuffleScope() && rotationPhotoFields.isNotEmpty()) putAll(rotationPhotoFields)
                else put("Photo progress",if(rotationLoading) "Reading saved history…" else "Unknown · refresh to read history")
                put("Video rotation",videoScope?.let { if(it.peopleOnly) "People" else "Selected video source" } ?: "Disabled")
                if(live!=null) putAll(live.detail(clock()))
                else {
                    put("Video progress","Unknown · no current verified inventory in this process")
                    if(videoScope!=null && rotationVideoDataScope==videoScopeIdentity(videoScope)) putAll(rotationSavedVideoFields)
                }
                put("How to interpret","Only successfully presented assets consume cycle progress. Manual replay is separate. An unavailable video is deferred and photos continue. Counts begin at R5; previous history is retained.")
            }
        } else fields(requireNotNull(chosen))
        rows.forEach { (name,value) ->
            val row = LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                id=View.generateViewId()
                isFocusable=true
                background=markFocus()
                setPadding(dp(4),dp(3),dp(4),dp(3))
                details.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(2) })
            }
            TextView(context).apply {
                tag="tv-label"
                text=name; textSize=13f; setTextColor(0xffa9b7cd.toInt())
                row.addView(this,LinearLayout.LayoutParams(0,-2,.39f))
            }
            TextView(context).apply {
                tag="tv-label"
                text=value; textSize=13.5f; setTextColor(when {
                    name=="Status" && chosen!=null -> state(chosen.key).tint
                    rotationMode && (name.startsWith("Photo rotation · cycle") || name=="Rotation progress" || name=="Successfully played") -> 0xff75d9a4.toInt()
                    rotationMode && name=="Deferred / skipped" -> 0xfff4c76a.toInt()
                    rotationMode && name=="Failed" && value!="0" -> 0xfff58b8b.toInt()
                    else -> 0xffedf3ff.toInt()
                })
                row.addView(this,LinearLayout.LayoutParams(0,-2,.61f))
            }
            if(rotationMode && (name.startsWith("Photo rotation · cycle") || name=="Rotation progress")) {
                val parts=value.split(" of ").mapNotNull { it.toIntOrNull() }
                if(parts.size==2 && parts[1]>0) android.widget.ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
                    max=parts[1]; progress=parts[0].coerceIn(0,max)
                    contentDescription="$name: $value"
                    details.addView(this,LinearLayout.LayoutParams(-1,dp(12)))
                }
            }
        }
        if(rotationMode) {
            details.getChildAt(0)?.let { rotationButton.nextFocusDownId=it.id }
        }
        if (same && old >= 0) details.getChildAt(old)?.requestFocus()
        detailScroll.post { detailScroll.scrollTo(0,scroll) }
    }

    fun refreshRotationData() {
        if(rotationJob?.isActive==true) return
        val config=ImmichSettingsStore.discoveryConfig(context)
        val source=config.shuffleScope()
        val videoScope=videoScopeFor(config,VideoSettings.read(context))
        rotationLoading=true
        rotationJob=scope.launch {
            try {
                val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    SmartPlaybackWriter.flush()
                    val inventory=ca.thedavisons.screensaver.immich.InventoryDatabase(context).use { it.read(config) }
                    val photo=if(config.smart && source!=null && inventory!=null) SmartStore(context).use { store ->
                        store.cycleDetails(source,inventory.ids.toHashSet()) + ("Photo inventory last confirmed" to format(inventory.savedAt))
                    } else if(config.shuffle && source!=null && inventory!=null) ShuffleDatabase(context).use { store ->
                        val progress=store.progress(source).read()
                        PhotoCycleProgress(inventory.ids.size,inventory.ids.count { it in progress.used },progress.cycle).detail() +
                            ("Photo inventory last confirmed" to format(inventory.savedAt))
                    } else mapOf("Photo progress" to "Unknown · fixed order or inventory unavailable")
                    val videos=videoScope?.let { current -> VideoSpanStore(context).let { store ->
                        store.activate(current); store.opportunityCounts().detail(store.opportunityPending())
                    } }.orEmpty()
                    photo to videos
                }
                if(ImmichSettingsStore.discoveryConfig(context).shuffleScope()==source &&
                    videoScopeFor(ImmichSettingsStore.discoveryConfig(context),VideoSettings.read(context))==videoScope) {
                    rotationDataScope=source; rotationVideoDataScope=videoScope?.let(::videoScopeIdentity)
                    rotationPhotoFields=result.first; rotationSavedVideoFields=result.second
                }
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) {
                rotationDataScope=source; rotationPhotoFields=mapOf("Photo progress" to "Unknown · history could not be read")
                rotationSavedVideoFields=emptyMap(); rotationVideoDataScope=null
            } finally { rotationLoading=false; if(rotationMode) presentDetails() }
        }
    }

    fun redraw() {
        val active = job != null
        refresh.text = if (active) "↻ Checking…" else "↻ Refresh"
        if (!active && cancel.hasFocus()) refresh.requestFocus()
        cancel.isEnabled = active
        stamp.text = when {
            active -> "Checking independent links…"
            canceled -> "Refresh canceled · Last complete ${format(checked)}"
            checked != null -> "Last refresh ${format(checked)}"
            else -> "No health check yet."
        }
        val gaps = HealthComponent.entries.count { state(it.key) in setOf(HealthState.OFFLINE,HealthState.DEGRADED) }
        stamp.contentDescription = stamp.text.toString() + if (gaps > 0) " · ${gaps} components need attention" else ""
        buttons.forEach { (node,button) ->
            val status=state(node.key)
            val label="${node.icon} ${node.label}\n${status.marker()} ${status.label}"
            val coloured=android.text.SpannableString(label)
            coloured.setSpan(android.text.style.ForegroundColorSpan(status.tint),label.indexOf('\n')+1,label.length,0)
            coloured.setSpan(android.text.style.RelativeSizeSpan(.86f),label.indexOf('\n')+1,label.length,0)
            button.text=coloured
            button.contentDescription="${node.label}, ${status.label}"
            button.isSelected=!rotationMode && selection==node
            button.background=android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused),shape(0xff253d5b.toInt(),0xffe6f1ff.toInt(),3))
                addState(intArrayOf(android.R.attr.state_selected),shape(0xff253d5b.toInt(),0xff60a5fa.toInt(),2))
                addState(intArrayOf(),shape(0xff192639.toInt(),status.tint))
            }
        }
        map.invalidate()
        presentDetails()
    }

    refresh=action(bar,"↻ Refresh") {
        if (job == null) {
            canceled=false
            if(rotationMode) refreshRotationData()
            job=scope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    val auth=ImmichSettingsStore.discoveryConfig(context).auth
                    val prep=VideoPrepConfig.read(context)
                    observe("tv",tvHealth())
                    coroutineScope {
                        launch { observe("tv_immich",immichHealth(context)); redraw() }
                        launch { observe("spotify",spotifyHealth(context)); redraw() }
                        launch {
                            val readings = if (prep == null) preparationReadings(false,false,null,null)
                            else try { preparationReadings(true,prep.endpoint.isHttps,VideoPrepClient(context,prep).status(auth?.apiKey),null) }
                            catch (_: TimeoutCancellationException) { preparationReadings(true,prep.endpoint.isHttps,null,"timeout") }
                            catch (error: CancellationException) { throw error }
                            catch (error: VideoPrepException) { preparationReadings(true,prep.endpoint.isHttps,null,error.reason) }
                            catch (_: Exception) { preparationReadings(true,prep.endpoint.isHttps,null,"service_unavailable") }
                            readings.forEach { (id,reading) -> observe(id,reading) }
                            redraw()
                        }
                    }
                    checked=clock()
                } finally { job=null; redraw() }
            }
            redraw()
            job?.start()
        }
    }
    cancel=action(bar,"Cancel") { canceled=true; job?.cancel(); refresh.requestFocus() }
    action(bar,"Visual guide") { shell.select(10,true) }
    rotationButton=action(bar,"↻ Media rotation") {
        selection=null; rotationMode=true; redraw(); refreshRotationData()
    }
    // The header precedes the map in forward focus order.
    for (node in HealthComponent.entries) {
        val button=Button(context).apply {
            id=View.generateViewId()
            shell.style(this)
            tag="tv-custom-style"
            gravity=Gravity.CENTER
            textSize=12.5f
            includeFontPadding=false
            minimumHeight=0
            minHeight=0
            setPadding(dp(2),0,dp(2),0)
            maxLines=3
            setOnClickListener { rotationMode=false; selection=node; redraw() }
            setOnKeyListener { _,key,event ->
                val rightEdge=node in setOf(HealthComponent.HOST,HealthComponent.PREP,HealthComponent.SPOTIFY)
                key == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && event.action == android.view.KeyEvent.ACTION_DOWN &&
                    rightEdge && selection==node && details.getChildAt(0)?.requestFocus() == true
            }
        }
        map.addView(button)
        buttons[node]=button
    }
    fun button(node: HealthComponent) = buttons.getValue(node)
    HealthComponent.entries.forEach {
        val b=button(it)
        val directions = when (it) {
            HealthComponent.TV -> listOf(null,HealthComponent.VPN,null,HealthComponent.SPOTIFY)
            HealthComponent.VPN -> listOf(HealthComponent.TV,HealthComponent.IMMICH,null,HealthComponent.HOST)
            HealthComponent.HOST -> listOf(HealthComponent.SPOTIFY,HealthComponent.PREP,HealthComponent.VPN,null)
            HealthComponent.IMMICH -> listOf(HealthComponent.VPN,HealthComponent.STORAGE,null,HealthComponent.PREP)
            HealthComponent.PREP -> listOf(HealthComponent.HOST,HealthComponent.STORAGE,HealthComponent.IMMICH,null)
            HealthComponent.SPOTIFY -> listOf(null,HealthComponent.HOST,HealthComponent.TV,null)
            HealthComponent.STORAGE -> listOf(HealthComponent.IMMICH,null,null,null)
        }
        b.nextFocusUpId=directions[0]?.let { n -> button(n).id } ?: refresh.id
        directions[1]?.let { n -> b.nextFocusDownId=button(n).id }
        directions[2]?.let { n -> b.nextFocusLeftId=button(n).id }
        directions[3]?.let { n -> b.nextFocusRightId=button(n).id }
    }
    refresh.nextFocusDownId=button(HealthComponent.TV).id
    shell.onPageBack(9) { focused ->
        if (focused?.parent === details) {
            if(rotationMode) rotationButton.requestFocus() else selection?.let { button(it).requestFocus() }
            true
        } else false
    }
    action(guide,"‹  Back to system overview") { shell.select(9,true) }
    fun chapter(title: String, flow: String, description: String) {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (14 * resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
            isFocusable = true
            fun shape(focused: Boolean) = GradientDrawable().apply {
                setColor(0xff1f354b.toInt())
                cornerRadius = pad.toFloat()
                if (focused) setStroke((3 * resources.displayMetrics.density).toInt(),0xff97c7ff.toInt())
            }
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused),shape(true))
                addState(intArrayOf(),shape(false))
            }
            guide.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = pad })
        }
        shell.heading(card,title)
        shell.note(card,flow).apply { setTextColor(0xff83d8dc.toInt()); textSize = 20f }
        shell.note(card,description).textSize = 17f
    }
    chapter("▣  How the system fits together","TV  →  VPN or HTTPS  →  Preparation  →  Immich  →  Storage",
        "The TV can reach its Immich photo endpoint independently. Compatible videos may play directly. Spotify has its own internet connection.")
    chapter("▧  Photographs and video","Choose scoped media  →  Prepare  →  Fade and display",
        "The TV downloads photographs and applies the frame and motion. The preparation service can normalize a short muted segment and supply a still for the Gaussian background. Short videos can end naturally, slow down or be skipped.")
    chapter("⛨  Startup and secure access","TV wakes  →  Network reconnects  →  ScreenSaver starts at idle",
        "Use verified HTTPS or your trusted VPN. ScreenSaver checks and binds the VPN route, but cannot identify its provider independently. Each installation has its own endpoint and key.")
    chapter("◇  Troubleshooting","Refresh health  →  Select the affected component  →  Check its next action",
        "A failed preparation check leaves storage health unknown. Photos or music can continue if their paths are available. A prepared clip may take longer on a slow source.")
    chapter("▤  Installation inventory","Open System overview  →  Select a component",
        "Configured addresses and observed versions appear where available. The host collector reports resources, mount identity and sample access separately.")
    redraw()
    return { if(rotationMode) refreshRotationData(); redraw() }
}
