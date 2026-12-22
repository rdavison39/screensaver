package ca.thedavisons.screensaver

import java.util.Locale

internal enum class PhotoRotationMode(val label: String) {
    SMART("Smart Rotation"), SHUFFLE("Standard shuffle"), FIXED("Fixed order")
}

internal data class DuplicateGroupSummary(val groups: Int, val eligibleAssets: Int, val metadataAvailable: Boolean)

internal data class PhotoRotationSnapshot(
    val mode: PhotoRotationMode,
    val inventoryEligible: Int? = null, val inventorySavedAt: Long? = null,
    val cycleNumber: Int? = null, val uniqueInCycle: Int? = null, val remainingInCycle: Int? = null,
    val completionPercent: Double? = null,
    val presentationsSinceR5: Long? = null, val lifetimeUniqueDisplayed: Long? = null,
    val eligibleShownAtLeastOnce: Int? = null,
    val sameCycleAutomaticSinceR5: Long? = null, val sameCycleOfflineSinceR5: Long? = null,
    val metricsRepeatedSinceR5: Long? = null, val pairedDisplaysSinceR5: Long? = null,
    val duplicateWindowShort: Long? = null, val duplicateWindowLong: Long? = null,
    val eventCooldownOverrides: Long? = null, val frequencyOverrides: Long? = null,
    val offlineDisplaysSinceR5: Long? = null,
    val parentEvents: Int? = null, val childGroups: Int? = null, val eventCoveragePercent: Double? = null,
    val duplicateGroups: DuplicateGroupSummary? = null,
    val metadataCheckedAt: Long? = null, val metadataFullAt: Long? = null,
    val unavailableReason: String? = null
)

internal data class VideoRotationSnapshot(
    val configured: Boolean = false,
    val discovered: Int? = null, val qualified: Int? = null, val pending: Int? = null, val excluded: Int? = null,
    val inventoryAt: Long? = null, val rotationUpdatedAt: Long? = null, val completeInventory: Boolean? = null,
    val cycleNumber: Int? = null, val persistedSeen: Int? = null, val presentedInCycle: Int? = null,
    val remainingInCycle: Int? = null, val completionPercent: Double? = null,
    val unavailable: Int? = null, val deferredActive: Int? = null, val deferredStored: Int? = null,
    val quarantineActive: Int? = null, val quarantineStored: Int? = null,
    val footageAssets: Int? = null, val footageIntervals: Int? = null, val footageMs: Long? = null,
    val recentAssets: Int? = null,
    val opportunitiesPlayed: Long? = null, val opportunitiesDeferred: Long? = null,
    val opportunitiesFailed: Long? = null, val opportunityPending: Boolean? = null,
    val sessionAvailable: Boolean = false, val sessionAttempts: Int? = null, val sessionDecoderReady: Int? = null,
    val sessionComplete: Int? = null, val sessionPartial: Int? = null, val sessionUnknown: Int? = null,
    val sessionFallback: Int? = null, val preparationReasons: Map<String, Int>? = null,
    val reserveReady: Int? = null, val reservePreparing: Int? = null,
    val substitutions: Int? = null, val relocations: Int? = null,
    val persistedStateAvailable: Boolean = false
)

internal data class RotationDiagnosticsSnapshot(
    val photo: PhotoRotationSnapshot?, val video: VideoRotationSnapshot, val capturedAt: Long
)

internal object RotationDiagnostics {
    private fun pct(count: Long, total: Long): String =
        if (total <= 0L) "Unavailable - no counted presentations" else String.format(Locale.ROOT, "%.1f%%", 100.0 * count / total)

    private fun countOf(count: Long, total: Long, period: String): String =
        if (period.startsWith("Unknown")) period else
            "$count of $total counted presentations $period (${pct(count, total)})"

    private fun age(now: Long, at: Long?): String {
        if (at == null) return "Unavailable"
        val delta = (now - at).coerceAtLeast(0L) / 60000L
        return when {
            delta < 1 -> "just now"
            delta < 60 -> "$delta min ago"
            delta < 1440 -> "${delta / 60} h ago"
            else -> "${delta / 1440} day(s) ago"
        }
    }

