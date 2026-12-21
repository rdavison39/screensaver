package ca.thedavisons.screensaver

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Shared sanitizers for diagnostic text and identifiers (pure, JVM-testable). */
internal object DiagnosticsSanitize {
    private val control = Regex("[\\u0000-\\u001F\\u007F]+")
    private val spaces = Regex("\\s+")
    fun text(value: String?, max: Int = 180): String? {
        val cleaned = value?.replace(control, " ")?.replace(spaces, " ")?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= max) cleaned else cleaned.take(max - 1).trimEnd() + "…"
    }
    fun identifier(value: String?): String? =
        value?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9_.:-]{1,128}")) }
    fun shortId(value: String?, length: Int = 10): String {
        val id = identifier(value) ?: return "Unavailable"
        return if (id.length <= length) id else id.take(length) + "…"
    }
}

internal object DiagnosticTime {
    fun format(at: Long?): String =
        at?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) } ?: "Not recorded"
}

/** Start trigger is only claimed where it is actually detectable. */
internal object StartupTrigger {
    const val TEST = "Test/continuous"
    const val SETTINGS = "Settings Start now"
    const val NORMAL = "Normal (start source not detectable)"
    private val lock = Any()
    private var settingsRequestedAt = 0L
    fun markSettingsStart(now: Long) { synchronized(lock) { settingsRequestedAt = now } }
    fun resetForTests() { synchronized(lock) { settingsRequestedAt = 0L } }
    fun consumeSettingsStart(now: Long, lifetimeMs: Long = 60_000L): Boolean = synchronized(lock) {
        val at = settingsRequestedAt
        settingsRequestedAt = 0L
        at != 0L && now - at in 0L..lifetimeMs
    }
    fun describe(testMode: Boolean, settingsStart: Boolean): String = when {
        testMode -> TEST
        settingsStart -> SETTINGS
        else -> NORMAL
    }
}

/**
 * One screensaver startup session (bounded in no_backup/startup-music-history.json).
 * The initial startup result/reason is recorded once and never overwritten by later
 * attempts; other startup failures remain visible under the later-recovery fields.
 */
