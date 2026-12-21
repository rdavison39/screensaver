package ca.thedavisons.screensaver

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

internal enum class MediaKind(val wire: String, val label: String) {
    PHOTO("photo", "Photo"), VIDEO("video", "Video");
    companion object { fun from(s: String?) = entries.firstOrNull { it.wire == s } ?: PHOTO }
}

internal enum class PresentationMode(val wire: String, val label: String) {
    AUTOMATIC("automatic", "Automatic"),
    OFFLINE("offline", "Offline cache"),
    MANUAL_NEXT("manual_next", "Manual - next (remote)"),
    MANUAL_PREVIOUS("manual_previous", "Manual - previous (remote)"),
    HISTORY_REPLAY("history_replay", "Manual - history replay"),
    FORCED_VIDEO("forced_video", "Manual - play video"),
    CONTINUOUS_TEST("continuous_test", "Continuous test"),
    SUITE_TEST("suite_test", "Suite test");
    companion object { fun from(s: String?) = entries.firstOrNull { it.wire == s } ?: AUTOMATIC }
}

internal enum class PhotoRepeat(val wire: String, val label: String) {
    NEW_IN_CYCLE("new_in_cycle", "New in cycle"),
    CROSS_CYCLE("cross_cycle_repeat", "Cross-cycle repeat"),
    SAME_CYCLE_AUTOMATIC("same_cycle_repeat_automatic", "Same-cycle repeat (automatic)"),
    SAME_CYCLE_OFFLINE("same_cycle_repeat_offline", "Same-cycle repeat (offline)"),
    UNKNOWN("unknown", "Unknown - not tracked in this mode"),
    NOT_APPLICABLE("not_applicable", "Not applicable");
    companion object { fun from(s: String?) = entries.firstOrNull { it.wire == s } ?: UNKNOWN }
}

internal enum class VideoAssetClass(val wire: String, val label: String) {
    NEW_ASSET_IN_CYCLE("new_asset_in_cycle", "New video in cycle"),
    CROSS_CYCLE_ASSET_REPEAT("cross_cycle_asset_repeat", "Cross-cycle video asset repeat"),
    SAME_CYCLE_ASSET_REPEAT("same_cycle_asset_repeat", "Same-cycle video asset repeat"),
    UNKNOWN("unknown", "Unknown - not tracked"),
    NOT_APPLICABLE("not_applicable", "Not applicable");
    companion object { fun from(s: String?) = entries.firstOrNull { it.wire == s } ?: UNKNOWN }
}

internal enum class VideoFootageClass(val wire: String, val label: String) {
    FIRST_FOOTAGE("first_footage", "First measured footage"),
    NEW_FOOTAGE("new_footage", "Previously unseen footage of a shown video"),
    PARTIAL_OVERLAP("partial_overlap", "Partly overlapping footage"),
    REPEATED_FOOTAGE("repeated_footage", "Repeated footage (same range)"),
    UNMEASURED("unmeasured", "Footage range unmeasured"),
    NOT_APPLICABLE("not_applicable", "Not applicable");
    companion object { fun from(s: String?) = entries.firstOrNull { it.wire == s } ?: NOT_APPLICABLE }
}

/** One presentation in the bounded recent-media history (app-private; ids truncated in output). */
internal data class RecentMediaEntry(
    val at: Long, val kind: MediaKind, val assetId: String, val scope: String? = null,
    val mode: PresentationMode, val counted: Boolean, val companion: Boolean = false,
    val companionOf: String? = null, val cycle: Int? = null,
    val photoRepeat: PhotoRepeat = PhotoRepeat.NOT_APPLICABLE,
    val videoAsset: VideoAssetClass = VideoAssetClass.NOT_APPLICABLE,
    val videoFootage: VideoFootageClass = VideoFootageClass.NOT_APPLICABLE,
    val segmentStartMs: Long? = null, val segmentEndMs: Long? = null, val sourceDurationMs: Long? = null,
    val priorCoveredMs: Long? = null, val overlapMs: Long? = null, val coverageAfterMs: Long? = null,
    val sourceObserved: Boolean? = null, val fallback: Boolean = false, val replay: Boolean = false,
    val previousAt: Long? = null, val previousCycle: Int? = null, val previousCount: Int = 0,
    val eventId: String = UUID.randomUUID().toString(), val sequence: Long = 0L
)

/** Pure presentation classification helpers (used by presentation hooks and tests). */
internal object MediaClassification {
    fun smartPhoto(display: SmartDisplay, companion: Boolean): PhotoRepeat = when {
        display.offlineRepeat -> PhotoRepeat.SAME_CYCLE_OFFLINE
        display.prematureRepeat -> PhotoRepeat.SAME_CYCLE_AUTOMATIC
        display.previouslyExposed -> PhotoRepeat.CROSS_CYCLE
        else -> PhotoRepeat.NEW_IN_CYCLE
    }

