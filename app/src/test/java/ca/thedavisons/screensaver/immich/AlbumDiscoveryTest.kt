package ca.thedavisons.screensaver.immich

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import kotlin.system.measureTimeMillis

class AlbumDiscoveryTest {
    private fun row(id: Int, type: String = "IMAGE") = JSONObject()
        .put("id", "id-$id").put("type", type).put("originalFileName", "private.jpg")

    private fun page(rows: List<JSONObject>, next: Any? = null): JSONObject =
        JSONObject().put("assets", JSONObject().put("items", JSONArray(rows))
            .put("count", rows.size).put("nextPage", next ?: JSONObject.NULL))

    private fun legacy(rows: List<JSONObject>) = JSONObject().put("assets", JSONArray(rows))

    private fun discovery(
        events: MutableList<String> = mutableListOf(),
        album: (String) -> JSONObject,
        search: (String, Int) -> JSONObject = { _, _ -> error("Unexpected metadata search") }
    ) = AlbumDiscovery(request = { path, body ->
        when (path.first()) {
            "server" -> JSONObject().put("major", 3).put("minor", 0).put("patch", 0)
            "albums" -> album(path.last())
            "search" -> search(body!!.getJSONArray("albumIds").getString(0), body.getInt("page"))
            else -> error("Unexpected operation")
        }
    }, log = events::add)

    private fun detail(id: String, count: Int) = JSONObject().put("id", id).put("assetCount", count)

    @Test fun legacyBoundariesPreserveOrderAndCompleteMembership() = runBlocking {
        for (size in listOf(0, 1, 199, 200, 201, 1000, 10000)) {
            val result = discovery(album = { legacy(List(size) { row(it) }) }).discover(listOf("a"))
            assertEquals(List(size) { "id-$it" }, result.ids)
            assertEquals(size, result.references)
            assertEquals("legacy_embedded", result.mode)
        }
    }

    @Test fun versionUnavailableDoesNotDisableLegacyDiscovery() = runBlocking {
        val result = AlbumDiscovery(request = { path, _ ->
            if (path.first() == "server") throw DiscoveryFailure("http_404")
            legacy(listOf(JSONObject().put("id", "legacy")))
        }).discover(listOf("a"))
        assertNull(result.serverVersion)
        assertTrue(result.summary().contains("serverVersion=unavailable"))
        assertEquals(listOf("legacy"), result.ids)
    }

    @Test fun videoOnlyShortPageStillContinuesToImages() = runBlocking {
        val events = mutableListOf<String>()
        val result = discovery(events, { detail(it, 4) }) { _, n ->
            if (n == 1) page(listOf(row(1, "VIDEO"), row(2, "VIDEO")), "2")
            else page(listOf(row(3, "image"), row(4, "OTHER")))
        }.discover(listOf("a"))
        assertEquals(listOf("id-3"), result.ids)
        assertEquals(1, result.images)
        assertEquals(2, result.videos)
        assertEquals(1, result.unsupported)
        assertTrue(result.summary().contains("filtered=3"))
        assertTrue(events.last().contains("pages=2 refs=4 images=1 excluded=3 duplicates=0 eligible=1 complete=true"))
    }

    @Test fun emptyAndVideoOnlyConfirmNoEligibleImages() = runBlocking {
        val result = discovery(album = { detail(it, if (it == "empty") 0 else 1) }) { id, _ ->
            page(if (id == "empty") emptyList() else listOf(row(1, "VIDEO")))
        }.discover(listOf("empty", "video"))
        assertTrue(result.ids.isEmpty())
        assertEquals(1, result.videos)
        assertEquals(2, result.albumCount)
    }