internal data class StartupMusicSession(
    val id: String,
    val startedAt: Long,
    val version: String = "",
    val build: Int = 0,
    val trigger: String = StartupTrigger.NORMAL,
    val autostartEnabled: Boolean = false,
    val accountName: String? = null,
    val playlistName: String? = null,
    val renewalRequired: Boolean = false,
    val configuredPlayer: String? = null,
    val volumeOutcome: String? = null,
    val volumeOriginal: Int? = null,
    val volumeTarget: Int? = null,
    val volumeSettled: Int? = null,
    val volumeSteps: Int? = null,
    val volumeReceiverOverride: Boolean? = null,
    val volumeDurationMs: Long? = null,
    val gateReleased: Boolean? = null,
    val gateReason: String? = null,
    val initialResult: String? = null,
    val initialPhase: String? = null,
    val initialIssue: String? = null,
    val initialMessage: String? = null,
    val initialAt: Long? = null,
    val initialPlayRequestSent: Boolean? = null,
    val device: String? = null,
    val deviceAvailable: Boolean? = null,
    val observedPlayback: String? = null,
    val observedAt: Long? = null,
    val startAttempts: Int = 0,
    val verificationReads: Int = 0,
    val recoveryAttempts: Int = 0,
    val recoveryAt: Long? = null,
    val recoveryResult: String? = null,
    val recoveryDetail: String? = null,
    val endedAt: Long? = null
)
/** Pure persistent store: atomic replacement, 20 sessions, 24 KB, 30 days. */
internal class StartupMusicStore(
    private val file: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val SCHEMA = 1
        const val MAX_SESSIONS = 20
        const val MAX_BYTES = 24 * 1024
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        const val FILE_NAME = "startup-music-history.json"
        private const val futureToleranceMs = 5 * 60 * 1000L
    }

    @Synchronized
    fun read(): List<StartupMusicSession> = fresh(load())

    @Synchronized
    fun append(session: StartupMusicSession): StartupMusicSession {
        val existing = fresh(load()).filterNot { it.id == session.id }
        save(listOf(session) + existing)
        return session
    }

    @Synchronized
    fun update(id: String, change: (StartupMusicSession) -> StartupMusicSession): StartupMusicSession? {
        val existing = fresh(load())
        val index = existing.indexOfFirst { it.id == id }
        if (index < 0) return null
        val replaced = change(existing[index])
        val updated = existing.toMutableList().also { it[index] = replaced }
        save(updated)
        return replaced
    }

    private fun fresh(list: List<StartupMusicSession>): List<StartupMusicSession> {
        val now = clock()
        val cutoff = now - MAX_AGE_MS
        return list.sortedByDescending { it.startedAt }
            .filter { it.id.isNotBlank() && it.startedAt >= cutoff && it.startedAt <= now + futureToleranceMs }
            .take(MAX_SESSIONS)
    }

    private fun load(): List<StartupMusicSession> {
        for (candidate in listOf(file, File(file.parentFile, file.name + ".bak"),
            File(file.parentFile, file.name + ".bak2"))) {
            if (!candidate.isFile) continue
            val loaded = runCatching {
                val root = JSONObject(candidate.readText(Charsets.UTF_8))
                val rows = root.getJSONArray("sessions")
                buildList {
                    for (i in 0 until minOf(rows.length(), MAX_SESSIONS * 2)) {
                        rows.optJSONObject(i)?.let(::decode)?.let(::add)
                    }
                }
            }.getOrNull()
            if (loaded != null) return loaded
        }
        return emptyList()
    }

    private fun save(list: List<StartupMusicSession>) {
        runCatching {
            val trimmed = trim(list)
            val root = JSONObject().put("schema", SCHEMA).put("sessions", JSONArray().also { rows -> trimmed.forEach { rows.put(encode(it)) } })
            writeAtomic(root.toString())
        }
    }

    private fun trim(list: List<StartupMusicSession>): List<StartupMusicSession> {
        val kept = fresh(list).toMutableList()
        while (kept.size > 1) {
            val rows = JSONArray()
            kept.forEach { rows.put(encode(it)) }
            val bytes = JSONObject().put("schema", SCHEMA).put("sessions", rows).toString().toByteArray(Charsets.UTF_8).size
            if (bytes <= MAX_BYTES) break
            kept.removeAt(kept.lastIndex)
        }
        return kept
    }

    private fun writeAtomic(text: String) {
        val parent = file.parentFile
        if (parent != null && !parent.isDirectory) parent.mkdirs()
        val temp = File(parent, file.name + ".tmp")
        java.io.FileOutputStream(temp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
        val backup = File(parent, file.name + ".bak")
        val older = File(parent, file.name + ".bak2")
        if (file.isFile) {
            if (backup.isFile) {
                if (older.exists() && !older.delete()) error("Could not rotate startup backup")
                if (!backup.renameTo(older)) error("Could not rotate startup backup")
            }
            if (!file.renameTo(backup)) {
                if (older.isFile) older.renameTo(backup)
                error("Could not preserve startup history")
            }
        }
        if (!temp.renameTo(file)) {
            if (backup.isFile) backup.renameTo(file)
            error("Could not replace startup history")
        }
    }

    private fun encode(s: StartupMusicSession): JSONObject = JSONObject().apply {
        put("id", DiagnosticsSanitize.text(s.id, 64) ?: "")
        put("startedAt", s.startedAt)
        put("version", DiagnosticsSanitize.text(s.version, 48) ?: "")
        put("build", s.build)
        put("trigger", DiagnosticsSanitize.text(s.trigger, 64) ?: StartupTrigger.NORMAL)
        put("autostart", s.autostartEnabled)
        s.accountName?.let { put("accountName", DiagnosticsSanitize.text(it, 80)) }
        s.playlistName?.let { put("playlistName", DiagnosticsSanitize.text(it, 120)) }
        put("renewalRequired", s.renewalRequired)
        s.configuredPlayer?.let { put("configuredPlayer", DiagnosticsSanitize.text(it, 100)) }
        s.volumeOutcome?.let { put("volumeOutcome", DiagnosticsSanitize.text(it, 40)) }
        s.volumeOriginal?.let { put("volumeOriginal", it) }
        s.volumeTarget?.let { put("volumeTarget", it) }
        s.volumeSettled?.let { put("volumeSettled", it) }
        s.volumeSteps?.let { put("volumeSteps", it) }
        s.volumeReceiverOverride?.let { put("volumeReceiverOverride", it) }
        s.volumeDurationMs?.let { put("volumeDurationMs", it) }
        s.gateReleased?.let { put("gateReleased", it) }
        s.gateReason?.let { put("gateReason", DiagnosticsSanitize.text(it, 200)) }
        s.initialResult?.let { put("initialResult", DiagnosticsSanitize.text(it, 24)) }
        s.initialPhase?.let { put("initialPhase", DiagnosticsSanitize.text(it, 24)) }
        s.initialIssue?.let { put("initialIssue", DiagnosticsSanitize.text(it, 48)) }
        s.initialMessage?.let { put("initialMessage", DiagnosticsSanitize.text(it, 200)) }
        s.initialAt?.let { put("initialAt", it) }
        s.initialPlayRequestSent?.let { put("initialPlayRequestSent", it) }
        s.device?.let { put("device", DiagnosticsSanitize.text(it, 100)) }
        s.deviceAvailable?.let { put("deviceAvailable", it) }
        s.observedPlayback?.let { put("observedPlayback", DiagnosticsSanitize.text(it, 24)) }
        s.observedAt?.let { put("observedAt", it) }
        put("startAttempts", s.startAttempts)
        put("verificationReads", s.verificationReads)
        put("recoveryAttempts", s.recoveryAttempts)
        s.recoveryAt?.let { put("recoveryAt", it) }
        s.recoveryResult?.let { put("recoveryResult", DiagnosticsSanitize.text(it, 40)) }
        s.recoveryDetail?.let { put("recoveryDetail", DiagnosticsSanitize.text(it, 200)) }
        s.endedAt?.let { put("endedAt", it) }
    }

    private fun decode(o: JSONObject): StartupMusicSession? {
        val id = DiagnosticsSanitize.text(o.optString("id"), 64) ?: return null
        val started = o.optLong("startedAt", 0L)
        if (started <= 0L) return null
        fun str(key: String, max: Int = 180): String? =
            if (o.has(key) && !o.isNull(key)) DiagnosticsSanitize.text(o.optString(key), max) else null
        fun int(key: String): Int? = if (o.has(key) && !o.isNull(key)) o.optInt(key) else null
        fun long(key: String): Long? = if (o.has(key) && !o.isNull(key)) o.optLong(key) else null
        fun bool(key: String): Boolean? = if (o.has(key) && !o.isNull(key)) o.optBoolean(key) else null
        return StartupMusicSession(
            id = id, startedAt = started, version = str("version", 48) ?: "", build = o.optInt("build", 0),
            trigger = str("trigger", 64) ?: StartupTrigger.NORMAL,
            autostartEnabled = o.optBoolean("autostart", false),
            accountName = str("accountName", 80), playlistName = str("playlistName", 120),
            renewalRequired = o.optBoolean("renewalRequired", false),
            configuredPlayer = str("configuredPlayer", 100),
            volumeOutcome = str("volumeOutcome", 40), volumeOriginal = int("volumeOriginal"),
            volumeTarget = int("volumeTarget"), volumeSettled = int("volumeSettled"),
            volumeSteps = int("volumeSteps"), volumeReceiverOverride = bool("volumeReceiverOverride"),
            volumeDurationMs = long("volumeDurationMs"), gateReleased = bool("gateReleased"),
            gateReason = str("gateReason", 200), initialResult = str("initialResult", 24),
            initialPhase = str("initialPhase", 24), initialIssue = str("initialIssue", 48),
            initialMessage = str("initialMessage", 200), initialAt = long("initialAt"),
            initialPlayRequestSent = bool("initialPlayRequestSent"), device = str("device", 100),
            deviceAvailable = bool("deviceAvailable"), observedPlayback = str("observedPlayback", 24),
            observedAt = long("observedAt"), startAttempts = o.optInt("startAttempts", 0).coerceAtLeast(0),
            verificationReads = o.optInt("verificationReads", 0).coerceAtLeast(0),
            recoveryAttempts = o.optInt("recoveryAttempts", 0).coerceAtLeast(0),
            recoveryAt = long("recoveryAt"), recoveryResult = str("recoveryResult", 40),
            recoveryDetail = str("recoveryDetail", 200), endedAt = long("endedAt")
        )
    }
}