    fun shufflePhoto(offline: Boolean, previouslyUsedInCycle: Boolean, tracked: Boolean,
                     cycle: Int = 1): PhotoRepeat = when {
        !tracked -> PhotoRepeat.NOT_APPLICABLE
        offline && previouslyUsedInCycle -> PhotoRepeat.SAME_CYCLE_OFFLINE
        previouslyUsedInCycle -> PhotoRepeat.SAME_CYCLE_AUTOMATIC
        cycle > 1 -> PhotoRepeat.UNKNOWN // promoted to cross-cycle only with retained prior evidence
        else -> PhotoRepeat.NEW_IN_CYCLE
    }

    data class VideoClassification(
        val asset: VideoAssetClass, val footage: VideoFootageClass,
        val overlapMs: Long?, val priorCoveredMs: Long?, val coverageAfterMs: Long?
    )

    fun video(rotationConsulted: Boolean, assetSeenInCycleBefore: Boolean, assetEverSeenBefore: Boolean,
              newCycle: Boolean, source: SourceSpan?, prior: List<SourceSpan>, cycleNumber: Int = 1): VideoClassification {
        val asset = when {
            !rotationConsulted -> VideoAssetClass.UNKNOWN
            !assetEverSeenBefore && (newCycle || cycleNumber > 1) -> VideoAssetClass.UNKNOWN
            !assetEverSeenBefore -> VideoAssetClass.NEW_ASSET_IN_CYCLE
            !assetSeenInCycleBefore || newCycle -> VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT
            else -> VideoAssetClass.SAME_CYCLE_ASSET_REPEAT
        }
        if (source == null || source.length <= 0L) {
            return VideoClassification(asset, VideoFootageClass.UNMEASURED, null, null, null)
        }
        val merged = mergeSourceSpans(prior)
        val priorCovered = merged.sumOf { it.length }
        if (merged.isEmpty()) {
            return VideoClassification(asset, VideoFootageClass.FIRST_FOOTAGE, 0L, 0L, source.length)
        }
        val overlap = merged.sumOf { span ->
            val start = maxOf(span.start, source.start)
            val end = minOf(span.end, source.end)
            (end - start).coerceAtLeast(0L)
        }.coerceAtMost(source.length)
        val footage = when {
            overlap >= source.length -> VideoFootageClass.REPEATED_FOOTAGE
            overlap > 0L -> VideoFootageClass.PARTIAL_OVERLAP
            else -> VideoFootageClass.NEW_FOOTAGE
        }
        return VideoClassification(asset, footage, overlap, priorCovered, priorCovered + (source.length - overlap))
    }
}