    fun photoFields(p: PhotoRotationSnapshot?, stats: CumulativeMediaStats, now: Long): Map<String, String> {
        val rows = linkedMapOf<String, String>()
        if (p == null) {
            rows["Photo rotation"] = "Unknown - refresh to read rotation diagnostics"
            return rows
        }
        rows["Rotation mode"] = p.mode.label
        rows["Total eligible photographs"] = p.inventoryEligible?.toString() ?: "Unknown - no inventory snapshot"
        rows["Inventory snapshot"] = p.inventorySavedAt?.let { DiagnosticTime.format(it) + " (" + age(now, it) + ")" } ?: "Unavailable"
        val cycle = p.cycleNumber; val seen = p.uniqueInCycle; val eligible = p.inventoryEligible
        if (cycle != null && seen != null && eligible != null && eligible > 0) {
            rows["Photo rotation · cycle $cycle"] = "$seen of $eligible"
            rows["Photos remaining in current inventory"] = (p.remainingInCycle ?: (eligible - seen).coerceAtLeast(0)).toString()
            rows["Rotation progress"] = "$seen of $eligible"
        } else {
            rows["Photo rotation · current cycle"] = cycle?.let { "Cycle $it - eligible count Unknown" }
                ?: (p.unavailableReason ?: if (p.mode == PhotoRotationMode.FIXED) "Unavailable - fixed order keeps no rotation history"
                    else "Unavailable - no rotation history for this mode")
        }
        rows["Cycle completion"] = p.completionPercent?.let { String.format(Locale.ROOT, "%.1f%% of eligible", it) }
            ?: "Unknown - requires current inventory and rotation state"
        rows["Remaining unseen this cycle"] = p.remainingInCycle?.toString() ?: "Unknown - requires current inventory"
        val totalR5 = p.presentationsSinceR5
        if (p.sameCycleAutomaticSinceR5 != null && totalR5 != null) {
            rows["Unexpected automatic same-cycle repeats (Smart Rotation, since R5)"] =
                "${p.sameCycleAutomaticSinceR5} of $totalR5 recorded presentations (${pct(p.sameCycleAutomaticSinceR5, totalR5)})"
            rows["Offline same-cycle repeats (since R5)"] =
                "${p.sameCycleOfflineSinceR5 ?: 0} of $totalR5 recorded presentations (${pct(p.sameCycleOfflineSinceR5 ?: 0, totalR5)})"
        } else {
            rows["Unexpected automatic same-cycle repeats (since R5)"] =
                "Unavailable - this rotation mode keeps no same-cycle repeat counter"
            rows["Offline same-cycle repeats (since R5)"] = "Unavailable - not counted in this mode"
        }
        val period = if (!stats.complete) "Unknown - cumulative history incomplete" else
            stats.firstPhotoAt?.let { "since " + DiagnosticTime.format(it) } ?: "since first counted photo presentation (none yet)"
        val classified = stats.photoCounted
        rows["Cross-cycle repeats (R6-R11 history)"] = countOf(stats.photoCrossCycleRepeats, classified, period)
        rows["Same-cycle repeats (R6-R11 history)"] =
            "${stats.photoSameCycleAutomaticRepeats} automatic + ${stats.photoSameCycleOfflineRepeats} offline of $classified counted presentations $period (${pct(stats.photoSameCycleClassified, classified)})"
        rows["Unexpected same-cycle automatic repeats (R6-R11 history)"] =
            countOf(stats.photoSameCycleAutomaticRepeats, classified, period)
        rows["Photo presentations classified (R6-R11 history)"] =
            "new in cycle ${stats.photoNewInCycle} - cross-cycle ${stats.photoCrossCycleRepeats} - same-cycle ${stats.photoSameCycleClassified} - unknown ${stats.photoUnknownRepeatClass} - of $classified counted $period"
        rows["Manual photo presentations recorded (R6-R11 history)"] = countOf(stats.photoManualRecorded, classified, period)
        rows["Companion displays (R6-R11 history)"] = countOf(stats.photoCompanionDisplays, classified, period)
        rows["History replays not counted (R6-R11 history)"] = stats.photoHistoryReplaysNotCounted.toString()

        rows["Repeated exposures, lifetime (Smart Rotation, since R5)"] = p.metricsRepeatedSinceR5?.toString()
            ?: "Unavailable - not counted in this mode"
        rows["Duplicate-window repeats short/configured (since R5)"] =
            if (p.duplicateWindowShort != null && p.duplicateWindowLong != null) "${p.duplicateWindowShort} / ${p.duplicateWindowLong}"
            else "Unavailable - Immich duplicate metadata is not collected in this mode"
        rows["Event cooldown/frequency overrides (since R5)"] =
            if (p.eventCooldownOverrides != null && p.frequencyOverrides != null) "${p.eventCooldownOverrides} / ${p.frequencyOverrides}"
            else "Not applicable - Smart Rotation is off"
        rows["Paired companion displays (since R5)"] = p.pairedDisplaysSinceR5?.toString() ?: "Unavailable - not counted in this mode"
        rows["Offline displays (since R5)"] = p.offlineDisplaysSinceR5?.toString() ?: "Unavailable - not counted in this mode"
        rows["Total presentations (since R5)"] = totalR5?.toString() ?: "Unavailable - not counted in this mode"
        rows["Lifetime unique displayed (Smart Rotation, since R5)"] = p.lifetimeUniqueDisplayed?.toString()
            ?: "Unavailable - this rotation mode keeps no exposure history"
        rows["Eligible photos shown at least once"] = p.eligibleShownAtLeastOnce?.let { "$it of ${p.inventoryEligible}" }
            ?: "Unavailable - requires inventory and Smart Rotation exposure history"
        rows["Parent events / child groups"] = if (p.parentEvents != null && p.childGroups != null) "${p.parentEvents} / ${p.childGroups}"
            else if (p.mode == PhotoRotationMode.SMART) "Unknown - requires current inventory" else "Not applicable - Smart Rotation is off"
        rows["Event coverage (since R5)"] = p.eventCoveragePercent?.let { String.format(Locale.ROOT, "%.1f%%", it) }
            ?: if (p.mode == PhotoRotationMode.SMART) "Unknown - requires current inventory and Smart exposure history" else "Unavailable"
        rows["Immich duplicate groups"] = p.duplicateGroups?.let { d ->
            if (!d.metadataAvailable) "Unavailable - Smart Rotation metadata enrichment has not run"
            else "${d.groups} group(s); ${d.eligibleAssets} eligible asset(s) share an Immich duplicateId (Immich duplicate detection, not visual similarity)"
        } ?: "Unavailable - Immich duplicate metadata is not collected in this mode"
        rows["Visually similar groups"] = "Unavailable - no image comparison or visual-similarity metadata is stored"
        rows["Smart metadata last refresh"] = p.metadataCheckedAt?.let { checked ->
            "Checked " + DiagnosticTime.format(checked) + " - last full " + (p.metadataFullAt?.let { DiagnosticTime.format(it) } ?: "Unavailable")
        } ?: "Not applicable - Smart Rotation metadata is not used in this mode"
        rows["Accounting periods"] = "Smart Rotation counters accumulate since R5 with recorded presentations as denominator; R6-R11 classified counters accumulate from their first recorded presentation and survive history expiry."
        if (!stats.complete) rows.keys.filter { it.contains("(R6-R11 history)") }.forEach {
            rows[it] = "Unknown - cumulative statistics could not be fully recovered"
        }
        return rows
    }

