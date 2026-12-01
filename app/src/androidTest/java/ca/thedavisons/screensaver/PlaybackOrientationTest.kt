package ca.thedavisons.screensaver

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil.ImageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackOrientationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun coilAppliesExifOnceAndLeavesNormalizedImagesAlone() = runBlocking {
        val loader = authenticatedImageLoader(context)
        val landscape = Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888)
        val portrait = Bitmap.createBitmap(16, 32, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until landscape.height) for (x in 0 until landscape.width) {
                landscape.setPixel(x, y, if (x < 16) Color.RED else Color.BLUE)
            }
            val jpeg = compress(landscape)
            suspend fun checkImage(bytes: ByteArray, width: Int, height: Int): Bitmap {
                val decoded = decode(loader, bytes)
                assertEquals(width, decoded.width)
                assertEquals(height, decoded.height)
                return decoded
            }
            checkImage(jpeg, 32, 16)
            checkImage(withExif(jpeg, 1), 32, 16)
            checkImage(compress(portrait), 16, 32)
            val mirrored = checkImage(withExif(jpeg, 2), 32, 16)
            assertTrue(Color.blue(mirrored.getPixel(4, 8)) > 200)
            val rotated180 = checkImage(withExif(jpeg, 3), 32, 16)
            assertTrue(Color.blue(rotated180.getPixel(4, 8)) > 200)
            for (orientation in listOf(4, 5, 6, 7, 8)) {
                val swapped = orientation in 5..8
                val decoded = checkImage(withExif(jpeg, orientation), if (swapped) 16 else 32, if (swapped) 32 else 16)
                if (orientation == 6) {
                    assertTrue(Color.red(decoded.getPixel(8, 4)) > 200)
                    val cached = checkImage(compress(decoded), 16, 32)
                    assertTrue(Color.red(cached.getPixel(8, 4)) > 200)
                }
                if (orientation == 8) assertTrue(Color.blue(decoded.getPixel(8, 4)) > 200)
            }
        } finally {
            landscape.recycle()
            portrait.recycle()
            loader.shutdown()
        }
    }

    private suspend fun decode(loader: ImageLoader, bytes: ByteArray): Bitmap {
        val file = File.createTempFile("orientation-", ".jpg", context.cacheDir)
        try {
            file.writeBytes(bytes)
            val result = loader.execute(ImageRequest.Builder(context).data(file).size(Size.ORIGINAL)
                .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()) as SuccessResult
            return (result.drawable as BitmapDrawable).bitmap
        } finally {
            file.delete()
        }
    }

    private fun compress(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().apply {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, this))
    }.toByteArray()

    private fun withExif(jpeg: ByteArray, orientation: Int): ByteArray {
        val app1 = ByteBuffer.allocate(36)
            .putShort(0xffe1.toShort()).putShort(34)
            .put(byteArrayOf(69, 120, 105, 102, 0, 0))
            .putShort(0x4d4d).putShort(42).putInt(8)
            .putShort(1).putShort(0x0112).putShort(3).putInt(1)
            .putShort(orientation.toShort()).putShort(0).putInt(0).array()
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }
}
