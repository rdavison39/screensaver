package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class SmartRotationTest {
    private val settings = SmartSettings()
    private fun photo(id:String,event:String,duplicate:String?=null,child:Int=0) =
        SmartPhoto(id,event,child,duplicate)

    @Test fun groupsConservativelyAndCapsChildSize() {
        val ids=(0..43).map { "a"+it.toString().padStart(2,'0') }+listOf("distant","unknown")
        val metadata=ids.mapIndexed { i,id ->
            id to RotationMetadata(if(id=="unknown") null else i.toLong()*60,
                "2026-12-01",if(id=="distant") 40.0 else 43.0,-79.0,
                "shared-duplicate",true,null)
        }.toMap()
        val first=SmartEvents.group(ids,metadata,emptyMap())
        assertEquals(3,first.map { it.event }.toSet().size)
        assertEquals(listOf(4,40),first.filter { it.id.startsWith("a") }.groupBy { it.child }.values.map { it.size }.sorted())
        val changed=SmartEvents.group(ids.drop(1),metadata,first.associate { it.id to it.event })
        assertEquals(first.first { it.id=="a01" }.event,changed.first { it.id=="a01" }.event)
        assertNotEquals(first.first { it.id=="distant" }.event,first.first { it.id=="a00" }.event)
    }

    @Test fun noCompanionFromKnownSameDuplicateGroup() {
        val p=listOf(photo("a","1","dupe"),photo("b","2","dupe"),photo("c","1"))
        val scheduler=SmartRotation(p)
        assertNull(scheduler.choose(settings,setOf("a"),setOf("a","b"),"a"))
        assertEquals("c",scheduler.choose(settings,setOf("a"),null,"a")?.photo?.id)
    }

    @Test fun failedLoadDoesNotConsumeExposureAndSparseCanProgress() {
        val scheduler=SmartRotation(listOf(photo("a","1"),photo("b","1")))
        val candidate=requireNotNull(scheduler.choose(settings,emptySet()))
        assertEquals(candidate,scheduler.choose(settings,emptySet()))
        scheduler.rejected(candidate.photo.id)
        val alternate=requireNotNull(scheduler.choose(settings,emptySet()))
        assertNotEquals(candidate.photo.id,alternate.photo.id)
        val first=scheduler.displayed(alternate,false,null)
        assertEquals(1L,first.sequence)
        val next=requireNotNull(scheduler.choose(settings,emptySet(),setOf(alternate.photo.id)))
        assertEquals(alternate.photo.id,next.photo.id)
        assertTrue(next.eventOverride)
        assertEquals(2L,scheduler.displayed(next,true,null).sequence)
    }

    @Test fun restartRetainsAssetAndDuplicateHistory() {
        val p=listOf(photo("a","1","dup"),photo("b","2","dup"),photo("c","3"))
        val restored=SmartRotation(p,mapOf("a" to 21L),listOf(21L to "a"),21L)
        val candidate=requireNotNull(restored.choose(settings,setOf("a"),setOf("b","c")))
        assertEquals("c",candidate.photo.id)
        assertEquals(22L,restored.displayed(candidate,true,null).sequence)
        val other=requireNotNull(restored.choose(settings,emptySet(),setOf("b")))
        assertEquals(2L,restored.displayed(other,true,null).duplicateGap ?: -1L)
    }

    @Test fun searchesBeyondInitialParentWindowBeforeRelaxingDuplicateAvoidance() {
        val ids=(0 until 80).map { "asset-$it" }
        val safe=ids.shuffled(kotlin.random.Random(17)).last()
        val photos=ids.map { photo(it,it,if(it==safe) null else "shared") }
        val recent=photos.first { it.duplicate!=null }.id
        val scheduler=SmartRotation(photos,recent=listOf(1L to recent),initialSequence=1,seed=17)
        assertEquals(safe,scheduler.choose(settings,emptySet())?.photo?.id)
    }

    @Test fun missingGpsUsesTwoHourGapAndUntrustedMidnightIsConservative() {
        val m=mapOf("a" to RotationMetadata(0,"2026-12-01",null,null,null,false,null),
            "b" to RotationMetadata(2400,"2026-12-02",null,null,null,false,null),
            "c" to RotationMetadata(10600,"2026-12-02",null,null,null,false,null))
        assertEquals(3,SmartEvents.group(m.keys.toList(),m,emptyMap()).map { it.event }.toSet().size)
    }
}