/** Immutable initial outcome rule: later attempts/recovery never overwrite the first result. */
internal class StartupMusicRecorder(
    private val store: StartupMusicStore,
    val sessionId: String,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val dispatch: (() -> Unit) -> Unit = { it() }
) {
    data class Attempt(
        val accepted: Boolean, val phase: String, val issue: String?, val message: String?,
        val deviceName: String?, val deviceAvailable: Boolean?, val playRequestSent: Boolean, val at: Long
    )

    private fun update(change: (StartupMusicSession) -> StartupMusicSession) {
        dispatch { store.update(sessionId, change) }
    }

    fun recordVolumeGate(outcome: String, original: Int?, target: Int?, settled: Int?, steps: Int?,
                         receiverOverride: Boolean?, durationMs: Long?, released: Boolean, reason: String?) {
        update {
            it.copy(volumeOutcome = DiagnosticsSanitize.text(outcome, 40), volumeOriginal = original,
                volumeTarget = target, volumeSettled = settled, volumeSteps = steps,
                volumeReceiverOverride = receiverOverride, volumeDurationMs = durationMs,
                gateReleased = released, gateReason = DiagnosticsSanitize.text(reason, 200))
        }
    }

    fun device(name: String?, available: Boolean) {
        update {
            it.copy(device = DiagnosticsSanitize.text(name, 100), deviceAvailable = available)
        }
    }

    fun notAttempted(reason: String, at: Long = clock()) {
        update {
            if (it.initialResult != null) it
            else it.copy(initialResult = "not_attempted", initialPhase = "not_reached",
                initialMessage = DiagnosticsSanitize.text(reason, 200), initialAt = at)
        }
    }

    fun recordAttempt(a: Attempt) {
        update { s ->
            val first = s.initialResult == null
            if (first) s.copy(
                initialResult = if (a.accepted) "unconfirmed" else "failed",
                initialPhase = DiagnosticsSanitize.text(a.phase, 24),
                initialIssue = DiagnosticsSanitize.text(a.issue, 48),
                initialMessage = DiagnosticsSanitize.text(a.message, 200), initialAt = a.at,
                initialPlayRequestSent = a.playRequestSent,
                device = a.deviceName?.let { DiagnosticsSanitize.text(it, 100) } ?: s.device,
                deviceAvailable = a.deviceAvailable ?: s.deviceAvailable,
                startAttempts = s.startAttempts + 1
            ) else s.copy(
                startAttempts = s.startAttempts + 1,
                device = a.deviceName?.let { DiagnosticsSanitize.text(it, 100) } ?: s.device,
                deviceAvailable = a.deviceAvailable ?: s.deviceAvailable,
                recoveryAttempts = s.recoveryAttempts + 1, recoveryAt = a.at,
                recoveryResult = if (a.accepted) "later_start_accepted" else "later_start_failed",
                recoveryDetail = DiagnosticsSanitize.text(
                    if (a.accepted) "Later start request accepted (phase ${a.phase})."
                    else "Later attempt failed (phase ${a.phase}${a.issue?.let { ": $it" } ?: ""}).", 200)
            )
        }
    }

    fun recordObservation(playing: Boolean?, at: Long, reads: Int, initialVerification: Boolean = false) {
        update { s ->
            val observed = when (playing) { true -> "playing"; false -> "paused"; null -> "no_player" }
            val base = s.copy(observedPlayback = observed, observedAt = at,
                verificationReads = maxOf(s.verificationReads, reads))
            when {
                playing == true && initialVerification && (base.initialResult == null || base.initialResult == "unconfirmed") ->
                    base.copy(initialResult = "started")
                playing == true && (base.initialResult == "failed" || base.initialResult == "not_attempted" ||
                    base.initialResult == "unconfirmed") ->
                    // A later playback observation is evidence, not a recovery request. Only
                    // recordRecoveryAttempt (an actual resume/play request) increments attempts.
                    if (base.recoveryResult == null) base.copy(recoveryAt = at,
                        recoveryResult = "playing_observed_later",
                        recoveryDetail = "Playback observed playing after the original startup result.")
                    else base.copy(recoveryAt = at,
                        recoveryDetail = DiagnosticsSanitize.text(
                            listOfNotNull(base.recoveryDetail, "Playback observed playing later.").joinToString(" "), 200))
                else -> base
            }
        }
    }

    fun recordRecoveryAttempt(at: Long, detail: String) {
        update {
            it.copy(recoveryAttempts = it.recoveryAttempts + 1, recoveryAt = at,
                recoveryResult = "recovery_requested", recoveryDetail = DiagnosticsSanitize.text(detail, 200))
        }
    }

    fun recordRecoveryResult(at: Long, resumed: Boolean, detail: String?) {
        update {
            it.copy(recoveryAt = at, recoveryResult = if (resumed) "resume_accepted" else "resume_failed",
                recoveryDetail = DiagnosticsSanitize.text(detail, 200))
        }
    }

    fun recordEnded(at: Long = clock()) { update { it.copy(endedAt = at) } }
}

