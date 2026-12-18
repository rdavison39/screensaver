package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class VideoDimensionsTest {
    @Test fun rawMetadataRotatesGeometryAtAllFourAngles() {
        val raw = VideoDimensions(1920, 1080, 1.25f)
        assertEquals(raw, raw.displayed(0, false))
        assertEquals(raw, raw.displayed(180, false))
        val portrait = VideoDimensions(1080, 1920, .8f)
        assertEquals(portrait, raw.displayed(90, false))
        assertEquals(portrait, raw.displayed(270, false))
        assertEquals(raw, raw.displayed(trackRotation(-1), false))
    }

    @Test fun media3OutputIsAlreadyRotatedAndPortraitShapeDoesNotTriggerRotation() {
        val portrait = VideoDimensions(1080, 1920, .8f)
        for (angle in listOf(0, 90, 180, 270)) assertEquals(portrait, portrait.displayed(angle, true))
        assertEquals(portrait, portrait.displayed(0, false))
        val landscape = VideoDimensions(1920, 1080, 1f)
        assertEquals(landscape, landscape.displayed(270, true))
        assertEquals(landscape, VideoDimensions(1080, 1920, 1f).displayed(270, false))
    }

    @Test fun aspectAndFrameFitForAllAnglesAndBothSurfaces() {
        val raw = VideoDimensions(1024, 768, 1.25f)
        for (angle in listOf(0, 90, 180, 270)) {
            val output = raw.displayed(angle, false)
            for (margin in listOf(.84f, .98f)) {
                val (width, height) = output.fit(1920, 1080, 12, margin)
                val ratio = (width - 24).toDouble() / (height - 24)
                assertEquals(output.width.toDouble() * output.pixelAspect / output.height, ratio, .005)
                assertTrue(width <= 1920 * margin)
                assertTrue(height <= 1080 * margin)
            }
        }
    }

    @Test fun rotatingOrNonSquareGeometryStaysWithinViewportDuringMotion() {
        val raw = VideoDimensions(1280, 720, 1.15f)
        for (angle in listOf(0, 90, 180, 270)) {
            val (width, height) = raw.displayed(angle, false).fit(1920, 1080, 12, .84f)
            val w = width.toFloat()
            val h = height.toFloat()
            for (direction in PhotoMotion.Direction.entries) for (fraction in listOf(0f, .25f, .5f, .75f, 1f)) {
                val panZoom = PhotoMotion(PhotoMotion.Kind.PAN, 1f, 1.1f, .5f, .5f, direction)
                val t = VideoPolicy.transform(panZoom, fraction, w, h, 1920f, 1080f)
                assertTrue(kotlin.math.abs(t.x) + w * t.scale / 2 <= 960.01f)
                assertTrue(kotlin.math.abs(t.y) + h * t.scale / 2 <= 540.01f)
            }
        }
    }
}