/** Cumulative counters survive history expiry and are stored separately from entries. */
internal data class CumulativeMediaStats(
    val schema: Int = 2, val firstAt: Long? = null, val updatedAt: Long? = null,
    val firstPhotoAt: Long? = null, val firstVideoAt: Long? = null,
    val lastSequence: Long = 0, val complete: Boolean = true,
    val presentations: Long = 0,
    val photoCounted: Long = 0, val photoNewInCycle: Long = 0, val photoCrossCycleRepeats: Long = 0,
    val photoSameCycleAutomaticRepeats: Long = 0, val photoSameCycleOfflineRepeats: Long = 0,
    val photoUnknownRepeatClass: Long = 0, val photoCompanionDisplays: Long = 0,
    val photoManualRecorded: Long = 0, val photoOfflineCounted: Long = 0, val photoNotCounted: Long = 0,
    val photoHistoryReplaysNotCounted: Long = 0,
    val videoCounted: Long = 0, val videoNewAssetInCycle: Long = 0, val videoCrossCycleAssetRepeats: Long = 0,
    val videoSameCycleAssetRepeats: Long = 0, val videoUnknownAssetClass: Long = 0,
    val videoFirstFootage: Long = 0, val videoNewFootage: Long = 0, val videoPartialOverlap: Long = 0,
    val videoRepeatedFootage: Long = 0, val videoUnmeasuredFootage: Long = 0,
    val videoForcedNotCounted: Long = 0, val videoTestNotCounted: Long = 0, val videoHistoryReplaysNotCounted: Long = 0,
    val notCounted: Long = 0
) {
    val photoSameCycleClassified: Long get() = photoSameCycleAutomaticRepeats + photoSameCycleOfflineRepeats
    val photoClassifiedTotal: Long get() = photoNewInCycle + photoCrossCycleRepeats + photoSameCycleClassified + photoUnknownRepeatClass
    val videoFootageClassified: Long get() =
        videoFirstFootage + videoNewFootage + videoPartialOverlap + videoRepeatedFootage + videoUnmeasuredFootage

    fun add(entry: RecentMediaEntry, now: Long): CumulativeMediaStats {
        var next = copy(presentations = presentations + 1, firstAt = firstAt ?: entry.at, updatedAt = now,
            firstPhotoAt = if (entry.kind == MediaKind.PHOTO && entry.counted) firstPhotoAt ?: entry.at else firstPhotoAt,
            firstVideoAt = if (entry.kind == MediaKind.VIDEO && entry.counted) firstVideoAt ?: entry.at else firstVideoAt,
            lastSequence = maxOf(lastSequence, entry.sequence))
        if (entry.kind == MediaKind.PHOTO) {
            if (!entry.counted) {
                next = next.copy(photoNotCounted = photoNotCounted + 1, notCounted = notCounted + 1,
                    photoHistoryReplaysNotCounted = photoHistoryReplaysNotCounted +
                        if (entry.mode == PresentationMode.HISTORY_REPLAY) 1 else 0)
            } else {
                next = next.copy(photoCounted = photoCounted + 1,
                    photoCompanionDisplays = photoCompanionDisplays + if (entry.companion) 1 else 0,
                    photoOfflineCounted = photoOfflineCounted + if (entry.mode == PresentationMode.OFFLINE) 1 else 0,
                    photoManualRecorded = photoManualRecorded +
                        if (entry.mode == PresentationMode.MANUAL_NEXT || entry.mode == PresentationMode.MANUAL_PREVIOUS) 1 else 0)
                next = when (entry.photoRepeat) {
                    PhotoRepeat.NEW_IN_CYCLE -> next.copy(photoNewInCycle = next.photoNewInCycle + 1)
                    PhotoRepeat.CROSS_CYCLE -> next.copy(photoCrossCycleRepeats = next.photoCrossCycleRepeats + 1)
                    PhotoRepeat.SAME_CYCLE_AUTOMATIC -> next.copy(photoSameCycleAutomaticRepeats = next.photoSameCycleAutomaticRepeats + 1)
                    PhotoRepeat.SAME_CYCLE_OFFLINE -> next.copy(photoSameCycleOfflineRepeats = next.photoSameCycleOfflineRepeats + 1)
                    PhotoRepeat.UNKNOWN -> next.copy(photoUnknownRepeatClass = next.photoUnknownRepeatClass + 1)
                    PhotoRepeat.NOT_APPLICABLE -> next
                }
            }
        } else {
            if (entry.counted) {
                next = next.copy(videoCounted = videoCounted + 1)
                next = when (entry.videoAsset) {
                    VideoAssetClass.NEW_ASSET_IN_CYCLE -> next.copy(videoNewAssetInCycle = next.videoNewAssetInCycle + 1)
                    VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT -> next.copy(videoCrossCycleAssetRepeats = next.videoCrossCycleAssetRepeats + 1)
                    VideoAssetClass.SAME_CYCLE_ASSET_REPEAT -> next.copy(videoSameCycleAssetRepeats = next.videoSameCycleAssetRepeats + 1)
                    else -> next.copy(videoUnknownAssetClass = next.videoUnknownAssetClass + 1)
                }
                next = when (entry.videoFootage) {
                    VideoFootageClass.FIRST_FOOTAGE -> next.copy(videoFirstFootage = next.videoFirstFootage + 1)
                    VideoFootageClass.NEW_FOOTAGE -> next.copy(videoNewFootage = next.videoNewFootage + 1)
                    VideoFootageClass.PARTIAL_OVERLAP -> next.copy(videoPartialOverlap = next.videoPartialOverlap + 1)
                    VideoFootageClass.REPEATED_FOOTAGE -> next.copy(videoRepeatedFootage = next.videoRepeatedFootage + 1)
                    VideoFootageClass.UNMEASURED -> next.copy(videoUnmeasuredFootage = next.videoUnmeasuredFootage + 1)
                    VideoFootageClass.NOT_APPLICABLE -> next
                }
            } else {
                next = next.copy(notCounted = notCounted + 1)
                next = when (entry.mode) {
                    PresentationMode.FORCED_VIDEO -> next.copy(videoForcedNotCounted = next.videoForcedNotCounted + 1)
                    PresentationMode.CONTINUOUS_TEST, PresentationMode.SUITE_TEST -> next.copy(videoTestNotCounted = next.videoTestNotCounted + 1)
                    PresentationMode.HISTORY_REPLAY -> next.copy(videoHistoryReplaysNotCounted = next.videoHistoryReplaysNotCounted + 1)
                    else -> next
                }
            }
        }
        return next
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("s", schema); firstAt?.let { put("f", it) }; updatedAt?.let { put("u", it) }
        firstPhotoAt?.let { put("fp", it) }; firstVideoAt?.let { put("fv", it) }
        put("ls", lastSequence); put("ok", complete)
        put("p", presentations)
        put("pc", photoCounted); put("pn", photoNewInCycle); put("px", photoCrossCycleRepeats)
        put("pa", photoSameCycleAutomaticRepeats); put("po", photoSameCycleOfflineRepeats)
        put("pu", photoUnknownRepeatClass); put("pk", photoCompanionDisplays); put("pm", photoManualRecorded)
        put("pf", photoOfflineCounted); put("pnc", photoNotCounted); put("pr", photoHistoryReplaysNotCounted)
        put("vc", videoCounted); put("vn", videoNewAssetInCycle); put("vx", videoCrossCycleAssetRepeats)
        put("va", videoSameCycleAssetRepeats); put("vu", videoUnknownAssetClass)
        put("v1", videoFirstFootage); put("v2", videoNewFootage); put("v3", videoPartialOverlap)
        put("v4", videoRepeatedFootage); put("v5", videoUnmeasuredFootage)
        put("vf", videoForcedNotCounted); put("vt", videoTestNotCounted); put("vr", videoHistoryReplaysNotCounted)
        put("nc", notCounted)
    }

    companion object {
        fun fromJson(o: JSONObject?): CumulativeMediaStats {
            if (o == null) return CumulativeMediaStats()
            fun n(key: String): Long = o.optLong(key, 0L).coerceAtLeast(0L)
            fun t(key: String): Long? = if (o.has(key) && !o.isNull(key)) o.optLong(key).takeIf { it > 0L } else null
            return CumulativeMediaStats(
                schema = o.optInt("s", 1), firstAt = t("f"), updatedAt = t("u"),
                firstPhotoAt = t("fp"), firstVideoAt = t("fv"), lastSequence = n("ls"),
                complete = o.optBoolean("ok", true), presentations = n("p"),
                photoCounted = n("pc"), photoNewInCycle = n("pn"), photoCrossCycleRepeats = n("px"),
                photoSameCycleAutomaticRepeats = n("pa"), photoSameCycleOfflineRepeats = n("po"),
                photoUnknownRepeatClass = n("pu"), photoCompanionDisplays = n("pk"), photoManualRecorded = n("pm"),
                photoOfflineCounted = n("pf"), photoNotCounted = n("pnc"), photoHistoryReplaysNotCounted = n("pr"),
                videoCounted = n("vc"), videoNewAssetInCycle = n("vn"), videoCrossCycleAssetRepeats = n("vx"),
                videoSameCycleAssetRepeats = n("va"), videoUnknownAssetClass = n("vu"),
                videoFirstFootage = n("v1"), videoNewFootage = n("v2"), videoPartialOverlap = n("v3"),
                videoRepeatedFootage = n("v4"), videoUnmeasuredFootage = n("v5"),
                videoForcedNotCounted = n("vf"), videoTestNotCounted = n("vt"),
                videoHistoryReplaysNotCounted = n("vr"), notCounted = n("nc")
            )
        }
    }
}

