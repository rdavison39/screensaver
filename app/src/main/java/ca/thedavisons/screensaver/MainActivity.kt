package ca.thedavisons.screensaver

import android.content.ContentValues
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import java.io.File
import ca.thedavisons.screensaver.immich.PhotoSource
import android.content.SharedPreferences
import android.text.InputType
import android.util.TypedValue
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import ca.thedavisons.screensaver.immich.ImmichAuthConfig
import ca.thedavisons.screensaver.immich.DISCOVERY_TAG
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.DiscoveryFailure
import ca.thedavisons.screensaver.immich.ImmichAlbum
import ca.thedavisons.screensaver.immich.ImmichRepository
import ca.thedavisons.screensaver.immich.ImmichSettingsStore
import ca.thedavisons.screensaver.immich.SlideshowTransitionMode
import coil.load
import coil.request.CachePolicy
import android.text.method.PasswordTransformationMethod
import android.graphics.Typeface
import coil.dispose
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private var previewJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var exportingDiagnostics = false
    private lateinit var diagnosticsText: TextView
    private lateinit var eligibleCountText: TextView
    private val saveDiagnostics = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val report = File(noBackupFilesDir, DIAGNOSTIC_FILE)
                    val output = contentResolver.openOutputStream(uri) ?: error("Export unavailable")
                    output.use { stream -> report.inputStream().use { it.copyTo(stream) } }
                }.isSuccess
            }
            Toast.makeText(this@MainActivity, if (saved) "Diagnostics exported." else "Unable to export diagnostics.",
                Toast.LENGTH_LONG).show()
        }
    }
    private var previewSource: DiscoveryConfig? = null
    private val previewSourceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (ImmichSettingsStore.isDiscoverySourceKey(key) &&
            previewSource?.sameSource(ImmichSettingsStore.discoveryConfig(this)) == false
        ) {
            previewJob?.cancel()
            previewSource = null
            previewImage.dispose()
            previewImage.setImageDrawable(null)
            previewImage.visibility = View.GONE
            previewStatusText.text = "Preview: source changed"
        }
    }

    private lateinit var statusText: TextView
    private lateinit var playbackSettingsText: TextView
    private lateinit var previewImage: ImageView
    private lateinit var previewStatusText: TextView
    private lateinit var immichStatusText: TextView
    private lateinit var immichServerUrlInput: EditText
    private lateinit var immichApiKeyInput: EditText
    private lateinit var apiKeyVisibilityButton: Button
    private var apiKeyVisible = false
    private val previewLoader = lazy { authenticatedImageLoader(applicationContext) }
    private lateinit var shuffleCheckBox: CheckBox
    private lateinit var immichAlbumListContainer: LinearLayout
    private lateinit var saveImmichSettingsButton: Button

    private val isTvDevice: Boolean by lazy {
        packageManager.hasSystemFeature("android.software.leanback")
    }

    private val immichRepository = ImmichRepository()
    private val immichAlbumCheckboxes = linkedMapOf<String, CheckBox>()
    private val transitionModeCheckboxes = linkedMapOf<SlideshowTransitionMode, CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(createContentView())
        refreshStatus()
        ImmichSettingsStore.discoveryPreferences(this).registerOnSharedPreferenceChangeListener(previewSourceListener)
        Log.i(DISCOVERY_TAG, "event=startup component=setup appVersion=${BuildConfig.VERSION_NAME} buildCode=${BuildConfig.VERSION_CODE}")
    }

    override fun onDestroy() {
        ImmichSettingsStore.discoveryPreferences(this).unregisterOnSharedPreferenceChangeListener(previewSourceListener)
        if (previewLoader.isInitialized()) previewLoader.value.shutdown()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        updateDiagnostics()
        if (isTvDevice) {
            saveImmichSettingsButton.post {
                saveImmichSettingsButton.requestFocus()
            }
        }
    }

    override fun onPause() {
        setApiKeyVisible(false)
        super.onPause()
    }

    private fun setApiKeyVisible(visible: Boolean) {
        apiKeyVisible = visible
        immichApiKeyInput.transformationMethod = if (visible) null else PasswordTransformationMethod.getInstance()
        immichApiKeyInput.setSelection(immichApiKeyInput.length())
        apiKeyVisibilityButton.text = if (visible) "Hide API key" else "Show API key"
    }

    private fun createContentView(): ScrollView {
        val root = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = dp(20)
            setPadding(padding, padding, padding, padding)
        }

        val title = TextView(this).apply {
            text = "${getString(R.string.app_name)} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }

        val immichSectionTitle = TextView(this).apply {
            text = "Immich Setup"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }

        immichStatusText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            text = "Immich: not configured"
        }

        immichServerUrlInput = EditText(this).apply {
            hint = "Immich server URL (e.g. https://192.168.0.50:2283)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
        }

        immichApiKeyInput = EditText(this).apply {
            hint = "Immich API key"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            typeface = Typeface.MONOSPACE
            transformationMethod = PasswordTransformationMethod.getInstance()
            isSaveEnabled = false
            if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        apiKeyVisibilityButton = Button(this).apply {
            text = "Show API key"
            setOnClickListener { setApiKeyVisible(!apiKeyVisible) }
        }

        saveImmichSettingsButton = Button(this).apply {
            text = "Save Immich Settings"
            setOnClickListener { saveImmichSettings() }
        }

        val testImmichConnectionButton = Button(this).apply {
            text = "Test Immich Connection"
            setOnClickListener { testImmichConnection() }
        }

        val loadImmichAlbumsButton = Button(this).apply {
            text = "Load Immich Albums"
            setOnClickListener { loadImmichAlbums() }
        }

        val saveImmichAlbumSelectionButton = Button(this).apply {
            text = "Save Selected Immich Albums"
            setOnClickListener { saveSelectedImmichAlbums() }
        }

        immichAlbumListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }

        shuffleCheckBox = CheckBox(this).apply {
            text = "Shuffle playback order"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }

        statusText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }

        playbackSettingsText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }

        previewStatusText = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            text = "Preview: not loaded"
        }

        previewImage = ImageView(this).apply {
            val previewSize = dp(280)
            layoutParams = LinearLayout.LayoutParams(previewSize, previewSize).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            }
            contentDescription = "Preview image from selected Immich albums"
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }

        val previewButton = Button(this).apply {
            text = "Preview Photo From Selected Source"
            setOnClickListener { previewSelectedImmichSource() }
        }

        val intervalLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            text = "Slideshow interval"
        }

        val intervalButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }

        listOf(2, 3, 5, 10, 15, 30).forEach { seconds ->
            val button = Button(this).apply {
                text = "${seconds}s"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener { setSlideshowIntervalSeconds(seconds) }
            }
            intervalButtons.addView(button)
        }

        val customIntervalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }

        val customIntervalInput = EditText(this).apply {
            hint = "Custom seconds"
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }

        val setCustomIntervalButton = Button(this).apply {
            text = "Set"
            setOnClickListener {
                val customSeconds = customIntervalInput.text?.toString()?.toIntOrNull()
                if (customSeconds == null || customSeconds < 2 || customSeconds > 120) {
                    immichStatusText.text = "Immich: enter a valid interval between 2 and 120 seconds"
                } else {
                    setSlideshowIntervalSeconds(customSeconds)
                }
            }
        }

        customIntervalRow.addView(customIntervalInput)
        customIntervalRow.addView(setCustomIntervalButton)

        val transitionLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            text = "Transitions to use"
        }

        val transitionHint = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            text = "The screensaver randomly uses the checked transitions"
        }

        val transitionButtons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }

        val transitionBulkButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }

        val selectAllTransitionsButton = Button(this).apply {
            text = "Select All"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { selectAllTransitions() }
        }

        val clearAllTransitionsButton = Button(this).apply {
            text = "Clear All"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { clearAllTransitions() }
        }

        transitionBulkButtons.addView(selectAllTransitionsButton)
        transitionBulkButtons.addView(clearAllTransitionsButton)

        val selectedTransitions = ImmichSettingsStore.loadSlideshowSettings(this).enabledTransitions
        SlideshowTransitionMode.values().forEach { mode ->
            val checkbox = CheckBox(this).apply {
                text = mode.displayName
                isChecked = selectedTransitions.contains(mode)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setOnCheckedChangeListener { _, _ ->
                    persistSelectedTransitions(showStatus = true)
                }
            }
            transitionModeCheckboxes[mode] = checkbox
            transitionButtons.addView(checkbox)
        }

        val clearButton = Button(this).apply {
            text = "Clear Immich Setup"
            setOnClickListener {
                ImmichSettingsStore.clearAuthConfig(this@MainActivity)
                ImmichSettingsStore.saveSlideshowSettings(
                    context = this@MainActivity,
                    settings = ImmichSettingsStore.loadSlideshowSettings(this@MainActivity).copy(
                        selectedAlbumIds = emptySet(),
                        enabledTransitions = SlideshowTransitionMode.values().toSet()
                    )
                )
                immichAlbumCheckboxes.values.forEach { it.isChecked = false }
                transitionModeCheckboxes.values.forEach { it.isChecked = true }
                previewStatusText.text = "Preview: not loaded"
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                refreshStatus()
            }
        }

        val spacerTop = TextView(this).apply {
            text = "\n"
        }

        val spacerBottom = TextView(this).apply {
            text = "\n"
        }

        ImmichSettingsStore.loadAuthConfig(this)?.let { config ->
            immichServerUrlInput.setText(normalizeServerUrl(config.serverUrl).orEmpty())
            immichApiKeyInput.setText(config.apiKey)
        }

        content.addView(title)
        content.addView(spacerTop)
        content.addView(immichSectionTitle)
        content.addView(immichStatusText)
        content.addView(immichServerUrlInput)
        content.addView(immichApiKeyInput)
        content.addView(apiKeyVisibilityButton)
        content.addView(saveImmichSettingsButton)
        content.addView(testImmichConnectionButton)
        val sourceButton = Button(this).apply {
            text = "Photo source: ${ImmichSettingsStore.loadSlideshowSettings(this@MainActivity).source.label}"
            setOnClickListener {
                val modes = PhotoSource.values()
                androidx.appcompat.app.AlertDialog.Builder(this@MainActivity).setTitle("Photo source")
                    .setItems(modes.map { it.label }.toTypedArray()) { _, index ->
                        val settings = ImmichSettingsStore.loadSlideshowSettings(this@MainActivity)
                        ImmichSettingsStore.saveSlideshowSettings(this@MainActivity, settings.copy(source = modes[index]))
                        text = "Photo source: ${modes[index].label}"
                        refreshStatus()
                    }.show()
            }
        }
        content.addView(sourceButton)
        eligibleCountText = TextView(this).apply { text = "Eligible photographs: Unknown" }
        content.addView(eligibleCountText)
        content.addView(Button(this).apply {
            text = "Refresh interval: ${ImmichSettingsStore.loadSlideshowSettings(this@MainActivity).refreshMinutes} minutes"
            setOnClickListener {
                val intervals = listOf(5,30,60,120)
                androidx.appcompat.app.AlertDialog.Builder(this@MainActivity).setTitle("Refresh interval")
                    .setItems(intervals.map { "$it minutes" }.toTypedArray()) { _, index ->
                        val settings = ImmichSettingsStore.loadSlideshowSettings(this@MainActivity)
                        ImmichSettingsStore.saveSlideshowSettings(this@MainActivity, settings.copy(refreshMinutes = intervals[index]))
                        text = "Refresh interval: ${intervals[index]} minutes"
                        updateDiagnostics()
                    }.show()
            }
        })
        content.addView(Button(this).apply {
            text = "Refresh photo inventory now"
            setOnClickListener { previewSelectedImmichSource() }
        })
        content.addView(loadImmichAlbumsButton)
        content.addView(saveImmichAlbumSelectionButton)
        content.addView(immichAlbumListContainer)
        content.addView(shuffleCheckBox)
        content.addView(TextView(this).apply { text = "\n" })
        content.addView(statusText)
        content.addView(playbackSettingsText)
        content.addView(previewStatusText)
        content.addView(previewImage)
        content.addView(spacerBottom)
        content.addView(previewButton)
        content.addView(intervalLabel)
        content.addView(intervalButtons)
        content.addView(customIntervalRow)
        content.addView(transitionLabel)
        content.addView(transitionHint)
        content.addView(transitionBulkButtons)
        content.addView(transitionButtons)
        content.addView(clearButton)
        diagnosticsText = TextView(this).apply {
            text = "Eligible photographs: Unknown"
            setPadding(0, dp(16), 0, dp(8))
        }
        content.addView(diagnosticsText)
        content.addView(Button(this).apply {
            text = "Export diagnostics"
            setOnClickListener { exportDiagnostics() }
        })
        content.addView(Button(this).apply {
            text = "Clear photograph cache"
            setOnClickListener { confirmClearCache() }
        })

        addInteractiveSettings(content)
        root.addView(content)
        return root
    }

    private fun addInteractiveSettings(content: LinearLayout) {
        content.addView(TextView(this).apply { text = "Interactive ScreenSaver"; textSize = 20f; setPadding(0, dp(20), 0, dp(8)) })
        content.addView(CheckBox(this).apply {
            text = "Enable remote interaction (next screensaver session)"
            isChecked = InteractiveSettings.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked -> InteractiveSettings.setEnabled(this@MainActivity, checked) }
        })
        val settings = InteractiveSettings.mail(this)
        val url = EditText(this).apply { hint = "Email service HTTPS URL"; isSingleLine = true; setText(settings?.url.orEmpty()); isSaveEnabled = false }
        val pin = EditText(this).apply { hint = "Server certificate SHA-256 (64 hex)"; isSingleLine = true; setText(settings?.pin.orEmpty()); isSaveEnabled = false }
        val token = EditText(this).apply {
            hint = "Email service access token (64 hex)"; isSingleLine = true; setText(settings?.token.orEmpty())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance(); isSaveEnabled = false
            if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        content.addView(url); content.addView(pin); content.addView(token)
        content.addView(Button(this).apply {
            text = "Save email service settings"
            setOnClickListener {
                val value = MailSettings(url.text.toString().trim(), pin.text.toString().trim(), token.text.toString().trim())
                if (value.valid()) { InteractiveSettings.saveMail(this@MainActivity, value); Toast.makeText(this@MainActivity, "Email settings saved", Toast.LENGTH_SHORT).show() }
                else Toast.makeText(this@MainActivity, "Enter HTTPS URL, certificate fingerprint and token", Toast.LENGTH_LONG).show()
            }
        })
        content.addView(Button(this).apply {
            text = "Test email to configured test recipient"
            setOnClickListener {
                val value = InteractiveSettings.mail(this@MainActivity)
                if (value == null) Toast.makeText(this@MainActivity, "Save email settings first", Toast.LENGTH_SHORT).show()
                else AlertDialog.Builder(this@MainActivity).setTitle("Send test email?")
                    .setMessage("A test email will be sent to the configured recipient on the Raspberry Pi.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Send") { _, _ ->
                        isEnabled = false
                        lifecycleScope.launch {
                            val message = try { PhotoMailer(value).test() } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { "Email test not confirmed. Check the Pi configuration and inbox." }
                            isEnabled = true; Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                        }
                    }.show()
            }
        })
        content.addView(Button(this).apply {
            text = "Disable photo emailing"
            setOnClickListener { InteractiveSettings.clearMail(this@MainActivity); url.text.clear(); pin.text.clear(); token.text.clear() }
        })
        content.addView(Button(this).apply {
            text = "View configured recipients"
            setOnClickListener {
                val value = InteractiveSettings.mail(this@MainActivity)
                if (value == null) Toast.makeText(this@MainActivity, "Save email settings first", Toast.LENGTH_SHORT).show()
                else lifecycleScope.launch {
                    val names = try { PhotoMailer(value).recipients().joinToString("\n") { it.name } } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { "Unable to retrieve recipients." }
                    AlertDialog.Builder(this@MainActivity).setTitle("Configured recipients").setMessage(names).setPositiveButton("OK", null).show()
                }
            }
        })
        content.addView(TextView(this).apply { text = "Recipients and Gmail authentication are managed on the Raspberry Pi. No Gmail password is stored here."; textSize = 14f })
    }

    private fun refreshStatus() {
        updateDiagnostics()
        val immichAuth = ImmichSettingsStore.loadAuthConfig(this)
        val settings = ImmichSettingsStore.loadSlideshowSettings(this)
        immichStatusText.text = if (immichAuth == null) {
            "Immich: not configured"
        } else {
            "Immich: configured"
        }

        statusText.text = "Selected albums: ${settings.selectedAlbumIds.size}"
        val transitionSummary = settings.enabledTransitions
            .sortedBy { it.displayName }
            .joinToString { it.displayName }
        playbackSettingsText.text = "Playback: ${if (settings.shuffle) "random order" else "fixed order"} | Change every ${settings.intervalSeconds} seconds | Transitions: $transitionSummary"
        shuffleCheckBox.isChecked = settings.shuffle
        restoreTransitionSelectionState(settings.enabledTransitions)

        restoreImmichAlbumSelectionState()
    }

    private fun saveImmichSettings(): Boolean {
        val serverUrlInput = immichServerUrlInput.text?.toString().orEmpty()
        val serverUrl = normalizeServerUrl(serverUrlInput)
        val apiKey = immichApiKeyInput.text?.toString().orEmpty().trim()

        if (serverUrl == null) {
            immichStatusText.text = "Immich: enter a valid server URL (http:// or https://)"
            return false
        }

        if (apiKey.isBlank()) {
            immichStatusText.text = "Immich: API key is required"
            return false
        }

        ImmichSettingsStore.saveAuthConfig(
            context = this,
            config = ImmichAuthConfig(serverUrl = serverUrl, apiKey = apiKey)
        )
        immichServerUrlInput.setText(serverUrl)
        immichStatusText.text = "Immich: settings saved"
        return true
    }

    private fun normalizeServerUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            return null
        }

        val withScheme = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }

        val parsed = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return null
        }

        if (parsed.host.isNullOrBlank()) {
            return null
        }

        val basePath = parsed.path
            .orEmpty()
            .trim()
            .trimEnd('/')
            .let { path ->
                when {
                    path.endsWith("/auth/login", ignoreCase = true) -> {
                        path.removeSuffix("/auth/login")
                    }
                    path.endsWith("/login", ignoreCase = true) -> {
                        path.removeSuffix("/login")
                    }
                    else -> path
                }
            }
            .let { if (it.isBlank() || it == "/") "" else it }

        return runCatching {
            java.net.URI(
                scheme,
                null,
                parsed.host,
                parsed.port,
                if (basePath.isBlank()) null else basePath,
                null,
                null
            ).toString().trimEnd('/')
        }.getOrNull()
    }

    private fun testImmichConnection() {
        if (!saveImmichSettings()) {
            return
        }

        val requested = ImmichSettingsStore.loadAuthConfig(this)
        lifecycleScope.launch {
            immichStatusText.text = "Immich: testing connection..."
            val result = immichRepository.testConnection(this@MainActivity)
            if (requested != ImmichSettingsStore.loadAuthConfig(this@MainActivity)) return@launch
            if (result.success && !result.resolvedServerUrl.isNullOrBlank()) {
                val current = ImmichSettingsStore.loadAuthConfig(this@MainActivity)
                if (current != null && current.serverUrl != result.resolvedServerUrl) {
                    ImmichSettingsStore.saveAuthConfig(
                        context = this@MainActivity,
                        config = current.copy(serverUrl = result.resolvedServerUrl)
                    )
                    immichServerUrlInput.setText(result.resolvedServerUrl)
                }
            }
            val source = ImmichSettingsStore.discoveryConfig(this@MainActivity).shuffleScope()
            if (source != null && result.success) {
                PlaybackDiagnostics.connection(source, "Connected", null)
                updateDiagnostics()
            }
            immichStatusText.text = if (result.success) {
                "Immich: connection successful"
            } else {
                "Immich: connection failed (${result.message})"
            }
        }
    }

    private fun loadImmichAlbums() {
        if (!saveImmichSettings()) {
            return
        }

        val requested = ImmichSettingsStore.loadAuthConfig(this)
        lifecycleScope.launch {
            immichStatusText.text = "Immich: loading albums..."
            val result = immichRepository.fetchAlbumsDetailed(this@MainActivity)
            if (requested != ImmichSettingsStore.loadAuthConfig(this@MainActivity)) return@launch
            val albums = result.albums

            if (!result.resolvedServerUrl.isNullOrBlank()) {
                val current = ImmichSettingsStore.loadAuthConfig(this@MainActivity)
                if (current != null && current.serverUrl != result.resolvedServerUrl) {
                    ImmichSettingsStore.saveAuthConfig(
                        context = this@MainActivity,
                        config = current.copy(serverUrl = result.resolvedServerUrl)
                    )
                    immichServerUrlInput.setText(result.resolvedServerUrl)
                }
            }

            renderImmichAlbumPicker(albums)

            immichStatusText.text = if (albums.isEmpty()) {
                "Immich: no albums found (${result.message ?: "unknown reason"})"
            } else {
                "Immich: loaded ${albums.size} album(s)"
            }
        }
    }

    private fun renderImmichAlbumPicker(albums: List<ImmichAlbum>) {
        immichAlbumListContainer.removeAllViews()
        immichAlbumCheckboxes.clear()

        if (albums.isEmpty()) {
            immichAlbumListContainer.addView(TextView(this).apply {
                text = "No Immich albums to display"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
            return
        }

        val selected = ImmichSettingsStore.loadSlideshowSettings(this).selectedAlbumIds

        albums.sortedBy { it.albumName.lowercase() }.forEach { album ->
            val checkbox = CheckBox(this).apply {
                text = "${album.albumName} (${album.assetCount})"
                isChecked = selected.contains(album.id)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setOnCheckedChangeListener { _, _ ->
                    persistSelectedImmichAlbums(showStatus = true)
                }
            }
            immichAlbumCheckboxes[album.id] = checkbox
            immichAlbumListContainer.addView(checkbox)
        }
    }

    private fun restoreImmichAlbumSelectionState() {
        if (immichAlbumCheckboxes.isEmpty()) {
            return
        }

        val selected = ImmichSettingsStore.loadSlideshowSettings(this).selectedAlbumIds
        immichAlbumCheckboxes.forEach { (albumId, checkbox) ->
            checkbox.isChecked = selected.contains(albumId)
        }
    }

    private fun saveSelectedImmichAlbums() {
        persistSelectedImmichAlbums(showStatus = true)
        refreshStatus()
    }

    private fun restoreTransitionSelectionState(selectedModes: Set<SlideshowTransitionMode>) {
        if (transitionModeCheckboxes.isEmpty()) {
            return
        }

        transitionModeCheckboxes.forEach { (mode, checkbox) ->
            checkbox.setOnCheckedChangeListener(null)
            checkbox.isChecked = selectedModes.contains(mode)
            checkbox.setOnCheckedChangeListener { _, _ ->
                persistSelectedTransitions(showStatus = true)
            }
        }
    }

    private fun persistSelectedTransitions(showStatus: Boolean) {
        val enabledTransitions = transitionModeCheckboxes
            .filterValues { it.isChecked }
            .keys
            .ifEmpty { setOf(SlideshowTransitionMode.CROSSFADE) }

        if (transitionModeCheckboxes.values.none { it.isChecked }) {
            transitionModeCheckboxes[SlideshowTransitionMode.CROSSFADE]?.apply {
                setOnCheckedChangeListener(null)
                isChecked = true
                setOnCheckedChangeListener { _, _ ->
                    persistSelectedTransitions(showStatus = true)
                }
            }
        }

        val existing = ImmichSettingsStore.loadSlideshowSettings(this)
        ImmichSettingsStore.saveSlideshowSettings(
            context = this,
            settings = existing.copy(
                enabledTransitions = enabledTransitions,
                shuffle = shuffleCheckBox.isChecked
            )
        )

        if (showStatus) {
            immichStatusText.text = "Immich: saved ${enabledTransitions.size} transition(s)"
        }
    }

    private fun selectAllTransitions() {
        transitionModeCheckboxes.values.forEach { checkbox ->
            checkbox.setOnCheckedChangeListener(null)
            checkbox.isChecked = true
            checkbox.setOnCheckedChangeListener { _, _ ->
                persistSelectedTransitions(showStatus = true)
            }
        }

        persistSelectedTransitions(showStatus = true)
        refreshStatus()
    }

    private fun clearAllTransitions() {
        transitionModeCheckboxes.values.forEach { checkbox ->
            checkbox.setOnCheckedChangeListener(null)
            checkbox.isChecked = false
            checkbox.setOnCheckedChangeListener { _, _ ->
                persistSelectedTransitions(showStatus = true)
            }
        }

        persistSelectedTransitions(showStatus = true)
        immichStatusText.text = "Immich: cleared transitions (Crossfade kept as default)"
        refreshStatus()
    }

    private fun persistSelectedImmichAlbums(showStatus: Boolean) {
        val selectedIds = immichAlbumCheckboxes
            .filterValues { it.isChecked }
            .keys
            .toSet()

        val existing = ImmichSettingsStore.loadSlideshowSettings(this)
        ImmichSettingsStore.saveSlideshowSettings(
            context = this,
            settings = existing.copy(
                selectedAlbumIds = selectedIds,
                shuffle = shuffleCheckBox.isChecked
            )
        )

        if (showStatus) {
            immichStatusText.text = "Immich: saved ${selectedIds.size} selected album(s)"
        }
    }

    private fun previewSelectedImmichSource() {
        previewJob?.cancel()
        previewImage.dispose()
        previewJob = lifecycleScope.launch {
            val config = ImmichSettingsStore.discoveryConfig(this@MainActivity)
            previewSource = config
            if (!config.hasSelection()) {
                previewStatusText.text = "Preview: no selected Immich albums yet"
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                return@launch
            }

            previewStatusText.text = "Inventory refresh in progress..."
            val source = config.shuffleScope().orEmpty()
            val started = SystemClock.elapsedRealtime()
            PlaybackDiagnostics.refresh(source, true)
            updateDiagnostics()
            android.widget.Toast.makeText(this@MainActivity, "Refreshing photo inventory...", android.widget.Toast.LENGTH_SHORT).show()

            val urls = try {
                val (result, images) = immichRepository.discoverSelectedAlbums(config, context = this@MainActivity)
                Log.i(DISCOVERY_TAG, "event=preview ${result.summary()}")
                PlaybackDiagnostics.refresh(source, false, true, SystemClock.elapsedRealtime() - started)
                PlaybackDiagnostics.inventoryPublished(source)
                PlaybackDiagnostics.connection(source, "Connected", null)
                updateDiagnostics()
                images
            } catch (e: CancellationException) {
                PlaybackDiagnostics.refresh(source, false)
                throw e
            } catch (e: Exception) {
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MainActivity))) return@launch
                val reason = (e as? DiscoveryFailure)?.reason ?: "unexpected_discovery_error"
                Log.i(DISCOVERY_TAG, "event=preview_failed reason=$reason")
                PlaybackDiagnostics.refresh(source, false, false, SystemClock.elapsedRealtime() - started)
                ConnectionRetry.discoveryFailure(reason)?.let {
                    PlaybackDiagnostics.connection(source, it, it)
                }
                updateDiagnostics()
                val retained = try { immichRepository.cached(this@MainActivity, config)?.first?.size } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
                if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MainActivity))) return@launch
                val message = if (retained != null) "Refresh failed; retained $retained photos." else "Refresh failed; no saved inventory verified."
                previewStatusText.text = message
                android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_LONG).show()
                previewImage.dispose()
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                return@launch
            }
            if (!config.sameSource(ImmichSettingsStore.discoveryConfig(this@MainActivity))) return@launch
            val firstUrl = urls.firstOrNull()

            if (firstUrl.isNullOrBlank()) {
                previewStatusText.text = "Inventory refreshed: 0 eligible photographs."
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                return@launch
            }

            previewStatusText.text = "Preview: loaded ${urls.size} photo(s), showing first"
            android.widget.Toast.makeText(this@MainActivity, "Inventory refreshed: ${urls.size} photos", android.widget.Toast.LENGTH_LONG).show()
            previewImage.visibility = View.VISIBLE
            val apiKey = config.auth?.apiKey.orEmpty()
            previewImage.load(firstUrl, previewLoader.value) {
                if (apiKey.isNotBlank()) addHeader("x-api-key", apiKey)
                diskCachePolicy(CachePolicy.DISABLED)
                memoryCachePolicy(CachePolicy.DISABLED)
                listener(
                    onSuccess = { _, result ->
                        val contactAt = System.currentTimeMillis()
                        lifecycleScope.launch {
                            ServerContactHistory.recordPhoto(applicationContext, source, result.dataSource, contactAt)
                        }
                    },
                    onError = { _, _ -> previewStatusText.text = "Preview image unavailable." }
                )
            }
        }
    }

    private fun updateDiagnostics() {
        diagnosticsJob?.cancel()
        val config = ImmichSettingsStore.discoveryConfig(this)
        eligibleCountText.text = "Eligible photographs: " +
            if (PlaybackDiagnostics.read(config.shuffleScope().orEmpty()).loading) "Loading" else "Unknown"
        diagnosticsText.text = "Loading diagnostics…"
        diagnosticsJob = lifecycleScope.launch {
            try {
                val report = DiagnosticReport.create(this@MainActivity, config)
                if (config.sameSource(ImmichSettingsStore.discoveryConfig(this@MainActivity))) {
                    eligibleCountText.text = "Eligible photographs: ${report.inventory}"
                    diagnosticsText.text = report.details
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                diagnosticsText.text = "Diagnostics unavailable."
            }
        }
    }

    private fun exportDiagnostics() {
        if (exportingDiagnostics) return
        exportingDiagnostics = true
        lifecycleScope.launch {
            try {
                val config = ImmichSettingsStore.discoveryConfig(this@MainActivity)
                val report = DiagnosticReport.create(this@MainActivity, config)
                withContext(Dispatchers.IO) {
                    File(noBackupFilesDir, DIAGNOSTIC_FILE).writeText(report.details)
                }
                try {
                    saveDiagnostics.launch(DIAGNOSTIC_FILE)
                } catch (_: android.content.ActivityNotFoundException) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val name = withContext(Dispatchers.IO) { saveDiagnosticsToDownloads(report.details) }
                        Toast.makeText(this@MainActivity, "Saved in Downloads as $name", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@MainActivity, "Report saved. Debug builds can retrieve it through ADB.",
                            Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "Unable to create diagnostics.", Toast.LENGTH_LONG).show()
            } finally {
                exportingDiagnostics = false
            }
        }
    }

    @androidx.annotation.RequiresApi(29)
    private fun saveDiagnosticsToDownloads(report: String): String {
        val name = "screensaver-diagnostics-${System.currentTimeMillis()}.txt"
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("Downloads unavailable")
        try {
            val output = contentResolver.openOutputStream(uri) ?: error("Export unavailable")
            output.bufferedWriter().use { it.write(report) }
            contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            return name
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun confirmClearCache() {
        AlertDialog.Builder(this)
            .setTitle("Clear photograph cache?")
            .setMessage("Offline playback will have fewer photographs until downloads replenish the cache.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                lifecycleScope.launch {
                    val cleared = withContext(Dispatchers.IO) { PhotoStorage.cache(applicationContext).clear() }
                    Toast.makeText(this@MainActivity, if (cleared) "Photograph cache cleared." else "Some cache files could not be removed.",
                        Toast.LENGTH_LONG).show()
                    updateDiagnostics()
                }
            }.show()
    }

    private companion object {
        const val DIAGNOSTIC_FILE = "screensaver-diagnostics.txt"
    }

    private fun setSlideshowIntervalSeconds(seconds: Int) {
        val existing = ImmichSettingsStore.loadSlideshowSettings(this)
        ImmichSettingsStore.saveSlideshowSettings(
            context = this,
            settings = existing.copy(
                intervalSeconds = seconds,
                shuffle = shuffleCheckBox.isChecked
            )
        )
        immichStatusText.text = "Immich: slideshow interval set to ${seconds} seconds"
        refreshStatus()
    }

    private fun dp(value: Int): Int {
        val density = resources.displayMetrics.density
        return (value * density).toInt()
    }
}
