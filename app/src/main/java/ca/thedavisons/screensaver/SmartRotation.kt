package ca.thedavisons.screensaver

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TreeSet
import kotlin.math.*

internal data class SmartSettings(val cooldown: Int = 8, val frequency: Int = 10, val similarity: Int = 256)
internal data class RotationMetadata(val time: Long?, val date: String?, val lat: Double?, val lon: Double?,
    val duplicate: String?, val trusted: Boolean, val revision: String?)
internal data class SmartPhoto(val id: String, val event: String, val child: Int, val duplicate: String?)

internal object SmartEvents {
    private fun coordinates(meta: RotationMetadata) =
        meta.lat?.let { lat -> meta.lon?.let { lon -> (lat to lon).takeIf {
            lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)
        } } }

    private fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val x = Math.toRadians(a.first)
        val y = Math.toRadians(b.first)
        val lon = Math.toRadians(a.second - b.second)
        return 12742 * asin(sqrt((sin((x-y)/2).pow(2) + cos(x)*cos(y)*sin(lon/2).pow(2)).coerceIn(0.0,1.0)))
    }

    private val timestamp=Regex("""(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(?:\.(\d+))?(Z|[+-]\d\d:\d\d)""")
    private val utcParser=ThreadLocal<SimpleDateFormat>()
    fun epoch(value: String?): Long? {
        val fields=value?.let(timestamp::matchEntire)?.groupValues ?: return null
        val parser=utcParser.get() ?: SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX",Locale.ROOT).apply {
            isLenient=false
            utcParser.set(this)
        }
        return runCatching { parser.parse(fields[1]+"."+fields[2].take(3).padEnd(3,'0')+fields[3])?.time?.div(1000) }.getOrNull()
    }

    fun group(ids: List<String>, metadata: Map<String, RotationMetadata>, prior: Map<String,String>): List<SmartPhoto> {
        val ordered = ids.filter { metadata[it]?.time != null }.sortedWith(compareBy({ metadata[it]?.time }, { it }))
        val groups = mutableListOf<MutableList<String>>()
        var start = 0L
        var last = 0L
        var previous: RotationMetadata? = null
        var previousGps: Pair<Double,Double>? = null
        var anchor: Pair<Double,Double>? = null
        for (id in ordered) {
            val m = metadata.getValue(id)
            val now = requireNotNull(m.time)
            val gps = coordinates(m)
            val reliable = gps != null && previousGps != null && anchor != null
            val midnight = m.date != null && previous?.date != null && m.date != previous.date
            if (previous == null || now-last > (if (reliable) 3 else 2)*3600 ||
                now-start > (if (reliable) 12 else 8)*3600 ||
                (gps != null && anchor?.let { distance(it,gps) > 1 } == true) ||
                (midnight && !(m.trusted && previous.trusted) && now-last > 1800)) {
                groups.add(mutableListOf())
                start = now
                anchor = null
            }
            groups.last().add(id)
            anchor = anchor ?: gps
            previousGps = gps
            previous = m
            last = now
        }
        val assigned=HashSet<String>()
        val dated=ordered.toHashSet()
        return buildList {
            for (members in groups.sortedByDescending { it.size }) {
                val overlap=members.mapNotNull(prior::get).filter { it.startsWith("e:") }.groupingBy { it }.eachCount()
                var event=overlap.entries.sortedWith(compareByDescending<Map.Entry<String,Int>> { it.value }.thenBy { it.key })
                    .firstOrNull { it.key !in assigned }?.key ?: ("e:" + members.first())
                while (!assigned.add(event)) event="e:" + event
                members.forEachIndexed { i,id -> add(SmartPhoto(id,event,i/40,metadata[id]?.duplicate)) }
            }
            for (id in ids) if (id !in dated) add(SmartPhoto(id,"s:"+id,0,metadata[id]?.duplicate))
        }
    }
}

internal data class SmartChoice(val photo: SmartPhoto, val virtual: Double, val eventOverride: Boolean,
    val frequencyOverride: Boolean, val nextCycle: Boolean = false)
internal data class SmartDisplay(val sequence: Long, val offline: Boolean, val paired: Boolean?,
    val eventOverride: Boolean, val frequencyOverride: Boolean, val duplicateGap: Long?,
    val cycle: Int = 1, val cycleStart: Long = 0L, val offlineRepeat: Boolean = false, val prematureRepeat: Boolean = false,
    val previouslyExposed: Boolean = false)