/** Human-readable startup diagnostics shared by System Health and the export. */
internal object StartupMusicDiagnostics {
    fun heading(index: Int, total: Int): String = when {
        total <= 0 -> "Selected music startup - no records retained"
        index <= 0 -> "Selected music startup - most recent of $total retained"
        else -> "Selected music startup - older record ${index + 1} of $total"
    }

    fun initialResultText(s: StartupMusicSession): String = when (s.initialResult) {
        "started" -> "Started - request accepted and playback verified"
        "failed" -> "Failed - phase ${s.initialPhase ?: "unknown"}" +
            (s.initialIssue?.let { ": $it" } ?: "") + (s.initialMessage?.let { " - $it" } ?: "")
        "not_attempted" -> "Not attempted - ${s.initialMessage ?: "precondition not met"}"
        "unconfirmed" -> "Unconfirmed - request accepted; playback not verified"
        null -> "Not recorded"
        else -> s.initialResult
    }

    private fun requestText(s: StartupMusicSession): String = when {
        s.initialPlayRequestSent == true -> "Sent - play request accepted"
        s.initialPlayRequestSent == false -> "Not accepted - phase ${s.initialPhase ?: "unknown"}" +
            (s.initialIssue?.let { ": $it" } ?: "")
        s.initialResult == "not_attempted" -> "Not sent - startup not attempted"
        else -> "Not recorded"
    }