/**
 * Append-only NDJSON history (500 presentations, 7 days, 256 KB cap) with atomic
 * compaction, plus a separate atomic cumulative-stats file so repeat statistics remain
 * meaningful after history entries expire. Reading never writes.
 */
internal class RecentMediaHistoryStore(
    private val directory: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val SCHEMA = 1
        const val FILE_NAME = "recent-media-history.ndjson"
        const val STATS_FILE_NAME = "recent-media-stats.json"
        const val MAX_ENTRIES = 500
        const val MAX_BYTES = 256 * 1024
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val EXPORT_ENTRIES = 20
        private const val futureToleranceMs = 5 * 60 * 1000L
    }

    private val file = File(directory, FILE_NAME)
    private val statsFile = File(directory, STATS_FILE_NAME)
    private var cache: MutableList<RecentMediaEntry>? = null
    private var loadedLength = -1L
    private var loadedModified = -1L
    private var diskLines = 0
    private var recoveredFromBackup = false
    private var historyFilePresent = false

    @Synchronized
    fun read(): List<RecentMediaEntry> {
        ensureLoaded()
        val now = clock()
        val cutoff = now - MAX_AGE_MS
        return cache!!.filter { it.at >= cutoff && it.at <= now + futureToleranceMs }
    }

    @Synchronized
    fun stats(): CumulativeMediaStats {
        ensureLoaded()
        val backup = File(directory, STATS_FILE_NAME + ".bak")
        val raw = sequenceOf(statsFile, backup, File(directory, STATS_FILE_NAME + ".bak2")).firstNotNullOfOrNull { candidate ->
            runCatching { CumulativeMediaStats.fromJson(JSONObject(candidate.readText(Charsets.UTF_8))) }.getOrNull()
        }
        val rows = cache.orEmpty().filter { it.sequence > 0 }.sortedBy { it.sequence }
        // Missing cumulative copies are only a reliable complete zero when no history file
        // exists at all. Once rows have expired (or history was ever persisted) the lost
        // counts cannot be reconstructed and must render as Unknown.
        var result = raw ?: CumulativeMediaStats(complete = !historyFilePresent && rows.isEmpty())
        var changed = false
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.sequence <= result.lastSequence || !seen.add(row.eventId)) continue
            if (row.sequence != result.lastSequence + 1) result = result.copy(complete = false)
            result = result.add(row, clock()); changed = true
        }
        if (changed) runCatching { writeAtomic(statsFile, result.toJson().toString()) }
        return result
    }

    @Synchronized
    fun append(entry: RecentMediaEntry): RecentMediaEntry {
        ensureLoaded()
        val now = clock()
        val list = cache!!
        if (recoveredFromBackup) {
            // The previous process stopped while replacing the NDJSON (for example between
            // moving the old target to .bak and renaming the compacted .tmp). Restore the
            // recovered entries into the target before appending so a later restart sees them.
            val restored = list.sortedBy { it.sequence }.joinToString("\n") { encodeEntry(it).toString() }
            runCatching {
                if (restored.isNotEmpty()) writeAtomic(file, restored + "\n")
                else if (!file.exists()) file.createNewFile()
            }
            recoveredFromBackup = false
            diskLines = list.size
            loadedLength = file.length()
            loadedModified = file.lastModified()
            historyFilePresent = true
        }
        val currentStats = stats()
        list.firstOrNull { it.eventId == entry.eventId }?.let { return it }
        val prior = list.firstOrNull { it.assetId == entry.assetId && it.kind == entry.kind }
        val priorCount = list.count { it.assetId == entry.assetId && it.kind == entry.kind }
        val supportedCrossCycle = entry.kind == MediaKind.PHOTO && entry.photoRepeat == PhotoRepeat.UNKNOWN &&
            entry.cycle != null && list.any { it.kind == MediaKind.PHOTO && it.assetId == entry.assetId &&
                it.scope == entry.scope && it.counted && it.cycle != null && it.cycle < entry.cycle }
        val stored = entry.copy(
            assetId = DiagnosticsSanitize.identifier(entry.assetId) ?: "invalid",
            scope = DiagnosticsSanitize.identifier(entry.scope),
            companionOf = DiagnosticsSanitize.identifier(entry.companionOf),
            previousAt = entry.previousAt ?: prior?.at,
            previousCycle = entry.previousCycle ?: prior?.cycle,
            previousCount = if (entry.previousCount > 0) entry.previousCount else priorCount.coerceAtMost(999),
            photoRepeat = if (supportedCrossCycle) PhotoRepeat.CROSS_CYCLE else entry.photoRepeat,
            sequence = currentStats.lastSequence + 1
        )
        val appended = runCatching {
            if (!directory.isDirectory) directory.mkdirs()
            FileOutputStream(file, true).use { out ->
                if (file.length() > 0L && file.inputStream().use { input -> input.skip(file.length() - 1); input.read() } != '\n'.code)
                    out.write('\n'.code)
                out.write((encodeEntry(stored).toString() + "\n").toByteArray(Charsets.UTF_8))
            }
            true
        }.getOrElse { false }
        if (!appended) return stored
        historyFilePresent = true
        list.add(0, stored)
        diskLines++
        val cutoff = now - MAX_AGE_MS
        list.removeAll { it.at < cutoff || it.at > now + futureToleranceMs }
        while (list.size > MAX_ENTRIES) list.removeAt(list.lastIndex)
        loadedLength = file.length()
        loadedModified = file.lastModified()
        runCatching {
            val next = currentStats.add(stored, now)
            writeAtomic(statsFile, next.toJson().toString())
        }
        if (diskLines > MAX_ENTRIES || file.length() > MAX_BYTES) runCatching { compact(now) }
        return stored
    }

    @Synchronized
    fun compactIfNeeded() {
        ensureLoaded()
        if (diskLines > MAX_ENTRIES || file.length() > MAX_BYTES) runCatching { compact(clock()) }
    }

    private fun compact(now: Long) {
        val list = cache ?: return
        val cutoff = now - MAX_AGE_MS
        val kept = list.filter { it.at >= cutoff && it.at <= now + futureToleranceMs }
            .sortedByDescending { it.at }.take(MAX_ENTRIES).toMutableList()
        var bytes = kept.sumOf { (encodeEntry(it).toString() + "\n").toByteArray(Charsets.UTF_8).size }
        while (kept.size > 1 && bytes > MAX_BYTES) {
            val removed = kept.removeAt(kept.lastIndex)
            bytes -= (encodeEntry(removed).toString() + "\n").toByteArray(Charsets.UTF_8).size
        }
        val text = buildString { kept.forEach { append(encodeEntry(it).toString()).append('\n') } }
        writeAtomic(file, text)
        recoveredFromBackup = false
        historyFilePresent = true
        list.clear(); list.addAll(kept)
        diskLines = kept.size
        loadedLength = file.length(); loadedModified = file.lastModified()
    }

    private fun ensureLoaded() {
        val exists = file.isFile
        val len = if (exists) file.length() else -1L
        val mod = if (exists) file.lastModified() else -1L
        if (cache != null && len == loadedLength && mod == loadedModified) return
        cache = loadEntries()
        loadedLength = len; loadedModified = mod
    }

    private fun loadEntries(): MutableList<RecentMediaEntry> {
        diskLines = 0
        recoveredFromBackup = false
        val now = clock()
        val cutoff = now - MAX_AGE_MS
        val candidates = listOf(
            file,
            File(directory, FILE_NAME + ".bak"),
            File(directory, FILE_NAME + ".bak2"),
            File(directory, FILE_NAME + ".tmp")
        )
        historyFilePresent = candidates.any { it.isFile }
        var chosen: File? = null
        var rawEntries: List<RecentMediaEntry> = emptyList()
        var chosenLines = 0
        for (candidate in candidates) {
            if (!candidate.isFile) continue
            val parsed = parseEntries(candidate) ?: continue
            if (parsed.first.isEmpty()) continue
            chosen = candidate
            rawEntries = parsed.first
            chosenLines = parsed.second
            break
        }
        if (chosen != null) {
            recoveredFromBackup = chosen != file
            diskLines = chosenLines
        }
        return rawEntries.filter { it.at >= cutoff && it.at <= now + futureToleranceMs }
            .sortedByDescending { it.at }
            .take(MAX_ENTRIES)
            .toMutableList()
    }

    /** Parses one NDJSON candidate, returning null only when it cannot be read. */
    private fun parseEntries(candidate: File): Pair<List<RecentMediaEntry>, Int>? = runCatching {
        val entries = mutableListOf<RecentMediaEntry>()
        var lines = 0
        candidate.forEachLine(Charsets.UTF_8) { line ->
            lines++
            if (line.isBlank()) return@forEachLine
            runCatching { JSONObject(line) }.getOrNull()?.let(::decodeEntry)?.let { entries += it }
        }
        entries to lines
    }.getOrNull()

    private fun writeAtomic(target: File, text: String) {
        val parent = target.parentFile
        if (parent != null && !parent.isDirectory) parent.mkdirs()
        val temp = File(parent, target.name + ".tmp")
        FileOutputStream(temp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.fd.sync() }
        val backup = File(parent, target.name + ".bak")
        val older = File(parent, target.name + ".bak2")
        if (target.isFile) {
            if (backup.isFile) {
                if (older.exists() && !older.delete()) error("Could not rotate diagnostic backup")
                if (!backup.renameTo(older)) error("Could not rotate diagnostic backup")
            }
            if (!target.renameTo(backup)) {
                if (older.isFile) older.renameTo(backup)
                error("Could not preserve previous diagnostic file")
            }
        }
        if (!temp.renameTo(target)) {
            if (backup.isFile) backup.renameTo(target)
            error("Could not replace diagnostic file")
        }
    }

    private fun encodeEntry(e: RecentMediaEntry): JSONObject = JSONObject().apply {
        put("at", e.at); put("k", e.kind.wire); put("a", e.assetId)
        put("eid", e.eventId); put("seq", e.sequence)
        e.scope?.let { put("sc", it) }
        put("m", e.mode.wire); put("c", e.counted)
        if (e.companion) put("cp", true)
        e.companionOf?.let { put("co", it) }
        e.cycle?.let { put("cy", it) }
        if (e.photoRepeat != PhotoRepeat.NOT_APPLICABLE) put("pr", e.photoRepeat.wire)
        if (e.videoAsset != VideoAssetClass.NOT_APPLICABLE) put("va", e.videoAsset.wire)
        if (e.videoFootage != VideoFootageClass.NOT_APPLICABLE) put("vf", e.videoFootage.wire)
        e.segmentStartMs?.let { put("s0", it) }; e.segmentEndMs?.let { put("s1", it) }
        e.sourceDurationMs?.let { put("sd", it) }; e.priorCoveredMs?.let { put("pc", it) }
        e.overlapMs?.let { put("ov", it) }; e.coverageAfterMs?.let { put("ca", it) }
        e.sourceObserved?.let { put("so", it) }
        if (e.fallback) put("fb", true)
        if (e.replay) put("rp", true)
        e.previousAt?.let { put("pat", it) }; e.previousCycle?.let { put("pcy", it) }
        if (e.previousCount > 0) put("pct", e.previousCount)
    }

    private fun decodeEntry(o: JSONObject): RecentMediaEntry? {
        val asset = DiagnosticsSanitize.identifier(o.optString("a")) ?: return null
        val at = o.optLong("at", 0L)
        if (at <= 0L) return null
        fun long(key: String): Long? = if (o.has(key) && !o.isNull(key)) o.optLong(key) else null
        fun int(key: String): Int? = if (o.has(key) && !o.isNull(key)) o.optInt(key) else null
        fun bool(key: String): Boolean? = if (o.has(key) && !o.isNull(key)) o.optBoolean(key) else null
        return RecentMediaEntry(
            at = at, kind = MediaKind.from(o.optString("k")), assetId = asset,
            scope = DiagnosticsSanitize.identifier(o.optString("sc").takeIf { o.has("sc") }),
            mode = PresentationMode.from(o.optString("m")), counted = o.optBoolean("c", false),
            companion = o.optBoolean("cp", false),
            companionOf = DiagnosticsSanitize.identifier(o.optString("co").takeIf { o.has("co") }),
            cycle = int("cy"), photoRepeat = PhotoRepeat.from(o.optString("pr")),
            videoAsset = VideoAssetClass.from(o.optString("va")),
            videoFootage = VideoFootageClass.from(o.optString("vf")),
            segmentStartMs = long("s0"), segmentEndMs = long("s1"), sourceDurationMs = long("sd"),
            priorCoveredMs = long("pc"), overlapMs = long("ov"), coverageAfterMs = long("ca"),
            sourceObserved = bool("so"), fallback = o.optBoolean("fb", false), replay = o.optBoolean("rp", false),
            previousAt = long("pat"), previousCycle = int("pcy"), previousCount = o.optInt("pct", 0).coerceAtLeast(0),
            eventId = DiagnosticsSanitize.identifier(o.optString("eid")) ?: "legacy-${at}-${asset}",
            sequence = o.optLong("seq", 0L).coerceAtLeast(0L)
        )
    }
}

