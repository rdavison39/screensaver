package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class PhotoLayoutTest {
    @Test fun proportionalPanels() {
        assertEquals(640f, PhotoLayout.split(1920f, 0.75f, 1.5f), 0.01f)
        assertEquals(960f, PhotoLayout.split(1920f, 0.75f, 0.75f), 0.01f)
    }
    @Test fun fitNeverCrops() {
        for (w in listOf(300f, 1000f, 4000f)) {
            val scale = PhotoLayout.fitScale(w, 1000f, 640f, 1080f)
            assertTrue(w * scale <= 640.01f)
            assertTrue(1000f * scale <= 1080.01f)
        }
    }
}
