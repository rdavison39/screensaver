package ca.thedavisons.screensaver

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.VideoScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class RotationDiagnosticsView(
    val snapshot: RotationDiagnosticsSnapshot,
    val stats: CumulativeMediaStats,
    val photoFields: Map<String, String>,
    val videoFields: Map<String, String>,
    val recent: List<RecentMediaEntry>,
    val capturedAt: Long
)

/**
 * Read-only rotation diagnostics. Existing databases are opened SQLITE_OPEN_READONLY, the
 * video_rotation_v3 preferences are only read, and neither rotation accounting nor cache
 * eviction order is touched. Live session values are overlaid when present.
 */
internal object RotationDiagnosticsReader {
    private const val VIDEO_PREFS = "video_rotation_v3"
    private const val SMART_DB = "smart_rotation.db"
    private const val SHUFFLE_DB = "photo_rotation.db"
    private const val INVENTORY_DB = "photo_inventory.db"
    private const val MINUTE = 60_000L

    fun load(context: Context, config: DiscoveryConfig, videoScope: VideoScope?): RotationDiagnosticsView {
        val now = System.currentTimeMillis()
        val store = MediaDiagnostics.historyStore(context)
        val stats = store.stats()
        val recent = store.read()
        val photo = readPhoto(context, config, now)
        val video = readVideo(context, videoScope, now)
        val snapshot = RotationDiagnosticsSnapshot(photo, video, now)
        return RotationDiagnosticsView(snapshot, stats,
            RotationDiagnostics.photoFields(photo, stats, now),
            RotationDiagnostics.videoFields(video, stats, now), recent, now)
    }