/** Formatting shared by System Health and the diagnostic export (ids are truncated). */
internal object RecentMediaDiagnostics {
    fun percentText(count: Long, total: Long): String =
        if (total <= 0L) "Unavailable - no counted presentations"
        else String.format(Locale.ROOT, "%.1f%%", 100.0 * count / total)

    fun countPercent(count: Long, total: Long): String = "$count of $total (${percentText(count, total)})"

    fun mediaLabel(entry: RecentMediaEntry): String =
        (if (entry.kind == MediaKind.PHOTO) "Photo " else "Video ") + DiagnosticsSanitize.shortId(entry.assetId)

    fun classificationLabel(entry: RecentMediaEntry): String = when (entry.kind) {
        MediaKind.PHOTO -> entry.photoRepeat.label + (if (entry.companion) " - companion display" else "")
        MediaKind.VIDEO -> entry.videoAsset.label + " - " + entry.videoFootage.label
    }

    fun isSameCycleRepeat(entry: RecentMediaEntry): Boolean =
        entry.kind == MediaKind.PHOTO && entry.photoRepeat in setOf(PhotoRepeat.SAME_CYCLE_AUTOMATIC, PhotoRepeat.SAME_CYCLE_OFFLINE) ||
            entry.kind == MediaKind.VIDEO && entry.videoAsset == VideoAssetClass.SAME_CYCLE_ASSET_REPEAT

