package ca.thedavisons.screensaver
import org.junit.Assert.*
import org.junit.Test
class FrameBlurTest {
    @Test fun uniformColorPreserved() {
        val input = IntArray(35) { 0xff92734a.toInt() }
        assertArrayEquals(input, FrameBlur.apply(input, 7, 5))
    }
    @Test fun singlePixelPreserved() {
        val input = intArrayOf(0xff123456.toInt())
        assertArrayEquals(input, FrameBlur.apply(input, 1, 1))
    }
    @Test fun contrastReducedWithoutChangingInput() {
        val input = IntArray(9) { if (it == 4) -1 else 0xff000000.toInt() }
        val output = FrameBlur.apply(input, 9, 1)
        assertEquals(-1, input[4]); assertTrue((output[4] and 255) < 255)
        assertTrue((output[3] and 255) > 0)
    }
}
