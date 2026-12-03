package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class PhotoLayoutTest {
    @Test fun proportionalPanels() {
        assertEquals(640f, PhotoLayout.split(1920f, 0.75f, 1.5f), 0.01f)
        assertEquals(960f, PhotoLayout.split(1920f, 0.75f, 0.75f), 0.01f)
    }
    @Test fun dividerTracksProportionalSeam() {
        assertEquals(640f, PhotoLayout.dividerX(1920f,1920f,1f,1f/3f)!!,0.01f)
        assertEquals(720f, PhotoLayout.dividerX(1920f,1600f,0.9f,1f/3f)!!,0.01f)
        assertEquals(2.6667f, PhotoLayout.dividerWidth(3840f),0.001f)
    }
    @Test fun dividerAbsentForSinglePhotoOrOffscreenSeam() {
        assertNull(PhotoLayout.dividerX(1920f,1920f,1f,null))
        assertNull(PhotoLayout.dividerX(1920f,1920f,1f,0f))
        assertNull(PhotoLayout.dividerX(1920f,1920f,2f,0.1f))
    }
    @Test fun fitNeverCrops() {
        for (w in listOf(300f, 1000f, 4000f)) {
            val scale = PhotoLayout.fitScale(w, 1000f, 640f, 1080f)
            assertTrue(w * scale <= 640.01f)
            assertTrue(1000f * scale <= 1080.01f)
        }
    }
}
