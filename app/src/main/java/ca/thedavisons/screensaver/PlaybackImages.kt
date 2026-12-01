package ca.thedavisons.screensaver

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import ca.thedavisons.screensaver.immich.DiscoveryConfig
import ca.thedavisons.screensaver.immich.ImmichApiClient
import coil.ImageLoader
import coil.network.HttpException
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

internal object PhotoStorage {
    private var cache: PhotoCache? = null

    @Synchronized
    fun cache(context: Context): PhotoCache = cache ?: PhotoCache(
        File(context.noBackupFilesDir, "playback-v1")
    ).also { cache = it }
}

internal fun authenticatedImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
    .okHttpClient {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(15, TimeUnit.SECONDS).build()
    }
    .build()

internal class PlaybackImages(private val context: Context, scope: CoroutineScope) {
    private val api = ImmichApiClient()
    private val loader = authenticatedImageLoader(context)
    private val cache by lazy { PhotoStorage.cache(context) }
    private data class Write(val scope: String, val asset: String, val generation: Long,
        val protect: Set<String>, val bitmap: Bitmap)

    private val writes = Channel<Write>(capacity = 1)
    private val writer = scope.launch(Dispatchers.IO) {
        for (write in writes) {
            ensureActive()
            cache.put(write.scope, write.asset, write.generation, write.protect,
                onIoFailure = { PlaybackDiagnostics.error(write.scope, "Storage prevented saving a cached photograph") }) {
                val encoded = write.bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)
                ensureActive()
                encoded
            }
        }
    }

    fun close() {
        writes.cancel()
        writer.cancel()
        loader.shutdown()
    }

    data class Load(val drawable: Drawable?, val serverContact: Boolean = false, val failure: String? = null)

    suspend fun load(config: DiscoveryConfig, asset: String, width: Int, height: Int,
        localOnly: Boolean, forceNetwork: Boolean, protect: Set<String>): Load {
        val auth = config.auth ?: return Load(null)
        val scope = config.shuffleScope() ?: return Load(null)
        val generation = withContext(Dispatchers.IO) { cache.generation() }
        if (!forceNetwork) withContext(Dispatchers.IO) {
            val lease = cache.acquire(scope, asset) ?: return@withContext null
            try {
                val result = decode(lease.file, width, height)
                if (result is SuccessResult) {
                    PlaybackDiagnostics.hit(scope)
                    return@withContext result.drawable
                }
                cache.invalidate(lease)
            } finally {
                lease.release()
            }
            null
        }?.let { return Load(it) }
        PlaybackDiagnostics.miss(scope)
        if (localOnly) return Load(null)

        val preview = api.buildThumbnailUrl(auth, asset) + "?size=preview"
        var result = decode(preview, width, height, auth.apiKey)
        if (result is ErrorResult) {
            val error = result.throwable
            if (error is HttpException && error.response.code in setOf(400, 404, 415) ||
                error !is HttpException && error !is IOException && error !is CancellationException
            ) {
                result = decode(api.buildOriginalUrl(auth, asset), width, height, auth.apiKey)
            }
        }
        if (result is ErrorResult) {
            val error = result.throwable
            if (error is CancellationException) throw error
            val failure = when {
                error is HttpException -> ConnectionRetry.discoveryFailure("http_${error.response.code}")
                error is IOException -> ConnectionRetry.UNAVAILABLE
                error is IllegalArgumentException -> ConnectionRetry.CONFIG
                else -> null
            }
            return Load(null, failure = failure)
        }
        val success = result as SuccessResult
        ServerContactHistory.recordPhoto(context, scope, success.dataSource, System.currentTimeMillis())
        val drawable = success.drawable
        val bitmap = (drawable as? BitmapDrawable)?.bitmap
        if (bitmap != null && !forceNetwork) writes.trySend(Write(scope, asset, generation, protect, bitmap))
        return Load(drawable, serverContact = true)
    }

    private suspend fun decode(data: Any, width: Int, height: Int, apiKey: String? = null) =
        loader.execute(ImageRequest.Builder(context)
            .data(data)
            .size(width, height)
            .allowHardware(false)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .apply { if (apiKey != null) addHeader("x-api-key", apiKey) }
            .build())

    suspend fun probe(config: DiscoveryConfig) {
        val auth = config.auth ?: error("Missing configuration")
        api.requestDiscovery(auth, listOf("server", "ping"), null)
    }
}