    fun videoFields(v: VideoRotationSnapshot?, stats: CumulativeMediaStats, now: Long): Map<String, String> {
        val rows = linkedMapOf<String, String>()
        if (v == null || !v.configured) {
            rows["Video rotation"] = "Not configured for this source"
            rows["Video rotation state"] = "Select a video source to collect rotation diagnostics"
            return rows
        }
        val unknown = "Unknown - no verified inventory in this process"
        rows["Total discovered videos"] = v.discovered?.toString() ?: unknown
        rows["Duration-qualified videos"] = v.qualified?.toString() ?: unknown
        rows["Duration checks pending"] = v.pending?.toString() ?: unknown
        rows["Excluded (short or incompatible)"] = v.excluded?.toString() ?: unknown
        val cycle = v.cycleNumber
        rows["Current cycle"] = cycle?.toString() ?: "Unavailable - no stored rotation state"
        val presented = v.presentedInCycle
        if (cycle != null) {
            rows["Unique presented in cycle $cycle"] = when {
                presented != null && v.qualified != null -> "$presented of ${v.qualified}"
                else -> "Unknown - requires current inventory" +
                    (v.persistedSeen?.let { " (seen persisted: $it)" } ?: "")
            }
        } else rows["Unique presented in cycle"] = "Unavailable - no stored rotation state"
        rows["Seen this cycle (persisted)"] = v.persistedSeen?.toString() ?: "Unavailable"
        rows["Cycle completion"] = v.completionPercent?.let { String.format(Locale.ROOT, "%.1f%% of qualified", it) }
            ?: "Unknown - requires complete current inventory"
        rows["Remaining in cycle"] = v.remainingInCycle?.toString()
            ?: "Unknown - inventory incomplete or not current"
        if (presented != null && v.qualified != null) rows["Rotation progress"] = "$presented of ${v.qualified}"
        rows["Temporarily unavailable"] = v.unavailable?.toString() ?: "Unknown - requires current inventory"
        rows["Deferred until retry (30 min)"] = if (v.deferredActive != null && v.deferredStored != null)
            "${v.deferredActive} active - ${v.deferredStored} stored" else "Unavailable - no stored rotation state"
        rows["Quarantined, retry after six hours"] = if (v.quarantineActive != null && v.quarantineStored != null)
            "${v.quarantineActive} active - ${v.quarantineStored} stored" else "Unavailable - no stored rotation state"
        rows["Previously displayed video assets (last 512 retained)"] = v.recentAssets?.toString() ?: "Unavailable"
        rows["Assets with measured footage recorded"] = v.footageAssets?.toString() ?: "Unavailable"
        rows["Merged footage intervals"] = v.footageIntervals?.toString() ?: "Unavailable"
        rows["Covered source seconds"] = v.footageMs?.let { String.format(Locale.ROOT, "%.1f s", it / 1000.0) } ?: "Unavailable"
        val period = if (!stats.complete) "Unknown - cumulative history incomplete" else
            stats.firstVideoAt?.let { "since " + DiagnosticTime.format(it) } ?: "since first counted video presentation (none yet)"
        val counted = stats.videoCounted
        rows["Repeated video assets - cross-cycle (R6-R11 history)"] = countOf(stats.videoCrossCycleAssetRepeats, counted, period)
        rows["Repeated video assets - same-cycle (R6-R11 history)"] = countOf(stats.videoSameCycleAssetRepeats, counted, period)
        rows["First measured footage - new video (R6-R11 history)"] = countOf(stats.videoFirstFootage, counted, period)
        rows["Previously unseen footage of a shown video (R6-R11 history)"] = countOf(stats.videoNewFootage, counted, period)
        rows["Partly overlapping footage (R6-R11 history)"] = countOf(stats.videoPartialOverlap, counted, period)
        rows["Repeated footage - same range (R6-R11 history)"] = countOf(stats.videoRepeatedFootage, counted, period)
        rows["Footage range unmeasured (R6-R11 history)"] = countOf(stats.videoUnmeasuredFootage, counted, period)
        rows["Not-counted video presentations (R6-R11 history)"] =
            "manual/forced ${stats.videoForcedNotCounted} - continuous/suite tests ${stats.videoTestNotCounted} - history replays ${stats.videoHistoryReplaysNotCounted}"

        val played = v.opportunitiesPlayed; val deferred = v.opportunitiesDeferred; val failed = v.opportunitiesFailed
        rows["Scheduled video opportunities since R5"] = if (played != null && deferred != null && failed != null)
            (played + deferred + failed + if (v.opportunityPending == true) 1 else 0).toString() else "Unavailable"
        rows["Successfully played"] = played?.toString() ?: "Unavailable"
        rows["Deferred / skipped"] = deferred?.toString() ?: "Unavailable"
        rows["Failed"] = failed?.toString() ?: "Unavailable"
        rows["Currently pending"] = when (v.opportunityPending) { true -> "1"; false -> "0"; null -> "Unavailable" }
        rows["Successful opportunities"] = if (played != null && deferred != null && failed != null) {
            val finalized = played + deferred + failed
            if (finalized <= 0L) "Unknown - no finalized opportunities" else String.format(Locale.ROOT, "%.1f%%", 100.0 * played / finalized)
        } else "Unavailable"
        rows["Preparation failures by reason (session)"] = if (v.sessionAvailable) {
            val reasons = v.preparationReasons.orEmpty()
            if (reasons.isEmpty()) "None this session" else reasons.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        } else "Unavailable - session data is not retained"
        rows["Session outcomes (this process)"] = if (v.sessionAvailable)
            "attempts ${v.sessionAttempts ?: 0} - decoder ready ${v.sessionDecoderReady ?: 0} - complete ${v.sessionComplete ?: 0} - partial ${v.sessionPartial ?: 0} - unknown source ${v.sessionUnknown ?: 0} - fallback repeats ${v.sessionFallback ?: 0}"
        else "Unavailable - session data is not retained"
        rows["Prepared video reserve (session)"] = if (v.sessionAvailable)
            "${v.reserveReady ?: 0} ready - ${v.reservePreparing ?: 0} preparing - capacity $VIDEO_RESERVE_AHEAD ahead"
        else "Unavailable - session data is not retained"
        rows["Prepared-video substitutions (session)"] =
            if (v.sessionAvailable) (v.substitutions ?: 0).toString() else "Unavailable - session data is not retained"
        rows["Relocated segments (session)"] =
            if (v.sessionAvailable) (v.relocations ?: 0).toString() else "Unavailable - session data is not retained"
        rows["Video rotation updated"] = v.rotationUpdatedAt?.let { DiagnosticTime.format(it) } ?: "Unavailable"
        rows["Inventory last confirmed"] = v.inventoryAt?.let { DiagnosticTime.format(it) + " (" + age(now, it) + ")" } ?: "Unavailable"
        rows["How to read this"] = "Quarantine is library-keyed; deferral and cycle state are scope-keyed. Prior footage is the merged union of rotation-counted automatic presentations; forced, test and history playback are shown separately and do not enter rotation footage. Final measured source range is compared with that prior union. R6-R11 classified counters survive history expiry."
        if (!stats.complete) rows.keys.filter { it.contains("(R6-R11 history)") }.forEach {
            rows[it] = "Unknown - cumulative statistics could not be fully recovered"
        }
        return rows
    }

