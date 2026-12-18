package ca.thedavisons.screensaver

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.ImmichApiClient
import ca.thedavisons.screensaver.immich.PhotoSource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class SmartState(val rotation: SmartRotation, val parents: Int, val children: Int)

internal class SmartStore(context: Context, name: String = "smart_rotation.db") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE metadata (scope TEXT, asset TEXT, taken INTEGER, day TEXT, lat REAL, lon REAL, dup TEXT, trusted INTEGER NOT NULL, revision TEXT, PRIMARY KEY(scope,asset))")
        db.execSQL("CREATE TABLE events (scope TEXT, asset TEXT, parent TEXT NOT NULL, child INTEGER NOT NULL, dup TEXT, PRIMARY KEY(scope,asset))")
        db.execSQL("CREATE TABLE refresh (scope TEXT PRIMARY KEY, checked INTEGER NOT NULL, full INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE exposure (scope TEXT, asset TEXT, slot INTEGER NOT NULL, PRIMARY KEY(scope,asset))")
        db.execSQL("CREATE TABLE recent (scope TEXT, slot INTEGER, asset TEXT NOT NULL, PRIMARY KEY(scope,slot))")
        db.execSQL("CREATE TABLE metrics (scope TEXT PRIMARY KEY, total INTEGER DEFAULT 0, repeated INTEGER DEFAULT 0, pairs INTEGER DEFAULT 0, diverse INTEGER DEFAULT 0, shortDup INTEGER DEFAULT 0, longDup INTEGER DEFAULT 0, cooldown INTEGER DEFAULT 0, frequency INTEGER DEFAULT 0, offline INTEGER DEFAULT 0)")
        createCycleTable(db)
    }
    private fun createCycleTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS smart_cycle (scope TEXT PRIMARY KEY, number INTEGER NOT NULL, start INTEGER NOT NULL, offline_repeats INTEGER NOT NULL DEFAULT 0, premature_repeats INTEGER NOT NULL DEFAULT 0)")
    }
    // Additive table, intentionally retaining schema version 1 for safe R4 rollback.
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if(!db.isReadOnly) createCycleTable(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun eventMap(scope: String): Map<String,SmartPhoto> = readableDatabase.rawQuery(
        "SELECT asset,parent,child,dup FROM events WHERE scope=?",arrayOf(scope)).use { cursor ->
        buildMap { while(cursor.moveToNext()) {
            val id=cursor.getString(0)
            put(id,SmartPhoto(id,cursor.getString(1),cursor.getInt(2),cursor.getString(3)))
        } }
    }

    fun metadata(scope: String): Map<String,RotationMetadata> = readableDatabase.rawQuery(
        "SELECT asset,taken,day,lat,lon,dup,trusted,revision FROM metadata WHERE scope=?",arrayOf(scope)).use { c ->
        buildMap { while(c.moveToNext()) put(c.getString(0),RotationMetadata(
            if(c.isNull(1)) null else c.getLong(1),c.getString(2),if(c.isNull(3)) null else c.getDouble(3),
            if(c.isNull(4)) null else c.getDouble(4),c.getString(5),c.getInt(6)!=0,c.getString(7))) }
    }

    fun refresh(scope: String) = readableDatabase.rawQuery("SELECT checked,full FROM refresh WHERE scope=?",arrayOf(scope)).use {
        if(it.moveToFirst()) it.getLong(0) to it.getLong(1) else 0L to 0L
    }

    suspend fun publish(scope: String, metadata: Map<String,RotationMetadata>, photos: List<SmartPhoto>, at: Long, full: Long) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            db.delete("metadata","scope=?",arrayOf(scope))
            db.delete("events","scope=?",arrayOf(scope))
            db.compileStatement("INSERT INTO metadata VALUES (?,?,?,?,?,?,?,?,?)").use { stmt ->
                metadata.entries.forEachIndexed { i,(asset,m) ->
                    if(i%128==0) currentCoroutineContext().ensureActive()
                    arrayOf<Any?>(scope,asset,m.time,m.date,m.lat,m.lon,m.duplicate,if(m.trusted) 1 else 0,m.revision)
                        .forEachIndexed { index,value -> when(value) {
                            null -> stmt.bindNull(index+1)
                            is String -> stmt.bindString(index+1,value)
                            is Double -> stmt.bindDouble(index+1,value)
                            is Number -> stmt.bindLong(index+1,value.toLong())
                        } }
                    stmt.executeInsert()
                }
            }
            db.compileStatement("INSERT INTO events VALUES (?,?,?,?,?)").use { stmt ->
                photos.forEachIndexed { i,p ->
                    if(i%128==0) currentCoroutineContext().ensureActive()
                    stmt.bindString(1,scope); stmt.bindString(2,p.id); stmt.bindString(3,p.event); stmt.bindLong(4,p.child.toLong())
                    if(p.duplicate==null) stmt.bindNull(5) else stmt.bindString(5,p.duplicate)
                    stmt.executeInsert()
                }
            }
            db.execSQL("INSERT OR REPLACE INTO refresh VALUES (?,?,?)",arrayOf<Any>(scope,at,full))
            currentCoroutineContext().ensureActive()
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun load(scope: String, ids: List<String>): SmartState {
        val catalog=eventMap(scope)
        val photos=ids.map { catalog[it] ?: SmartPhoto(it,"s:"+it,0,null) }
        val last=readableDatabase.rawQuery("SELECT asset,slot FROM exposure WHERE scope=?",arrayOf(scope)).use { c ->
            buildMap { while(c.moveToNext()) put(c.getString(0),c.getLong(1)) }
        }
        val recent=readableDatabase.rawQuery("SELECT slot,asset FROM recent WHERE scope=? ORDER BY slot",arrayOf(scope)).use { c ->
            buildList { while(c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }
        val sequence=readableDatabase.rawQuery("SELECT total FROM metrics WHERE scope=?",arrayOf(scope)).use {
            if(it.moveToFirst()) it.getLong(0) else 0L
        }
        val cycle=readableDatabase.rawQuery("SELECT number,start FROM smart_cycle WHERE scope=?",arrayOf(scope)).use { c ->
            if(c.moveToFirst()) c.getInt(0) to c.getLong(1) else 1 to 0L
        }
        // Legacy exposure rows have successful-display slots; start at zero without deleting them.
        return SmartState(SmartRotation(photos,last,recent,maxOf(sequence,last.values.maxOrNull() ?: 0L,recent.lastOrNull()?.first ?: 0L),scope.hashCode(),cycle.first,cycle.second),
            photos.map { it.event }.toSet().size,photos.map { it.event to it.child }.toSet().size)
    }

    fun record(scope: String, asset: String, result: SmartDisplay, window: Int) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val previous=db.rawQuery("SELECT total FROM metrics WHERE scope=?",arrayOf(scope)).use { c ->
                if(c.moveToFirst()) c.getLong(0) else 0L
            }
            if(result.sequence<=previous) throw android.database.SQLException("Stale Smart Rotation display sequence")
            val repeated=db.rawQuery("SELECT 1 FROM exposure WHERE scope=? AND asset=?",arrayOf(scope,asset)).use { it.moveToFirst() }
            db.execSQL("INSERT OR REPLACE INTO exposure VALUES (?,?,?)",arrayOf<Any>(scope,asset,result.sequence))
            db.execSQL("INSERT INTO recent VALUES (?,?,?)",arrayOf<Any>(scope,result.sequence,asset))
            db.execSQL("DELETE FROM recent WHERE scope=? AND slot<=?",arrayOf<Any>(scope,result.sequence-512))
            db.execSQL("INSERT OR IGNORE INTO metrics(scope) VALUES (?)",arrayOf(scope))
            db.execSQL("UPDATE metrics SET total=?,repeated=repeated+?,pairs=pairs+?,diverse=diverse+?,shortDup=shortDup+?,longDup=longDup+?,cooldown=cooldown+?,frequency=frequency+?,offline=offline+? WHERE scope=?",
                arrayOf<Any>(result.sequence,repeated.bit(),(result.paired!=null).bit(),(result.paired==true).bit(),
                    ((result.duplicateGap ?: Long.MAX_VALUE)<=8).bit(),((result.duplicateGap ?: Long.MAX_VALUE)<=window).bit(),
                    result.eventOverride.bit(),result.frequencyOverride.bit(),result.offline.bit(),scope))
            db.execSQL("INSERT OR IGNORE INTO smart_cycle(scope,number,start) VALUES (?,?,?)",arrayOf<Any>(scope,result.cycle,result.cycleStart))
            db.execSQL("UPDATE smart_cycle SET number=?,start=?,offline_repeats=offline_repeats+?,premature_repeats=premature_repeats+? WHERE scope=?",arrayOf<Any>(result.cycle,result.cycleStart,result.offlineRepeat.bit(),result.prematureRepeat.bit(),scope))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun cycleDetails(scope: String, ids: Set<String>): Map<String,String> {
        if(ids.isEmpty()) return mapOf("Photo rotation" to "Unknown · inventory unavailable")
        val cycle=readableDatabase.rawQuery("SELECT number,start,offline_repeats,premature_repeats FROM smart_cycle WHERE scope=?",arrayOf(scope)).use { c ->
            if(c.moveToFirst()) longArrayOf(c.getLong(0),c.getLong(1),c.getLong(2),c.getLong(3)) else longArrayOf(1,0,0,0)
        }
        val seen=readableDatabase.rawQuery("SELECT asset FROM exposure WHERE scope=? AND slot>?",arrayOf(scope,cycle[1].toString())).use { c ->
            var count=0; while(c.moveToNext()) if(c.getString(0) in ids) count++; count
        }
        return PhotoCycleProgress(ids.size,seen,cycle[0].toInt()).detail() + mapOf(
            "Automatic premature repeats since R5" to cycle[3].toString(),
            "Offline repeat presentations since R5" to cycle[2].toString(),
            "Photo accounting" to "Cycle 1 inherits successful Smart Rotation exposure; earlier repeats remain in legacy diagnostics.")
    }

    fun diagnostics(scope: String, ids: Set<String>): String {
        val catalog=eventMap(scope)
        val groups=ids.map { id -> catalog[id]?.event ?: "s:"+id }.toSet()
        val children=ids.map { id -> catalog[id]?.let { it.event to it.child } ?: ("s:"+id to 0) }.toSet()
        val last=mutableMapOf<String,Long>()
        readableDatabase.rawQuery("SELECT asset,slot FROM exposure WHERE scope=?",arrayOf(scope)).use {
            while(it.moveToNext()) last[it.getString(0)]=it.getLong(1)
        }
        val exposure=HashMap<String,Long>()
        for(id in ids) last[id]?.let { at ->
            val key=catalog[id]?.event ?: "s:"+id
            exposure[key]=maxOf(exposure[key] ?: 0,at)
        }
        val m=readableDatabase.rawQuery("SELECT total,repeated,pairs,diverse,shortDup,longDup,cooldown,frequency,offline FROM metrics WHERE scope=?",arrayOf(scope)).use { c ->
            if(c.moveToFirst()) LongArray(9) { c.getLong(it) } else LongArray(9)
        }
        fun percentage(a:Long,b:Long) = if(b==0L) "Unavailable" else String.format(Locale.ROOT,"%.1f%%",100.0*a/b)
        return listOf(
            "Smart Rotation diagnostics (actual playback)",
            "Eligible: "+ids.size+" | Parent events: "+groups.size+" | Child groups: "+children.size,
            "Successfully displayed: "+m[0]+" | Unique eligible photos shown: "+ids.count { it in last },
            "Unique eligible events shown: "+exposure.size+" | Coverage: "+percentage(exposure.size.toLong(),groups.size.toLong()),
            "Photo repetition: "+percentage(m[1],m[0])+" | Different-event dual displays: "+percentage(m[3],m[2]),
            "Duplicate repeats (short/configured): "+m[4]+"/"+m[5],
            "Event cooldown/rolling limit overrides: "+m[6]+"/"+m[7]+" | Offline displays: "+m[8],
            "Oldest event/asset exposure age (slots, including never shown): "+(m[0]-(groups.minOfOrNull { exposure[it] ?: 0 } ?: m[0]))+
                "/"+(m[0]-(ids.minOfOrNull { last[it] ?: 0 } ?: m[0])),
            "Smart metadata: "+if(refresh(scope).first==0L) "Awaiting enrichment" else
                "Last complete refresh "+java.text.DateFormat.getDateTimeInstance().format(Date(refresh(scope).first))
        ).joinToString("\n")
    }

    private fun Boolean.bit()=if(this) 1 else 0

}

internal object SmartPlaybackWriter {
    private val work=Channel<suspend () -> Unit>(Channel.UNLIMITED)
    init {
        CoroutineScope(SupervisorJob()+Dispatchers.IO).launch {
            for(action in work) try { action() } catch(e: android.database.SQLException) {
                Log.w("SmartRotation","Rotation accounting write failed")
            }
        }
    }
    fun record(context: Context, scope:String, choice:SmartChoice, display:SmartDisplay, window:Int) {
        work.trySend {
            try {
                SmartStore(context.applicationContext).use { it.record(scope,choice.photo.id,display,window) }
            } catch (e: android.database.SQLException) {
                // A failed transaction must not be silently presented as durable history.
                PlaybackDiagnostics.error(scope, "Smart rotation history write failed; recent history may be incomplete")
                Log.w("SmartRotation", "Rotation accounting write failed")
            }
        }
    }
    suspend fun flush() {
        val saved=CompletableDeferred<Unit>()
        work.send { saved.complete(Unit) }
        saved.await()
    }
}

internal class SmartEnrichment(private val api:ImmichApiClient=ImmichApiClient()) {
    suspend fun refresh(context:Context, config:DiscoveryConfig, ids:List<String>):Boolean = withContext(Dispatchers.IO) {
        val scope=config.shuffleScope() ?: return@withContext false
        val auth=config.auth ?: return@withContext false
        val allowed=ids.toHashSet()
        val now=System.currentTimeMillis()
        SmartStore(context.applicationContext).use { store ->
            val (checked,lastFull)=store.refresh(scope)
            val old=store.metadata(scope).filterKeys { it in allowed }
            val full=lastFull==0L || now-lastFull>7*86_400_000L
            if(!full && now-checked<3_600_000L) return@withContext false
            val filter=JSONObject().put("type",JSONObject().put("eq","IMAGE"))
            if(config.source==PhotoSource.ALBUMS) {
                filter.put("albumIds",JSONObject().put("any",JSONArray(config.albums)))
            } else {
                filter.put("visibility",JSONObject().put("eq","timeline"))
                    .put("trashedAt",JSONObject().put("eq",JSONObject.NULL)).put("isOffline",JSONObject().put("eq",false))
                if(config.source==PhotoSource.PEOPLE) filter.put("hasPeople",JSONObject().put("eq",true))
            }
            if(!full) {
                val stamp=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.ROOT).apply {
                    timeZone=TimeZone.getTimeZone("UTC")
                }.format(Date(checked-300_000))
                filter.put("updatedAt",JSONObject().put("gte",stamp))
            }
            val body=JSONObject().put("size",500).put("withExif",true).put("withPeople",false).put("filter",filter)
            val result=if(full) mutableMapOf() else old.toMutableMap()
            val seen=HashSet<String>()
            for(page in 1..300) {
                currentCoroutineContext().ensureActive()
                val batch=api.requestDiscovery(auth,listOf("search","metadata"),body).getJSONObject("assets")
                val items=batch.getJSONArray("items")
                check(items.length()<=500 && batch.has("nextCursor"))
                for(i in 0 until items.length()) {
                    val item=items.getJSONObject(i)
                    val id=item.getString("id")
                    if(id !in allowed || item.optString("type")!="IMAGE") continue
                    val exif=item.optJSONObject("exifInfo")
                    fun JSONObject.value(key:String)=optString(key).takeUnless { it.isBlank() || it=="null" }
                    val original=exif?.value("dateTimeOriginal")
                    val lat=exif?.optDouble("latitude")?.takeIf(Double::isFinite)
                    val lon=exif?.optDouble("longitude")?.takeIf(Double::isFinite)
                    val reliable=original!=null && !(original.take(4).toIntOrNull()?.let { it<1995 }==true &&
                        (lat==null || lon==null) && (exif?.value("make")==null || original.drop(5).startsWith("01-01")))
                    val duplicate=item.value("duplicateId")
                    result[id]=RotationMetadata(if(reliable) SmartEvents.epoch(item.value("fileCreatedAt")) else null,
                        item.value("localDateTime")?.take(10),lat,lon,duplicate,
                        exif?.value("timeZone")!=null || (lat!=null && lon!=null && (lat!=0.0 || lon!=0.0)),item.value("updatedAt"))
                }
                if (batch.isNull("nextCursor")) {
                    val prior=store.eventMap(scope).mapValues { it.value.event }
                    val grouped=SmartEvents.group(ids,result,prior)
                    store.publish(scope,result,grouped,now,if(full) now else lastFull)
                    return@withContext true
                }
                val cursor=batch.getString("nextCursor")
                check(cursor.isNotBlank() && seen.add(cursor))
                body.put("cursor",cursor)
            }
            error("Smart metadata page limit")
        }
    }
}