    @Test fun deduplicatesWithinAcrossPagesAndAcrossAlbums() = runBlocking {
        val events = mutableListOf<String>()
        val result = discovery(events, { detail(it, 2) }) { id, n ->
            when {
                id == "b" -> page(listOf(row(2), row(3)))
                n == 1 -> page(listOf(row(1), row(1)), "2")
                else -> page(listOf(row(1), row(2)))
            }
        }.discover(listOf("a", "b"))
        assertEquals(listOf("id-1", "id-2", "id-3"), result.ids)
        assertEquals(6, result.references)
        assertEquals(3, result.uniqueAssets)
        assertTrue(result.summary().contains("duplicates=3 eligible=3"))
        assertTrue(events[1].contains("refs=4 images=4 excluded=0 duplicates=2"))
        assertTrue(events[2].contains("refs=2 images=2 excluded=0 duplicates=0"))
    }

    @Test fun malformedAndRepeatedContinuationFailsClosed() = runBlocking {
        val invalid = listOf("1", "3", "opaque", "", 2)
        for (token in invalid) {
            expectFailure("invalid_continuation") {
                discovery(album = { detail(it, 1) }) { _, _ -> page(listOf(row(1)), token) }
                    .discover(listOf("a"))
            }
        }
        expectFailure("missing_continuation") {
            discovery(album = { detail(it, 1) }) { _, _ ->
                page(listOf(row(1))).apply { getJSONObject("assets").remove("nextPage") }
            }.discover(listOf("a"))
        }
        expectFailure("invalid_continuation") {
            discovery(album = { detail(it, 2) }) { _, n -> page(listOf(row(n)), "2") }
                .discover(listOf("a"))
        }
    }

    @Test fun repeatedPageFailsEvenWhenRowsAreReordered() = runBlocking {
        expectFailure("repeated_page") {
            discovery(album = { detail(it, 2) }) { _, n ->
                if (n == 1) page(listOf(row(1), row(2)), "2") else page(listOf(row(2), row(1)))
            }.discover(listOf("a"))
        }
    }

    @Test fun missingFieldsAndCountMismatchAreNotEmptySuccesses() = runBlocking {
        expectFailure("unsupported_album_response") {
            discovery(album = { JSONObject() }).discover(listOf("a"))
        }
        expectFailure("malformed_response") {
            discovery(album = { JSONObject().put("assets", JSONObject.NULL) }).discover(listOf("a"))
        }
        expectFailure("album_count_mismatch") {
            discovery(album = { detail(it, 2) }) { _, _ -> page(listOf(row(1))) }.discover(listOf("a"))
        }
        expectFailure("missing_asset_id") {
            discovery(album = { legacy(listOf(JSONObject())) }).discover(listOf("a"))
        }
    }

    @Test fun networkFailureOnEitherPageHasSafeIncompleteDiagnostic() = runBlocking {
        for (failedPage in listOf(1, 2)) {
            val events = mutableListOf<String>()
            expectFailure("network_error albumSlot=1") {
                discovery(events, { detail(it, 2) }) { _, n ->
                    if (n == failedPage) throw DiscoveryFailure("network_error")
                    page(listOf(row(1)), "2")
                }.discover(listOf("private-album"))
            }
            assertTrue(events.last().contains("complete=false"))
            assertTrue(events.last().contains("pages=${failedPage - 1}"))
            assertFalse(events.joinToString().contains("private-album"))
            assertFalse(events.joinToString().contains("private.jpg"))
        }
    }

