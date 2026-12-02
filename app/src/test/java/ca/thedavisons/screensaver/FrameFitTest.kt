package ca.thedavisons.screensaver
import org.junit.Assert.*
import org.junit.Test
class FrameFitTest {
    @Test fun matching() { assertEquals(1f, FrameFit.scale(160f,90f,160f,90f), .0001f) }
    @Test fun nearMatchFills() { assertEquals(1f, FrameFit.scale(160f,96f,160f,90f), .0001f) }
    @Test fun portraitCropBound() { assertEquals(1f/.9f, FrameFit.scale(60f,100f,160f,100f), .0001f) }
}