    /** Compact prominent rows for the Immich component pane (full detail is in Media rotation). */
    fun summaryFields(snapshot: RotationDiagnosticsSnapshot?, stats: CumulativeMediaStats): Map<String, String> {
        val rows = linkedMapOf<String, String>()
        val photo = snapshot?.photo
        if (photo != null) {
            rows["Photo rotation mode"] = photo.mode.label
            rows["Photo cycle"] = when {
                photo.cycleNumber != null && photo.uniqueInCycle != null && photo.inventoryEligible != null ->
                    "Cycle ${photo.cycleNumber}: ${photo.uniqueInCycle} of ${photo.inventoryEligible} eligible"
                photo.cycleNumber != null -> "Cycle ${photo.cycleNumber} - eligible count Unknown"
                else -> "Unavailable - no rotation history for this mode"
            }
            rows["Unexpected automatic same-cycle repeats (Smart Rotation, since R5)"] =
                if (photo.sameCycleAutomaticSinceR5 != null && photo.presentationsSinceR5 != null)
                    "${photo.sameCycleAutomaticSinceR5} of ${photo.presentationsSinceR5} recorded presentations (${pct(photo.sameCycleAutomaticSinceR5, photo.presentationsSinceR5)})"
                else "Unavailable - this rotation mode keeps no same-cycle repeat counter"
        }
        val photoPeriod = if (!stats.complete) "Unknown - cumulative history incomplete" else
            stats.firstPhotoAt?.let { "since " + DiagnosticTime.format(it) } ?: "since first counted photo presentation (none yet)"
        val videoPeriod = if (!stats.complete) "Unknown - cumulative history incomplete" else
            stats.firstVideoAt?.let { "since " + DiagnosticTime.format(it) } ?: "since first counted video presentation (none yet)"
        val incomplete = "Unknown - cumulative statistics could not be fully recovered"
        rows["Cross-cycle repeats (R6-R11 history)"] =
            if (!stats.complete) incomplete else countOf(stats.photoCrossCycleRepeats, stats.photoCounted, photoPeriod)
        rows["Repeated video assets - cross-cycle (R6-R11 history)"] =
            if (!stats.complete) incomplete else countOf(stats.videoCrossCycleAssetRepeats, stats.videoCounted, videoPeriod)
        rows["Repeated video footage (R6-R11 history)"] =
            if (!stats.complete) incomplete else countOf(
                stats.videoRepeatedFootage + stats.videoPartialOverlap, stats.videoCounted, videoPeriod)
        rows["Rotation diagnostics"] = "Full photo, video and recent-media diagnostics are in Media rotation"
        return rows
    }

    fun exportLines(snapshot: RotationDiagnosticsSnapshot?, stats: CumulativeMediaStats, recent: List<RecentMediaEntry>, now: Long): List<String> {
        val lines = mutableListOf<String>()
        lines += "Photo rotation diagnostics"
        photoFields(snapshot?.photo, stats, now).forEach { (k, v) -> lines += "  $k: $v" }
        lines += "Video rotation diagnostics"
        videoFields(snapshot?.video, stats, now).forEach { (k, v) -> lines += "  $k: $v" }
        lines += RecentMediaDiagnostics.exportLines(recent)
        return lines
    }
}