    fun isCrossCycleRepeat(entry: RecentMediaEntry): Boolean =
        entry.kind == MediaKind.PHOTO && entry.photoRepeat == PhotoRepeat.CROSS_CYCLE ||
            entry.kind == MediaKind.VIDEO && entry.videoAsset == VideoAssetClass.CROSS_CYCLE_ASSET_REPEAT

    fun isRepeatedFootage(entry: RecentMediaEntry): Boolean =
        entry.kind == MediaKind.VIDEO && entry.videoFootage in setOf(VideoFootageClass.REPEATED_FOOTAGE, VideoFootageClass.PARTIAL_OVERLAP)

    private fun seconds(ms: Long?): String =
        if (ms == null) "Unavailable" else String.format(Locale.ROOT, "%.1f s", ms / 1000.0)

    private fun previousText(e: RecentMediaEntry): String {
        val parts = mutableListOf<String>()
        e.previousAt?.let { parts += DiagnosticTime.format(it) }
        e.previousCycle?.let { parts += "cycle $it" }
        if (e.previousCount > 0) parts += "${e.previousCount} earlier retained"
        return if (parts.isEmpty()) "Not in retained history (7-day / 500-entry window)"
        else "Previous: " + parts.joinToString(" - ")
    }

    fun fields(entries: List<RecentMediaEntry>, index: Int = 0): List<Pair<String, String>> {
        val e = entries.getOrNull(index) ?: return listOf(
            "Selected presentation" to "No recent presentations recorded yet.",
            "History window" to "Last 500 presentations, 7 days, 256 KB cap"
        )
        val rows = mutableListOf<Pair<String, String>>()
        rows += "Selected presentation" to (DiagnosticTime.format(e.at) + " - record ${index + 1} of ${entries.size} retained")
        rows += "Media" to (mediaLabel(e) + " - " + e.kind.label)
        rows += "Asset id (truncated)" to DiagnosticsSanitize.shortId(e.assetId)
        rows += "Presentation mode" to e.mode.label
        rows += "Recorded in rotation" to if (e.counted) "Yes - recorded in rotation accounting"
            else "No - does not change rotation history"
        rows += "Rotation cycle" to (e.cycle?.toString() ?: "Not applicable")
        rows += "Classification" to classificationLabel(e)
        rows += "Companion display" to if (e.companion) "Yes - paired with " + DiagnosticsSanitize.shortId(e.companionOf)
            else "No"
        if (e.kind == MediaKind.VIDEO) {
            rows += "Video asset classification" to e.videoAsset.label
            rows += "Footage classification" to e.videoFootage.label
            rows += "Segment start" to seconds(e.segmentStartMs)
            rows += "Segment end" to seconds(e.segmentEndMs)
            rows += "Source duration" to seconds(e.sourceDurationMs)
            rows += "Previously covered footage" to seconds(e.priorCoveredMs)
            rows += "Overlap with prior footage" to seconds(e.overlapMs)
            rows += "Coverage after presentation" to seconds(e.coverageAfterMs)
            rows += "Measured source range" to when (e.sourceObserved) {
                true -> "Observed"; false -> "Unavailable - source range not measured"; null -> "Unknown"
            }
            if (e.fallback) rows += "Fallback presentation" to "Yes"
            if (e.replay) rows += "Replay" to "Yes"
        } else {
            rows += "Photo repeat classification" to e.photoRepeat.label
        }
        rows += "Previous presentation" to previousText(e)
        rows += "Thumbnail" to if (e.kind == MediaKind.VIDEO) "Type badge only - no local video poster is stored"
            else "Local cached photo only when present; no Immich request is made"
        rows += "History limits" to "500 presentations, 7 days, 256 KB; cumulative repeat counters are stored separately"
        return rows
    }

