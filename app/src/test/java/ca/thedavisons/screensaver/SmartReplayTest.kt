package ca.thedavisons.screensaver

import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

class SmartReplayTest {
    @Test fun compareAnonymousPeopleReplay() {
        val input=System.getenv("SCREENSAVER_ROTATION_REPLAY")
        assumeTrue("Optional isolated replay fixture",!input.isNullOrBlank())
        val source=JSONObject(File(input!!).readText())
        val groups=source.getJSONArray("groups")
        val dup=source.getJSONArray("duplicate_codes")
        val photos=buildList {
            for (event in 0 until groups.length()) {
                val members=groups.getJSONArray(event)
                for (i in 0 until members.length()) {
                    val index=members.getInt(i)
                    add(SmartPhoto(index.toString(),event.toString(),i/40,if(dup.isNull(index)) null else dup.getInt(index).toString()))
                }
            }
        }
        val seeds=listOf(17,31,53,71,97)
        val horizons=setOf(100,1000,10000,50000)
        val output=File(requireNotNull(System.getenv("SCREENSAVER_ROTATION_RESULTS")))
        val records=mutableListOf<String>()
        val runtime=Runtime.getRuntime()
        fun heap()=runtime.totalMemory()-runtime.freeMemory()
        for (scenario in listOf("full","offline","sparse","orientation")) for(seed in seeds) {
            val local=when(scenario) {
                "offline"->photos.shuffled(kotlin.random.Random(seed+1603)).take(100).map { it.id }.toSet()
                "sparse"->photos.groupBy { it.event }.values.filter { it.size>=6 }.take(2).flatMap { it.take(6) }.map { it.id }.toSet()
                else->null
            }
            val portraits=if(scenario=="orientation") photos.filter { (it.id.toLong()*2654435761L%101)<27 }.map { it.id }.toSet() else null
            val before=heap()
            lateinit var engine: SmartRotation
            val init=measureNanoTime { engine=SmartRotation(photos,seed=seed) }
            val after=heap()
            val shown=mutableSetOf<String>()
            val events=mutableSetOf<String>()
            val eventLast=mutableMapOf<String,Int>()
            val eventCounts=mutableMapOf<String,Int>()
            val settings=SmartSettings()
            var parentWait=0
            var recentDuplicates=0
            var shortDuplicates=0
            var overrides=0
            var distinctPairs=0
            var sameDuplicates=0
            var empty=0
            var primary: SmartPhoto?=null
            val begin=System.nanoTime()
            for (i in 1..50000) {
                val pool=if(i%2==0 && portraits!=null) portraits else local
                var choice=engine.choose(settings,primary?.let { setOf(it.id) }.orEmpty(),pool,primary?.id)
                if (choice==null && primary!=null) {
                    // Do not create a bad pair just to fill the accounting slot.
                    primary=null
                    choice=engine.choose(settings,emptySet(),local)
                }
                if (choice==null) empty++
                else {
                    val result=engine.displayed(choice,local!=null,primary?.id)
                    val p=choice.photo
                    if (result.paired==true) distinctPairs++
                    if (primary?.duplicate!=null && primary?.duplicate==p.duplicate) sameDuplicates++
                    shown.add(p.id)
                    events.add(p.event)
                    eventCounts[p.event]=(eventCounts[p.event] ?: 0)+1
                    parentWait=maxOf(parentWait,i-(eventLast.put(p.event,i) ?: 0))
                    if ((result.duplicateGap ?: Long.MAX_VALUE)<=256) recentDuplicates++
                    if ((result.duplicateGap ?: Long.MAX_VALUE)<=8) shortDuplicates++
                    if (result.eventOverride || result.frequencyOverride) overrides++
                    primary=if (i%2==1) p else null
                }
                if(i in horizons) records.add(listOf(scenario,seed,i,events.size,shown.size,i-empty-shown.size,
                    recentDuplicates,shortDuplicates,distinctPairs,sameDuplicates,overrides,empty,parentWait,
                    eventCounts.values.maxOrNull() ?: 0,init/1e6,(System.nanoTime()-begin)/1e6,after-before).joinToString(","))
            }
            output.writeText("scenario,seed,slots,events,photos,repeats,dup256,dup8,crossPairs,sameDupPairs,overrides,empty,parentWait,maxEvent,initMs,elapsedMs,heapDelta\n"+records.joinToString("\n"))
            check(sameDuplicates==0 && empty==0)
        }
    }
}
