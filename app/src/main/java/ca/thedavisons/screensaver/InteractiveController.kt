package ca.thedavisons.screensaver

import android.content.Context
import android.view.KeyEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/** Menu state is independent from playback, with a fixed snapshot of the selected display's asset IDs. */
internal class InteractiveController(
    private val context: Context, private val overlay: InteractiveOverlay, private val scope: CoroutineScope,
    private val assets: () -> List<String>, private val pause: () -> Unit,
    private val toggle: () -> Unit, private val previous: () -> Unit, private val next: () -> Unit,
    private val touch: () -> Unit, private val canOpen: () -> Boolean, private val highlight: (Int?) -> Unit,
    private val canPlayVideo: () -> Boolean = { false }, private val playVideo: () -> Unit = {}
) {
    private enum class Mode { NONE, INFO, DETAILS, RECIPIENTS, CONFIRM, SENDING, RESULT }
    private var mode = Mode.NONE
    private var ids = emptyList<String>()
    private var selectedPhoto = 0
    private var focus = 0
    private var detail: JSONObject? = null
    private var loading = false
    private var notice = ""
    private var job: Job? = null
    private var mailer: PhotoMailer? = null
    private var recipients = emptyList<MailRecipient>()
    private val selected = linkedSetOf<String>()
    private var sendIds = emptyList<String>()
    private var requestId = ""
    private var result = ""
    val isOpen get() = mode != Mode.NONE
    val sending get() = mode == Mode.SENDING
    fun close() { job?.cancel(); job = null; mode = Mode.NONE; overlay.hide(); ids = emptyList(); selected.clear(); detail = null }
    fun key(code: Int): Boolean {
        if (code == KeyEvent.KEYCODE_BACK && isOpen) { if (!sending) { touch(); back() }; return true }
        if (code !in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) return false
        touch()
        if (mode == Mode.NONE) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> toggle()
                KeyEvent.KEYCODE_DPAD_LEFT -> previous()
                KeyEvent.KEYCODE_DPAD_RIGHT -> next()
                KeyEvent.KEYCODE_DPAD_UP -> if (canOpen()) { pause(); ids = assets(); selectedPhoto = 0; focus = 0; mode = Mode.INFO; loadInfo() }
            }; return true
        }
        if (sending) return true
        if (mode == Mode.DETAILS) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> overlay.scrollDetails(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> overlay.scrollDetails(1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> back()
            }; return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { focus = (focus - 1).coerceAtLeast(0); render() }
            KeyEvent.KEYCODE_DPAD_DOWN -> { focus = (focus + 1).coerceAtMost((choices().size - 1).coerceAtLeast(0)); render() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (mode == Mode.INFO && ids.size == 2) {
                selectedPhoto = if (code == KeyEvent.KEYCODE_DPAD_LEFT) 0 else 1; focus = 0; loadInfo()
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> activate()
        }
        return true
    }
    private fun back() {
        when (mode) {
            Mode.INFO -> close()
            Mode.DETAILS, Mode.RECIPIENTS, Mode.RESULT -> { job?.cancel(); mode = Mode.INFO; focus = 0; notice = ""; if (loading || detail == null) loadInfo() else render() }
            Mode.CONFIRM -> { mode = Mode.RECIPIENTS; focus = 0; render() }
            else -> Unit
        }
    }
    private fun loadInfo() {
        job?.cancel(); detail = null; notice = ""; loading = false
        val auth = ca.thedavisons.screensaver.immich.ImmichSettingsStore.loadAuthConfig(context)
        val id = ids.getOrNull(selectedPhoto)
        if (id == null || auth == null) { notice = "No Immich asset available for this display."; render(); return }
        loading = true; render()
        job = scope.launch {
            try { detail = PhotoInformation.load(auth,id) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "Metadata unavailable. The photo remains paused." }
            loading = false; render()
        }
    }
    private fun infoActions(): List<String> = buildList {
        if (ids.isNotEmpty() && InteractiveSettings.mail(context) != null) {
            add("Email selected photo"); if (ids.size == 2) add("Email both photos")
        }
        if (canPlayVideo()) add("Play next video")
        add("More photo details"); add("Close information")
    }
    private fun choices(): List<String> = when (mode) {
        Mode.INFO -> infoActions()
        Mode.DETAILS -> listOf("Return to information")
        Mode.RECIPIENTS -> recipients.map { "${if (it.id in selected) "☑" else "☐"}  ${it.name}" } +
            (if (recipients.isNotEmpty()) listOf(if (selected.size == recipients.size) "Deselect everyone" else "Select everyone", "Send to ${selected.size} recipient(s)") else emptyList()) + "Cancel"
        Mode.CONFIRM -> listOf("Cancel", "Confirm send")
        Mode.RESULT -> listOf("Return to information")
        else -> emptyList()
    }
    private fun render() {
        if (mode == Mode.NONE) return
        val heading = when (mode) {
            Mode.INFO, Mode.DETAILS -> if (ids.size == 2) "Photo ${selectedPhoto + 1} of 2 (${if (selectedPhoto == 0) "left" else "right"})" else "Photo information"
            Mode.RECIPIENTS -> "Email photograph${if (sendIds.size == 2) "s" else ""}"
            Mode.CONFIRM -> "Confirm email"
            Mode.SENDING -> "Sending email…"
            Mode.RESULT -> "Email result"
            else -> ""
        }
        val body = when (mode) {
            Mode.INFO, Mode.DETAILS -> if (loading) "Loading metadata…" else detail?.let { PhotoInformation.text(it, mode == Mode.DETAILS) } ?: "No metadata available."
            Mode.RECIPIENTS -> if (loading) "Loading recipients…" else "Select one or more recipients."
            Mode.CONFIRM -> "Send ${sendIds.size} photograph(s) to:\n" + recipients.filter { it.id in selected }.joinToString("\n") { it.name }
            Mode.SENDING -> "Waiting for Gmail to accept the message."
            Mode.RESULT -> result
            else -> ""
        }
        val footer = when (mode) {
            Mode.INFO -> (if (ids.size == 2) "◀ ▶ Photo   " else "") + "▲ ▼ Navigate   OK Select"
            Mode.DETAILS -> "▲ ▼ Scroll   OK Return"
            Mode.SENDING -> "Please do not send again."
            else -> "▲ ▼ Navigate   OK Select"
        }
        highlight(if (ids.size == 2 && (mode == Mode.INFO || mode == Mode.DETAILS)) selectedPhoto else null)
        overlay.show(heading, body, choices(), focus, footer, notice)
    }
    private fun activate() {
        val action = choices().getOrNull(focus) ?: return
        when (mode) {
            Mode.INFO -> when (action) {
                "Close information" -> close()
                "Play next video" -> { close(); playVideo() }
                "More photo details" -> { mode = Mode.DETAILS; focus = 0; render() }
                "Email selected photo", "Email both photos" -> openRecipients(if (action == "Email both photos") ids else listOfNotNull(ids.getOrNull(selectedPhoto)))
            }
            Mode.RECIPIENTS -> when {
                focus < recipients.size -> { val id = recipients[focus].id; if (!selected.add(id)) selected.remove(id); render() }
                action == "Cancel" -> back()
                action == "Select everyone" || action == "Deselect everyone" -> { if (selected.size == recipients.size) selected.clear() else selected.addAll(recipients.map { it.id }); render() }
                action.startsWith("Send to") && selected.isNotEmpty() -> { mode = Mode.CONFIRM; focus = 0; requestId = UUID.randomUUID().toString(); render() }
            }
            Mode.CONFIRM -> if (focus == 1) send() else back()
            Mode.RESULT -> back()
            else -> Unit
        }
    }
    private fun openRecipients(photos: List<String>) {
        val settings = InteractiveSettings.mail(context) ?: return
        if (photos.isEmpty()) return
        job?.cancel(); loading = true; notice = ""; focus = 0; sendIds = photos.toList(); selected.clear(); recipients = emptyList()
        mode = Mode.RECIPIENTS; render()
        job = scope.launch {
            try { mailer = PhotoMailer(settings); recipients = mailer!!.recipients() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "Email service unavailable. Check setup." }
            loading = false; focus = 0; render()
        }
    }
    private fun send() {
        val client = mailer ?: return
        val photos = sendIds.toList(); val to = selected.toSet(); val id = requestId
        if (photos.isEmpty() || to.isEmpty()) return
        mode = Mode.SENDING; notice = ""; render()
        job = scope.launch {
            result = try { client.send(photos,to,id) }
            catch (e: CancellationException) { throw e }
            catch (e: MailRejected) { e.message.orEmpty() }
            catch (e: Exception) {
                android.util.Log.w("ScreenSaverMail", "route=photo stage=controller_failed_${mailFailureType(e)}")
                "Email not confirmed. Check inbox before retrying."
            }
            mode = Mode.RESULT; focus = 0; touch(); render()
        }
    }
}