    private fun observationText(s: StartupMusicSession): String {
        val label = when (s.observedPlayback) {
            "playing" -> "Playing"; "paused" -> "Paused"; "no_player" -> "No active player"; else -> null
        }
        if (label == null) return when (s.initialResult) {
            "failed", "not_attempted" -> "Not observed - music was not started"
            else -> "Not recorded"
        }
        val base = s.initialAt
        val at = s.observedAt
        val delay = if (base != null && at != null) {
            " - verified after " + String.format(java.util.Locale.ROOT, "%.1f", (at - base).coerceAtLeast(0) / 1000.0) + " s"
        } else ""
        return label + delay
    }

    private fun volumeText(s: StartupMusicSession): String {
        val outcome = s.volumeOutcome ?: return "Not recorded"
        val parts = mutableListOf(outcome)
        s.volumeSettled?.let { parts += "settled $it" }
        s.volumeTarget?.let { parts += "target $it" }
        s.volumeOriginal?.let { parts += "original $it" }
        s.volumeSteps?.let { parts += "$it step(s)" }
        s.volumeReceiverOverride?.let { if (it) parts += "receiver override" }
        return parts.joinToString(" - ")
    }

    private fun gateText(s: StartupMusicSession): String = when (s.gateReleased) {
        true -> "Released - automatic audio allowed"
        false -> "Blocked - ${s.gateReason ?: "automatic audio withheld"}"
        null -> "Not recorded"
    }