    private fun openReadOnly(context: Context, name: String): SQLiteDatabase? {
        val path = context.applicationContext.getDatabasePath(name)
        if (!path.isFile) return null
        return runCatching { SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY) }.getOrNull()
    }

    private fun readInventory(context: Context, scope: String?): Pair<List<String>, Long?> {
        if (scope == null) return emptyList<String>() to null
        openReadOnly(context, INVENTORY_DB)?.use { db ->
            var saved: Long? = null
            val ids = mutableListOf<String>()
            runCatching {
                db.rawQuery("SELECT saved FROM snapshots WHERE source=?", arrayOf(scope)).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) saved = c.getLong(0)
                }
                db.rawQuery("SELECT asset FROM inventory WHERE source=? ORDER BY position", arrayOf(scope)).use { c ->
                    while (c.moveToNext()) ids += c.getString(0)
                }
            }
            if (saved != null || ids.isNotEmpty()) return ids to saved
        }
        return emptyList<String>() to null
    }

    private fun readPhoto(context: Context, config: DiscoveryConfig, now: Long): PhotoRotationSnapshot {
        val mode = when {
            config.smart -> PhotoRotationMode.SMART
            config.shuffle -> PhotoRotationMode.SHUFFLE
            else -> PhotoRotationMode.FIXED
        }
        val scope = config.shuffleScope()
        val (inventory, savedAt) = readInventory(context, scope)
        val eligible = inventory.size.takeIf { savedAt != null || it > 0 }
        if (mode == PhotoRotationMode.FIXED || scope == null) {
            return PhotoRotationSnapshot(mode, inventoryEligible = eligible, inventorySavedAt = savedAt,
                unavailableReason = if (mode == PhotoRotationMode.FIXED) "Unavailable - fixed order keeps no rotation history"
                else "Unavailable - Immich is not configured for this source")
        }
        if (mode == PhotoRotationMode.SHUFFLE) return readShufflePhoto(context, scope, inventory, eligible, savedAt)
        return readSmartPhoto(context, scope, inventory, eligible, savedAt, now)
    }

    private fun readShufflePhoto(context: Context, scope: String, inventory: List<String>,
                                 eligible: Int?, savedAt: Long?): PhotoRotationSnapshot {
        val used = mutableSetOf<String>()
        var cycle: Int? = null
        openReadOnly(context, SHUFFLE_DB)?.use { db ->
            runCatching {
                db.rawQuery("SELECT number FROM cycles WHERE source=?", arrayOf(scope)).use { c ->
                    if (c.moveToFirst()) cycle = c.getInt(0)
                }
                db.rawQuery("SELECT asset FROM used WHERE source=?", arrayOf(scope)).use { c ->
                    while (c.moveToNext()) used += c.getString(0)
                }
            }
            if (cycle != null || used.isNotEmpty()) {
                // Older photo_rotation.db sources may have used rows before a cycles row exists;
                // ShuffleProgress treats that as cycle 1, so diagnostics follow the same rule.
                val cycleNumber = cycle ?: 1
                val unique = if (eligible != null) used.count { it in inventory.toSet() } else null
                val remaining = if (unique != null && eligible != null) (eligible - unique).coerceAtLeast(0) else null
                val completion = if (unique != null && eligible != null && eligible > 0) unique * 100.0 / eligible else null
                return PhotoRotationSnapshot(PhotoRotationMode.SHUFFLE, eligible, savedAt,
                    cycleNumber = cycleNumber, uniqueInCycle = unique, remainingInCycle = remaining,
                    completionPercent = completion)
            }
        }
        return PhotoRotationSnapshot(PhotoRotationMode.SHUFFLE, eligible, savedAt,
            unavailableReason = "Unavailable - standard shuffle history not initialised")
    }

    private fun readSmartPhoto(context: Context, scope: String, inventory: List<String>, eligible: Int?,
                               savedAt: Long?, now: Long): PhotoRotationSnapshot {
        var initialized = false
        var cycle: Int? = null
        var cycleStart = 0L
        var premature = 0L
        var offlineRepeats = 0L
        var metrics: LongArray? = null
        val exposure = HashMap<String, Long>()
        val eventOf = HashMap<String, String>()
        val childOf = HashMap<String, Int>()
        val dupOf = HashMap<String, String>()
        var metadataChecked: Long? = null
        var metadataFull: Long? = null
        var metadataAvailable = false
        openReadOnly(context, SMART_DB)?.use { db ->
            runCatching {
                db.rawQuery("SELECT number,start,offline_repeats,premature_repeats FROM smart_cycle WHERE scope=?", arrayOf(scope)).use { c ->
                    if (c.moveToFirst()) {
                        initialized = true; cycle = c.getInt(0); cycleStart = c.getLong(1)
                        offlineRepeats = c.getLong(2); premature = c.getLong(3)
                    }
                }
                db.rawQuery("SELECT total,repeated,pairs,diverse,shortDup,longDup,cooldown,frequency,offline FROM metrics WHERE scope=?", arrayOf(scope)).use { c ->
                    if (c.moveToFirst()) metrics = LongArray(9) { c.getLong(it) }
                }
                db.rawQuery("SELECT asset,slot FROM exposure WHERE scope=?", arrayOf(scope)).use { c ->
                    while (c.moveToNext()) exposure[c.getString(0)] = c.getLong(1)
                }
                db.rawQuery("SELECT asset,parent,child,dup FROM events WHERE scope=?", arrayOf(scope)).use { c ->
                    while (c.moveToNext()) {
                        val asset = c.getString(0)
                        eventOf[asset] = c.getString(1)
                        childOf[asset] = c.getInt(2)
                        val dup = c.getString(3)
                        if (!dup.isNullOrBlank()) dupOf[asset] = dup
                    }
                }
                db.rawQuery("SELECT checked,full FROM refresh WHERE scope=?", arrayOf(scope)).use { c ->
                    if (c.moveToFirst()) {
                        metadataChecked = c.getLong(0).takeIf { it > 0L }
                        metadataFull = c.getLong(1).takeIf { it > 0L }
                    }
                }
                db.rawQuery("SELECT COUNT(*) FROM metadata WHERE scope=? AND dup IS NOT NULL AND dup<>''", arrayOf(scope)).use { c ->
                    if (c.moveToFirst()) metadataAvailable = c.getLong(0) > 0L
                }
                if (exposure.isNotEmpty() || eventOf.isNotEmpty() || metrics != null) initialized = true
            }
        }
        val inventoryKnown = savedAt != null || inventory.isNotEmpty()
        val eligibleSet = if (inventoryKnown) inventory.toHashSet() else null
        val unique = if (inventoryKnown && cycle != null) {
            exposure.count { (asset, slot) -> slot > cycleStart && eligibleSet!!.contains(asset) }
        } else null
        val remaining = if (unique != null && eligible != null) (eligible - unique).coerceAtLeast(0) else null
        val completion = if (unique != null && eligible != null && eligible > 0) unique * 100.0 / eligible else null
        val groups = if (inventoryKnown) inventory.map { eventOf[it] ?: ("s:" + it) }.toSet() else null
        val children = if (inventoryKnown) inventory.map {
            val event = eventOf[it] ?: ("s:" + it)
            event + ":" + (childOf[it] ?: 0)
        }.toSet() else null
        val coverage = if (groups != null && groups.isNotEmpty()) {
            val exposedEvents = exposure.keys.filter { eligibleSet!!.contains(it) }
                .map { eventOf[it] ?: ("s:" + it) }.toSet()
            exposedEvents.size * 100.0 / groups.size
        } else null
        val duplicateGroups = if (metadataAvailable) {
            val eligibleDup = if (inventoryKnown) dupOf.filterKeys { eligibleSet!!.contains(it) } else dupOf
            DuplicateGroupSummary(eligibleDup.values.toSet().size, eligibleDup.size, true)
        } else DuplicateGroupSummary(0, 0, false)
        val m = metrics
        val pairs = m?.get(2)
        val diverse = m?.get(3)
        return PhotoRotationSnapshot(
            mode = PhotoRotationMode.SMART, inventoryEligible = eligible, inventorySavedAt = savedAt,
            cycleNumber = cycle, uniqueInCycle = unique, remainingInCycle = remaining, completionPercent = completion,
            presentationsSinceR5 = m?.get(0), lifetimeUniqueDisplayed = if (initialized) exposure.size.toLong() else null,
            eligibleShownAtLeastOnce = if (inventoryKnown && initialized) exposure.keys.count { eligibleSet!!.contains(it) } else null,
            sameCycleAutomaticSinceR5 = if (initialized) premature else null,
            sameCycleOfflineSinceR5 = if (initialized) offlineRepeats else null,
            metricsRepeatedSinceR5 = m?.get(1), pairedDisplaysSinceR5 = pairs,
            duplicateWindowShort = m?.get(4), duplicateWindowLong = m?.get(5),
            eventCooldownOverrides = m?.get(6), frequencyOverrides = m?.get(7), offlineDisplaysSinceR5 = m?.get(8),
            parentEvents = groups?.size, childGroups = children?.size, eventCoveragePercent = coverage,
            duplicateGroups = duplicateGroups, metadataCheckedAt = metadataChecked, metadataFullAt = metadataFull,
            unavailableReason = if (!initialized) "Unavailable - Smart Rotation history not initialised" else null
        )
    }

    private fun readVideo(context: Context, videoScope: VideoScope?, now: Long): VideoRotationSnapshot {
        if (videoScope == null) return VideoRotationSnapshot(configured = false)
        val scopeKey = videoScopeIdentity(videoScope)
        val libraryKey = videoLibraryKey(videoScope)
        val prefs = context.applicationContext.getSharedPreferences(VIDEO_PREFS, Context.MODE_PRIVATE)
        val live = VideoRotationDiagnostics.latest?.takeIf { it.scopeIdentity == scopeKey }
        var persisted = false
        var cycle: Int? = null
        var seen = 0
        var recent = 0
        var deferredStored = 0
        var deferredActive = 0
        var quarantineStored = 0
        var quarantineActive = 0
        var footageAssets = 0
        var footageIntervals = 0
        var footageMs = 0L
        var played: Long? = null
        var deferredCount: Long? = null
        var failed: Long? = null
        var pending: Boolean? = null
        var hasDeferred = false
        var hasQuarantine = false
        var hasSpans = false
        runCatching {
            prefs.getString("cycle:$scopeKey", null)?.let { raw ->
                val o = JSONObject(raw)
                persisted = true
                cycle = o.optInt("number", 1).coerceAtLeast(1)
                seen = o.optJSONArray("seen")?.length() ?: 0
                recent = o.optJSONArray("recent")?.length() ?: 0
            }
        }
        runCatching {
            prefs.getString("deferred:$scopeKey", null)?.let { raw ->
                hasDeferred = true
                val rows = JSONArray(raw)
                deferredStored = rows.length()
                for (i in 0 until rows.length()) {
                    val expiry = rows.optJSONArray(i)?.optLong(1, 0L) ?: 0L
                    if (expiry > now && expiry - now <= 30 * MINUTE) deferredActive++
                }
            }
        }
        runCatching {
            prefs.getString("quarantine:$libraryKey", null)?.let { raw ->
                hasQuarantine = true
                val rows = JSONArray(raw)
                quarantineStored = rows.length()
                for (i in 0 until rows.length()) {
                    val expiry = rows.optJSONArray(i)?.optLong(1, 0L) ?: 0L
                    if (expiry > now && expiry - now <= 24 * 60 * MINUTE) quarantineActive++
                }
            }
        }
        runCatching {
            prefs.getString("spans:$libraryKey", null)?.let { raw ->
                hasSpans = true
                val rows = JSONArray(raw)
                for (i in 0 until rows.length()) {
                    val ranges = rows.optJSONArray(i)?.optJSONArray(1) ?: continue
                    footageAssets++
                    for (j in 0 until ranges.length()) {
                        val length = ranges.optJSONArray(j)?.optLong(1, 0L) ?: 0L
                        if (length > 0L) { footageIntervals++; footageMs += length }
                    }
                }
            }
        }
        runCatching {
            val raw = prefs.getString("opportunity:$scopeKey", null) ?: return@runCatching
            val o = JSONObject(raw)
            played = o.optLong("played", 0L)
            deferredCount = o.optLong("deferred", 0L)
            failed = o.optLong("failed", 0L)
            pending = o.optBoolean("pending", false)
        }

        val fresh = live != null && live.completeInventory && live.pending == 0 &&
            live.inventoryAt?.let { it in (now - 120 * MINUTE)..(now + MINUTE) } == true
        val qualified = live?.eligible
        val discovered = live?.discovered
        val pendingChecks = live?.pending
        val excluded = if (discovered != null && qualified != null && pendingChecks != null)
            (discovered - qualified - pendingChecks).coerceAtLeast(0) else null
        val presented = if (fresh) live?.presented else null
        val remaining = if (fresh) live?.remaining else null
        val completion = if (fresh && presented != null && qualified != null && qualified > 0)
            presented * 100.0 / qualified else null
        return VideoRotationSnapshot(
            configured = true, discovered = discovered, qualified = qualified, pending = pendingChecks,
            excluded = excluded, inventoryAt = live?.inventoryAt, rotationUpdatedAt = live?.updatedAt,
            completeInventory = live?.completeInventory, cycleNumber = cycle,
            persistedSeen = if (persisted) seen else null, presentedInCycle = presented,
            remainingInCycle = remaining, completionPercent = completion, unavailable = live?.unavailable,
            deferredActive = if (persisted || hasDeferred) deferredActive else null,
            deferredStored = if (persisted || hasDeferred) deferredStored else null,
            quarantineActive = if (persisted || hasQuarantine) quarantineActive else null,
            quarantineStored = if (persisted || hasQuarantine) quarantineStored else null,
            footageAssets = if (persisted || hasSpans) footageAssets else null,
            footageIntervals = if (persisted || hasSpans) footageIntervals else null,
            footageMs = if (persisted || hasSpans) footageMs else null,
            recentAssets = if (persisted) recent else null,
            opportunitiesPlayed = played, opportunitiesDeferred = deferredCount,
            opportunitiesFailed = failed, opportunityPending = pending,
            sessionAvailable = live != null, sessionAttempts = live?.attempted,
            sessionDecoderReady = live?.decoderReady, sessionComplete = live?.completed,
            sessionPartial = live?.partial, sessionUnknown = live?.unknownPositions,
            sessionFallback = live?.fallbackPresentations, preparationReasons = live?.preparationReasons,
            reserveReady = live?.reserveReady, reservePreparing = live?.reservePreparing,
            substitutions = live?.substitutions, relocations = live?.relocations,
            persistedStateAvailable = persisted
        )
    }

    /** Existing local cached photo only; direct existence check (never PhotoCache.acquire). */
    fun thumbnailFile(context: Context, entry: RecentMediaEntry): File? {
        if (entry.kind != MediaKind.PHOTO) return null
        val scope = entry.scope ?: return null
        if (!scope.matches(Regex("[a-f0-9]{64}"))) return null
        val asset = DiagnosticsSanitize.identifier(entry.assetId) ?: return null
        val file = File(File(context.applicationContext.noBackupFilesDir, "playback-v1"), "$scope-$asset.jpg")
        return if (file.isFile) file else null
    }

    /** Downsampled decode of an existing local cache file; returns null on any failure. */
    fun decodeThumbnail(file: File, requestedWidth: Int, requestedHeight: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= requestedWidth && bounds.outHeight / (sample * 2) >= requestedHeight) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
