package ca.thedavisons.screensaver.immich
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class MetadataDiscoveryTest {
    @Test fun cursorAndDedup() = runBlocking {
        var page = 0
        val result = MetadataDiscovery { _, body ->
            assertTrue(body!!.getJSONObject("filter").getJSONObject("hasPeople").getBoolean("eq"))
            page++
            JSONObject(if (page == 1) """{"assets":{"items":[{"id":"a","type":"IMAGE"}],"nextCursor":"next"}}""" else """{"assets":{"items":[{"id":"a","type":"IMAGE"},{"id":"b","type":"IMAGE"}],"nextCursor":null}}""")
        }.discover(PhotoSource.PEOPLE)
        assertEquals(listOf("a","b"), result.ids)
        assertEquals(2,page)
    }
}
