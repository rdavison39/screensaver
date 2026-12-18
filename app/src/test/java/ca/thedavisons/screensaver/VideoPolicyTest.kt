package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class VideoPolicyTest {
    @Test fun countsVisiblePhotosOnly() {
        val cadence=VideoCadence()
        cadence.beginPhotoDisplay(); cadence.visible("a",true); cadence.visible("a",true); cadence.visible("b",true)
        assertFalse(cadence.due(5))
        cadence.beginPhotoDisplay(); cadence.visible("c",false); cadence.visible("d",true); cadence.visible("e",true)
        assertFalse(cadence.due(5))
        cadence.beginPhotoDisplay(); cadence.visible("f",true)
        assertTrue(cadence.due(5)); assertTrue(cadence.due(5)) // readiness does not consume cadence
        cadence.reset(); assertFalse(cadence.due(5))
    }
    @Test fun resetsForSourceChange() {
        val cadence=VideoCadence(); repeat(5) { cadence.visible("$it",true) }; cadence.reset()
        assertFalse(cadence.due(5))
    }
    @Test fun manualFreshDisplaysCountButHistoryDoesNot() {
        val c=VideoCadence(); c.beginPhotoDisplay(); c.visible("a",true)
        assertTrue(c.due(1)); assertFalse(c.due(2))
        c.beginPhotoDisplay(); c.visible("a",false); assertFalse(c.due(2))
        c.beginPhotoDisplay(); c.visible("b",true); assertTrue(c.due(2))
    }
    @Test fun matchingPeopleAndExplicitPeopleAreRestricted() {
        val p=ca.thedavisons.screensaver.immich.PhotoSource.PEOPLE
        val all=ca.thedavisons.screensaver.immich.PhotoSource.ALL
        assertEquals(VideoSelection(null,true),VideoSourcePolicy.resolve("same","",p,emptyList()))
        assertEquals(VideoSelection(null,true),VideoSourcePolicy.resolve("people","",all,emptyList()))
        assertEquals(VideoSelection(null,false),VideoSourcePolicy.resolve("all","",p,emptyList()))
    }
    @Test fun matchingAlbumsAndSeparateAlbumsStayIndependent() {
        val a=ca.thedavisons.screensaver.immich.PhotoSource.ALBUMS
        assertEquals(VideoSelection(setOf("one","two"),false),VideoSourcePolicy.resolve("same","other",a,listOf("one","two")))
        assertEquals(VideoSelection(setOf("other"),false),VideoSourcePolicy.resolve("album","other",a,listOf("one")))
        assertNull(VideoSourcePolicy.resolve("same","",a,emptyList()))
        assertNull(VideoSourcePolicy.resolve("album","",a,listOf("one")))
        assertNull(VideoSourcePolicy.resolve("unknown","",a,listOf("one")))
    }
    @Test fun forceRequestIsSingleUse() {
        val g=VideoRequestGate<String>(); g.arm("people",100)
        assertTrue(g.take("people",101)); assertFalse(g.take("people",102))
    }
    @Test fun forceRequestCannotWidenOrOutliveItsScope() {
        val g=VideoRequestGate<String>(1000); g.arm("people",100)
        assertFalse(g.take("all",101)); assertFalse(g.take("people",102))
        g.arm("people",100); assertFalse(g.take("people",1101))
        g.arm("people",100); g.clear(); assertFalse(g.take("people",101))
    }
    @Test fun randomStartNeverExceedsDuration() {
        val rng=Random(5)
        repeat(1000) { assertTrue(VideoPolicy.start(120000,15000,true,true,rng) in 0L..105000L) }
        assertEquals(0L,VideoPolicy.start(6000,15000,true,true,rng))
        assertEquals(0L,VideoPolicy.start(120000,15000,false,true,rng))
        assertEquals(0L,VideoPolicy.start(120000,15000,true,false,rng))
    }
    @Test fun zoomsInAndOut() {
        val inwards=PhotoMotion(PhotoMotion.Kind.EXPAND,1f,1.1f,.5f,.5f)
        val outwards=PhotoMotion(PhotoMotion.Kind.SHRINK,1.1f,1f,.5f,.5f)
        fun scale(m:PhotoMotion,t:Float)=VideoPolicy.transform(m,t,800f,400f,1000f,600f).scale
        assertTrue(scale(inwards,1f)>scale(inwards,0f)); assertTrue(scale(outwards,1f)<scale(outwards,0f))
    }
    @Test fun pansInEveryDirectionAndFits() {
        for(direction in PhotoMotion.Direction.values()) for(pair in listOf(1f to 1.1f,1.1f to 1f,1.1f to 1.1f)) {
            val m=PhotoMotion(PhotoMotion.Kind.PAN,pair.first,pair.second,.5f,.5f,direction)
            val a=VideoPolicy.transform(m,0f,800f,450f,1000f,600f)
            val b=VideoPolicy.transform(m,1f,800f,450f,1000f,600f)
            if(direction.dx!=0) assertTrue((b.x-a.x)*direction.dx>0)
            if(direction.dy!=0) assertTrue((b.y-a.y)*direction.dy>0)
            for(i in 0..100) {
                val t=VideoPolicy.transform(m,i/100f,800f,450f,1000f,600f)
                assertTrue(kotlin.math.abs(t.x)+400f*t.scale<=500.01f)
                assertTrue(kotlin.math.abs(t.y)+225f*t.scale<=300.01f)
            }
        }
    }
    @Test fun excludesBufferingPauseAndSeekJumps() {
        val clock=VideoClock(15000)
        clock.restartObservation(0); clock.observe(0,0,true); clock.observe(1000,1000,true)
        clock.observe(2000,1000,false); clock.observe(3000,1000,false)
        assertEquals(1000L,clock.elapsed)
        clock.restartObservation(4000); clock.observe(4000,50000,true); clock.observe(5000,51000,true)
        assertEquals(2000L,clock.elapsed)
        clock.observe(6000,90000,true); assertEquals(2000L,clock.elapsed)
    }
    @Test fun capsAndStallBoundary() {
        val clock=VideoClock(5000); clock.restartObservation(0); clock.observe(0,0,true)
        repeat(6) { val time=(it+1)*1000L; clock.observe(time,time,true) }
        assertTrue(clock.ended()); assertEquals(5000L,clock.elapsed)
        assertFalse(clock.stalled(10999L)); assertTrue(clock.stalled(11000L))
    }
}