    fun compactLine(e: RecentMediaEntry): String {
        val counted = if (e.counted) "counted" else "not counted"
        val cycle = e.cycle?.let { " - cycle $it" } ?: ""
        val extra = if (e.kind == MediaKind.VIDEO) {
            " - segment " + seconds(e.segmentStartMs) + " to " + seconds(e.segmentEndMs) +
                " - overlap " + seconds(e.overlapMs) + " - " + e.videoAsset.label + " / " + e.videoFootage.label
        } else " - " + classificationLabel(e)
        return DiagnosticTime.format(e.at) + " - " + (if (e.kind == MediaKind.PHOTO) "Photo " else "Video ") +
            DiagnosticsSanitize.shortId(e.assetId) + " - " + e.mode.label + " - $counted$cycle$extra"
    }

    fun exportLines(entries: List<RecentMediaEntry>, limit: Int = RecentMediaHistoryStore.EXPORT_ENTRIES): List<String> {
        val lines = mutableListOf<String>()
        val shown = entries.take(limit.coerceAtLeast(0))
        lines += "Recent media history (${entries.size} retained of 500; 7-day limit; showing latest ${shown.size})"
        if (entries.isEmpty()) {
            lines += "  No recent presentations recorded yet."
            return lines
        }
        lines += "  Selected presentation (most recent)"
        fields(entries, 0).drop(1).forEach { (k, v) -> lines += "  $k: $v" }
        lines += "Recent presentations (newest first):"
        shown.forEachIndexed { i, e -> lines += "  ${i + 1}. ${compactLine(e)}" }
        return lines
    }
}