internal class SmartRotation(photos: List<SmartPhoto>, initial: Map<String,Long> = emptyMap(),
    recent: List<Pair<Long,String>> = emptyList(), initialSequence: Long = 0, seed: Int = 1,
    initialCycle: Int = 1, initialCycleStart: Long = 0L) {
    private data class Child(val items: List<SmartPhoto>, var last: Long)
    private data class Parent(val key: String, val order: Int, val children: Map<Int,Child>, val weight: Double,
        var last: Long, var due: Double = 0.0)
    private val assets=photos.associateBy { it.id }
    private val last=initial.toMutableMap()
    private val parents=photos.groupBy { it.event }.entries.shuffled(kotlin.random.Random(seed)).mapIndexed { i, (key,items) ->
        val children=items.groupBy { it.child }.mapValues { (_,sub) ->
            Child(sub.shuffled(kotlin.random.Random(seed xor sub.first().id.hashCode())),sub.maxOf { child -> last[child.id] ?: 0L })
        }
        Parent(key,i,children,min(3.0,sqrt(items.size.toDouble())),children.values.maxOf { it.last })
    }.associateBy { it.key }
    private val schedule=TreeSet(compareBy<Parent> { it.due }.thenBy { it.order })
    private val aging=TreeSet(compareBy<Parent> { it.last }.thenBy { it.order })
    private val events=ArrayDeque<String>()
    private val duplicates=HashMap<String,Long>()
    private val failed=LinkedHashSet<String>()
    private var sequence=initialSequence
    private var cycle=initialCycle.coerceAtLeast(1)
    private var cycleStart=initialCycleStart.coerceIn(0L,initialSequence)
    private val cycleSeen=initial.filter { (id,slot) -> id in assets && slot>cycleStart }.keys.toMutableSet()
    private val freshByParent=parents.mapValues { (_,p) -> p.children.values.sumOf { child -> child.items.count { it.id !in cycleSeen } } }.toMutableMap()
    fun progress() = PhotoCycleProgress(assets.size,cycleSeen.size,cycle)
    // A selection/prefetch is not a presentation. Only displayed() advances this boundary.
    private var restrictedPool: Set<String>? = null
    private var restrictedParents: Set<String> = emptySet()

    init {
        parents.values.sortedBy { it.last }.forEachIndexed { i,p ->
            p.due=if (initial.isEmpty()) 0.0 else i.toDouble()/parents.size
            schedule.add(p)
            aging.add(p)
        }
        recent.forEach { (slot,id) ->
            assets[id]?.let {
                if (sequence-slot<100) events.add(it.event)
                it.duplicate?.let { d -> duplicates[d]=slot }
            }
        }
    }

    fun rejected(id: String) {
        failed.add(id)
        if (failed.size>32) failed.remove(failed.first())
    }

    fun choose(settings: SmartSettings, avoid: Set<String>, offline: Set<String>? = null,
        primary: String? = null, allowNewCycle: Boolean = true): SmartChoice? {
        val virtual=schedule.firstOrNull()?.due ?: 0.0
        val cooled=events.takeLast(settings.cooldown).toHashSet()
        val frequency=events.takeLast(99).groupingBy { it }.eachCount()
        val first=assets[primary]
        val assetAgeLimit=max(1024L,2L*(offline?.size ?: assets.size))
        if (offline !== restrictedPool) {
            restrictedPool=offline
            restrictedParents=offline?.mapNotNull { assets[it]?.event }?.toSet().orEmpty()
        }

        // Never advance on a temporarily blocked fresh asset, or on an offline/companion choice.
        val nextCycle=offline==null && primary==null && allowNewCycle && cycleSeen.size==assets.size && assets.isNotEmpty()
        fun candidate(p: Parent, allowFailed: Boolean, freshOnly: Boolean): Pair<Int,SmartPhoto>? {
            if(freshOnly && (freshByParent[p.key] ?: 0)==0) return null
            val common=(if(first?.event==p.key) 32 else 0)+(if(p.key in cooled) 8 else 0)+
                (if((frequency[p.key] ?: 0)>=settings.frequency) 4 else 0)
            var best: SmartPhoto?=null
            var rank=Int.MAX_VALUE
            var debt=Long.MAX_VALUE
            for (child in p.children.values) for (a in child.items) {
                if (a.id in avoid || (freshOnly && a.id in cycleSeen) || (!allowFailed && a.id in failed) || (offline!=null && a.id !in offline) ||
                    (a.duplicate!=null && a.duplicate==first?.duplicate)) continue
                val gap=sequence+1-(duplicates[a.duplicate] ?: -1000L)
                val lastAsset=last[a.id] ?: 0
                val waiting=sequence-lastAsset
                val score=common+(if(gap<=8 && waiting<2*assetAgeLimit) 16 else 0)+
                    (if(gap<=settings.similarity && waiting<assetAgeLimit) 2 else 0)
                val age=lastAsset+child.last/4
                if (score<rank || (score==rank && age<debt)) {
                    rank=score; debt=age; best=a
                }
            }
            return best?.let { rank to it }
        }

        fun scan(allowFailed: Boolean, freshOnly: Boolean): SmartPhoto? {
            val overdue=aging.firstOrNull()
            if (offline==null && overdue!=null && sequence-overdue.last>=max(12,(parents.size*1.25).toInt())) {
                val aged=candidate(overdue,allowFailed,freshOnly)
                if (aged!=null && aged.first==0) return aged.second
            }
            var best: Pair<Int,SmartPhoto>?=null
            val order=when {
                offline==null -> schedule
                restrictedParents.size<=256 -> restrictedParents.map(parents::getValue).sortedBy { it.last }
                else -> aging
            }
            // Continue past the usual fast path when every candidate so far needs
            // a constraint override. A zero-penalty choice is always preferred.
            // Only scan parents that could improve the current best rank.
            for (p in order) {
                if (offline!=null && p.key !in restrictedParents) continue
                val minimumRank=(if(first?.event==p.key) 32 else 0)+
                    (if(p.key in cooled) 8 else 0)+
                    (if((frequency[p.key] ?: 0)>=settings.frequency) 4 else 0)
                if (minimumRank >= (best?.first ?: Int.MAX_VALUE)) continue
                val found=candidate(p,allowFailed,freshOnly) ?: continue
                if (found.first < (best?.first ?: Int.MAX_VALUE)) best=found
                if (found.first==0) break
            }
            return best?.second
        }
        val freshOnly=!nextCycle
        val selected=scan(false,freshOnly) ?: scan(true,freshOnly)
            ?: (if (offline!=null) scan(false,false) ?: scan(true,false) else null) ?: return null
        return SmartChoice(selected,virtual,selected.event in cooled,(frequency[selected.event] ?: 0)>=settings.frequency,nextCycle)
    }

    fun displayed(choice: SmartChoice, offline: Boolean, primary: String?): SmartDisplay {
        val p=parents.getValue(choice.photo.event)
        schedule.remove(p)
        aging.remove(p)
        if (choice.nextCycle && !offline && cycleSeen.size==assets.size) {
            cycleStart=sequence
            cycleSeen.clear()
            parents.forEach { (key,p) -> freshByParent[key]=p.children.values.sumOf { it.items.size } }
            cycle=if(cycle<Int.MAX_VALUE) cycle+1 else 1
        }
        val repeated=!cycleSeen.add(choice.photo.id)
        val previouslyExposed=last.containsKey(choice.photo.id)
        if(!repeated) freshByParent[p.key]=(freshByParent.getValue(p.key)-1).coerceAtLeast(0)
        sequence++
        val gap=choice.photo.duplicate?.let { duplicates.put(it,sequence)?.let { previous -> sequence-previous } }
        if (sequence%512==0L) duplicates.entries.removeAll { sequence-it.value>512 }
        last[choice.photo.id]=sequence
        failed.remove(choice.photo.id)
        events.add(p.key)
        if(events.size>100) events.removeAt(0)
        p.last=sequence
        p.children.getValue(choice.photo.child).last=sequence
        if (!offline) p.due=max(p.due,choice.virtual)+1/p.weight
        schedule.add(p)
        aging.add(p)
        return SmartDisplay(sequence,offline,primary?.let { assets[it]?.event!=p.key },choice.eventOverride,
            choice.frequencyOverride,gap,cycle,cycleStart,offline && repeated,!offline && repeated,previouslyExposed)
    }
}