    private fun deviceText(s: StartupMusicSession): String = when (s.deviceAvailable) {
        true -> "${s.device ?: "Playback device"} - available"
        false -> "Not found or not controllable" + (s.device?.let { " ($it)" } ?: "")
        null -> "Not queried"
    }

    private fun recoveryText(s: StartupMusicSession): String {
        val result = s.recoveryResult ?: return "No later recovery recorded"
        val label = when (result) {
            "later_start_accepted" -> "Later start accepted"
            "later_start_failed" -> "Later attempt failed"
            "playing_observed_later" -> "Playback observed playing later"
            "recovery_requested" -> "Recovery requested"
            "resume_accepted" -> "Resume accepted"
            "resume_failed" -> "Resume failed"
            else -> result
        }
        return label + (s.recoveryAt?.let { " at ${DiagnosticTime.format(it)}" } ?: "") +
            (s.recoveryDetail?.let { " - $it" } ?: "")
    }

    private fun reasonText(s: StartupMusicSession): String = when (s.initialResult) {
        "started" -> "None - music started"
        "failed", "not_attempted" -> s.initialMessage ?: s.initialIssue ?: "No reason recorded"
        "unconfirmed" -> s.initialMessage ?: "Request accepted, but playback was not confirmed"
        null -> "Not recorded"
        else -> s.initialMessage ?: "Not recorded"
    }

    fun fields(sessions: List<StartupMusicSession>, index: Int = 0): List<Pair<String, String>> {
        val s = sessions.getOrNull(index) ?: return listOf(
            "Selected music startup" to "Not recorded",
            "Music startup history" to "No startup records retained yet. Start the screensaver to record one."
        )
        return listOf(
            "Selected music startup" to (DiagnosticTime.format(s.startedAt) + " - " + heading(index, sessions.size)),
            "Start trigger" to s.trigger,
            "App version / build" to "${s.version} (${s.build})",
            "Spotify autostart at that start" to if (s.autostartEnabled) "Enabled" else "Disabled",
            "Account (at startup)" to (s.accountName ?: "Not paired"),
            "Playlist (at startup)" to (s.playlistName ?: "None selected"),
            "Authorization renewal required" to if (s.renewalRequired) "Yes" else "No",
            "Configured player" to (s.configuredPlayer ?: "Not configured"),
            "Startup volume" to volumeText(s),
            "Playback gate" to gateText(s),
            "Playback device" to deviceText(s),
            "Original startup result" to initialResultText(s),
            "Playback request (initial)" to requestText(s),
            "Playback observed" to observationText(s),
            "Later recovery (separate from original result)" to recoveryText(s),
            "Attempts" to "Start attempts ${s.startAttempts} - verification reads ${s.verificationReads} - recovery attempts ${s.recoveryAttempts}",
            "Reason" to reasonText(s),
            "History limits" to "Best-effort: 20 sessions, 24 KB, 30 days; survives dream end, restart and reboot"
        )
    }

    fun compactLine(s: StartupMusicSession): String {
        val result = when (s.initialResult) {
            "started" -> "Started"; "failed" -> "Failed"; "not_attempted" -> "Not attempted"
            "unconfirmed" -> "Unconfirmed"; null -> "No attempt recorded"; else -> s.initialResult
        }
        val reason = DiagnosticsSanitize.text(reasonText(s), 90).orEmpty()
        return DiagnosticTime.format(s.startedAt) + " - " + s.trigger + " - " + result + " - " + reason
    }

    fun exportLines(sessions: List<StartupMusicSession>): List<String> {
        val lines = mutableListOf<String>()
        lines += "Music startup diagnostics (${sessions.size} of 20 retained; 30-day age limit)"
        if (sessions.isEmpty()) {
            lines += "  No startup records retained yet."
            return lines
        }
        lines += "  " + heading(0, sessions.size)
        fields(sessions, 0).drop(1).forEach { (k, v) -> lines += "  $k: $v" }
        lines += "Recent music startups (newest first):"
        sessions.forEachIndexed { i, s -> lines += "  ${i + 1}. ${compactLine(s)}" }
        return lines
    }
}
