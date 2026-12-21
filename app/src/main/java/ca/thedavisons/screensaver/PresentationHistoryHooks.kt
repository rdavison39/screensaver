package ca.thedavisons.screensaver

/** The production presentation hooks, kept independent of Android for integration tests. */
internal object PresentationHistoryHooks {
    fun onlineShuffleCompanion(
        shuffle: ShuffleRotation, primary: String, companion: String, scope: String?,
        manual: Boolean, at: Long, emit: (RecentMediaEntry) -> Unit
    ) {
        val usedBefore = shuffle.cycleUsed(companion)
        val cycle = shuffle.cycleNumber
        shuffle.displayed(primary, companion)
        emit(RecentMediaEntry(at = at, kind = MediaKind.PHOTO, assetId = companion, scope = scope,
            mode = if (manual) PresentationMode.MANUAL_NEXT else PresentationMode.AUTOMATIC,
            counted = true, companion = true, companionOf = primary, cycle = cycle,
            photoRepeat = MediaClassification.shufflePhoto(false, usedBefore, true, cycle)))
    }

    fun completedVideo(
        at: Long, assetId: String, mode: PresentationMode, counted: Boolean, cycle: Int?,
        seenBefore: Boolean, everBefore: Boolean, newCycle: Boolean,
        prior: List<SourceSpan>, finalWatch: VideoWatch, sourceDuration: Long?,
        fallback: Boolean, replay: Boolean, rotationConsulted: Boolean = true
    ): RecentMediaEntry {
        val source = finalWatch.source
        val cls = MediaClassification.video(rotationConsulted, seenBefore, everBefore, newCycle, source, prior, cycle ?: 1)
        return RecentMediaEntry(at = at, kind = MediaKind.VIDEO, assetId = assetId,
            mode = mode, counted = counted, cycle = if (counted) cycle else null,
            videoAsset = cls.asset, videoFootage = cls.footage,
            segmentStartMs = source?.start, segmentEndMs = source?.end, sourceDurationMs = sourceDuration,
            priorCoveredMs = cls.priorCoveredMs, overlapMs = cls.overlapMs,
            coverageAfterMs = cls.coverageAfterMs, sourceObserved = source != null,
            fallback = fallback, replay = replay)
    }
}

/** Read-only rotation evidence used by the production video history coordinator. */
internal interface VideoHistorySource {
    fun hasSeen(assetId: String): Boolean
    fun hasRecent(assetId: String): Boolean
    fun footageFor(assetId: String): List<SourceSpan>
    fun rotationCycle(): Int
}

internal data class VideoHistoryPlan(
    val scope: String?,
    val assetId: String,
    val intent: VideoStart,
    val reservation: VideoReservation?,
    val sourceDuration: Long?,
    val fallback: Boolean,
    val replay: Boolean
)

internal class VideoHistoryState {
    var presented: Boolean = false
    var captured: Boolean = false
    var seenInCycle: Boolean = false
    var everSeen: Boolean = false
    var prior: List<SourceSpan> = emptyList()
    var rotationAccepted: Boolean = false
    var committedCycle: Int? = null
    var historyRecorded: Boolean = false
}

/**
 * Production orchestration used by MyDreamService.recordVideoPresentation. It captures
 * pre-presentation evidence at the threshold, records the actual committed cycle after
 * videoSpanStore.present succeeds, and emits one terminal history event for automatic,
 * forced, history-replay and test presentations. Nonautomatic plans never touch rotation
 * accounting and never receive a counted cycle.
 */
internal object VideoPresentationHistory {
    fun record(
        plan: VideoHistoryPlan,
        state: VideoHistoryState,
        watch: VideoWatch?,
        terminal: Boolean,
        testMode: VideoTestMode?,
        scopeMatches: Boolean,
        source: VideoHistorySource,
        attemptPresent: (() -> Boolean)?,
        terminalAccounting: (() -> Unit)?,
        at: Long,
        emit: (RecentMediaEntry) -> Unit
    ) {
        if (!scopeMatches || watch == null) return
        capture(plan, state, watch, source)
        if (watch.presented && !state.presented) {
            state.presented = true
            if (attemptPresent != null && attemptPresent()) {
                state.rotationAccepted = true
                state.committedCycle = source.rotationCycle()
            }
        }
        terminalAccounting?.invoke()
        if (terminal) emitTerminal(plan, state, watch, testMode, at, emit)
    }

    private fun capture(plan: VideoHistoryPlan, state: VideoHistoryState, watch: VideoWatch, source: VideoHistorySource) {
        if (!watch.presented || state.captured) return
        state.captured = true
        if (plan.scope == null) return
        state.seenInCycle = source.hasSeen(plan.assetId)
        state.prior = source.footageFor(plan.assetId)
        state.everSeen = source.hasRecent(plan.assetId) || state.prior.isNotEmpty()
    }

    private fun emitTerminal(
        plan: VideoHistoryPlan, state: VideoHistoryState, watch: VideoWatch,
        testMode: VideoTestMode?, at: Long, emit: (RecentMediaEntry) -> Unit
    ) {
        if (!watch.presented || state.historyRecorded) return
        state.historyRecorded = true
        val rotationConsulted = plan.scope != null
        val counted = rotationConsulted && state.rotationAccepted &&
            testMode == null && plan.intent == VideoStart.AUTOMATIC && state.committedCycle != null
        val cycle = if (counted) state.committedCycle else null
        val mode = when {
            plan.intent == VideoStart.AUTOMATIC && testMode == null -> PresentationMode.AUTOMATIC
            plan.intent == VideoStart.HISTORY -> PresentationMode.HISTORY_REPLAY
            testMode == VideoTestMode.SUITE -> PresentationMode.SUITE_TEST
            testMode == VideoTestMode.CONTINUOUS -> PresentationMode.CONTINUOUS_TEST
            else -> PresentationMode.FORCED_VIDEO
        }
        emit(PresentationHistoryHooks.completedVideo(
            at = at, assetId = plan.assetId, mode = mode, counted = counted, cycle = cycle,
            seenBefore = state.seenInCycle, everBefore = state.everSeen,
            newCycle = plan.reservation?.newCycle == true,
            prior = state.prior, finalWatch = watch, sourceDuration = plan.sourceDuration,
            fallback = plan.fallback, replay = plan.replay, rotationConsulted = rotationConsulted))
    }
}
