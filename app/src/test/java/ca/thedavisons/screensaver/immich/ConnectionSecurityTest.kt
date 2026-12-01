package ca.thedavisons.screensaver.immich

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ConnectionSecurityTest {
    private val config = ImmichAuthConfig("https://example.invalid", "synthetic-key-marker")

    @Test fun anonymousEndpointCannotValidateKeyAndDeniedScopeCanFallBack() = runBlocking {
        val paths = mutableListOf<String>()
        var allowedPath: String? = null
        val api = ImmichApiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            paths.add(path)
            val code = if (path == allowedPath) 200 else 403
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("test").body("[]".toResponseBody()).build()
        }.build())
        assertFalse(api.pingWithDetails(config).success)
        assertEquals(listOf("/api/users/me", "/api/albums", "/api/search/metadata"), paths)
        allowedPath = "/api/albums"
        assertTrue(api.pingWithDetails(config).success)
        allowedPath = "/api/search/metadata"
        assertTrue(api.pingWithDetails(config).success)
    }

    @Test fun exceptionDetailsAndEmbeddedCredentialsAreNotExposed() = runBlocking {
        var calls = 0
        val api = ImmichApiClient(OkHttpClient.Builder().addInterceptor {
            calls++
            throw IOException("synthetic-key-marker")
        }.build())
        assertFalse(api.pingWithDetails(config).message.contains("synthetic-key-marker"))
        assertFalse(api.getAlbumsWithDetails(config).message.orEmpty().contains("synthetic-key-marker"))
        assertFalse(api.pingWithDetails(config.copy(serverUrl = "https://name:password@example.invalid")).success)
        assertEquals(2, calls)
    }
}