    @Test fun cancellationDoesNotFinishOrPublish() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val source = DiscoveryConfig(ImmichAuthConfig("https://example.invalid", "private"), listOf("a"), true)
        val refresh = DiscoveryRefresh().apply { updateConfig(source) }
        val seed = refresh.begin(source, 1)!!
        refresh.success(seed, listOf("old"), 2)
        val ticket = refresh.begin(source, 3)!!
        val work = async {
            try {
                val result = AlbumDiscovery(request = { path, body ->
                    when (path.first()) {
                        "server" -> JSONObject()
                        "albums" -> detail("a", 2)
                        else -> if (body!!.getInt("page") == 1) page(listOf(row(1)), "2") else {
                            entered.complete(Unit)
                            awaitCancellation()
                        }
                    }
                }, log = events::add).discover(listOf("a"))
                refresh.success(ticket, result.ids, 4)
            } finally {
                refresh.cancel(ticket)
            }
        }
        entered.await()
        work.cancelAndJoin()
        assertTrue(work.isCancelled)
        assertEquals(listOf("old"), refresh.urls)
        assertTrue(events.last().contains("complete=false"))
        assertNotNull(refresh.begin(source, 5))
    }

    @Test fun simulatedSearchPerformanceUsesMetadataOnly() = runBlocking {
        for (size in listOf(200, 201, 1000, 10000, 50000)) {
            var requests = 0
            val unique = size - (size - 1) / 500
            val source = AlbumDiscovery(request = { path, body ->
                requests++
                when (path.first()) {
                    "server" -> JSONObject().put("major", 3).put("minor", 0).put("patch", 0)
                    "albums" -> detail("a", unique)
                    "search" -> {
                        val n = body!!.getInt("page")
                        val pageSize = body.getInt("size")
                        val start = (n - 1) * pageSize
                        val stop = minOf(start + pageSize, size)
                        page((start until stop).map { row(if (it > 0 && it == start) it - 1 else it) },
                            if (stop < size) (n + 1).toString() else null)
                    }
                    else -> error("Unexpected non-metadata request")
                }
            })
            lateinit var result: DiscoveryResult
            val duration = measureTimeMillis { result = source.discover(listOf("a")) }
            assertEquals(size, result.references)
            assertEquals(unique, result.ids.size)
            assertEquals(2 + (size + 499) / 500, requests)
            println("discoveryPerformance size=$size requests=$requests eligible=$unique durationMs=$duration binaryRequests=0")
        }
    }

    @Test fun mockHttpExercisesRealMethodsBodyAndSafeFailureMapping() = runBlocking {
        val auth = ImmichAuthConfig("https://example.invalid/prefix", "private-key")
        val requests = mutableListOf<String>()
        val api = ImmichApiClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals(auth.apiKey, request.header("x-api-key"))
            val path = request.url.encodedPath.removePrefix("/prefix/api/")
            requests.add("${request.method} $path")
            val (code, json) = when (path) {
                "server/version" -> 200 to """{"major":3,"minor":0,"patch":0}"""
                "albums/a" -> 200 to detail("a", 2).toString()
                "search/metadata" -> {
                    val buffer = okio.Buffer()
                    request.body!!.writeTo(buffer)
                    val body = JSONObject(buffer.readUtf8())
                    assertEquals("a", body.getJSONArray("albumIds").getString(0))
                    if (body.getInt("page") == 1) 200 to page(listOf(row(1)), "2").toString()
                    else 200 to page(listOf(row(2))).toString()
                }
                "denied" -> 401 to auth.apiKey
                "server-error" -> 503 to auth.apiKey
                "malformed" -> 200 to "<html>${auth.apiKey}</html>"
                "offline" -> throw IOException(auth.serverUrl)
                else -> error("Unexpected path $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("mock")
                .code(code).body(json.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val events = mutableListOf<String>()
        val result = AlbumDiscovery(request = { path, body -> api.requestDiscovery(auth, path, body) },
            log = events::add).discover(listOf("a"))
        assertEquals("3.0.0", result.serverVersion)
        assertEquals(listOf("id-1", "id-2"), result.ids)
        assertEquals(listOf("GET server/version", "GET albums/a", "POST search/metadata", "POST search/metadata"), requests)
        for ((path, reason) in mapOf("denied" to "http_401", "server-error" to "http_503",
            "malformed" to "malformed_json", "offline" to "network_error")) {
            expectFailure(reason) { api.requestDiscovery(auth, listOf(path), null) }
        }
        assertFalse(events.joinToString().contains(auth.apiKey))
        assertFalse(events.joinToString().contains(auth.serverUrl))
    }

    private suspend fun expectFailure(reason: String, action: suspend () -> Unit) {
        try {
            action()
            fail("Expected $reason")
        } catch (failure: DiscoveryFailure) {
            assertTrue(failure.reason, failure.reason.startsWith(reason))
            assertFalse(failure.reason.contains("private-key"))
            assertFalse(failure.reason.contains("example.invalid"))
        }
    }
}
