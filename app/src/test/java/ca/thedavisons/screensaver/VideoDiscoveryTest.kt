package ca.thedavisons.screensaver

import ca.thedavisons.screensaver.immich.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoDiscoveryTest {
    private val auth=ImmichAuthConfig("http://localhost","test-only")
    private fun page(id: String, cursor: String?): JSONObject = JSONObject().put("assets",JSONObject()
        .put("items",JSONArray().put(JSONObject().put("id",id).put("type","VIDEO").put("visibility","timeline")))
        .put("nextCursor",cursor ?: JSONObject.NULL))
    @Test fun peopleFilterOnEveryPage() = runBlocking {
        var calls=0
        val discovery=VideoDiscovery { _, path, body ->
            assertEquals(listOf("search","metadata"),path)
            val filter=body!!.getJSONObject("filter")
            assertEquals("VIDEO",filter.getJSONObject("type").getString("eq"))
            assertTrue(filter.getJSONObject("hasPeople").getBoolean("eq"))
            assertEquals("timeline",filter.getJSONObject("visibility").getString("eq"))
            calls++
            if(calls==1) { assertFalse(body.has("cursor")); page("a","next") }
            else { assertEquals("next",body.getString("cursor")); page("b",null) }
        }
        assertEquals(listOf("a","b"),discovery.load(VideoScope(auth,null,true)).durations.keys.toList())
        assertEquals(2,calls)
    }
    @Test fun explicitAllOmitsPeopleFilter() = runBlocking {
        val discovery=VideoDiscovery { _,_,body ->
            assertFalse(body!!.getJSONObject("filter").has("hasPeople")); page("a",null)
        }
        assertEquals(listOf("a"),discovery.load(VideoScope(auth,null,false)).durations.keys.toList())
    }
    @Test fun originalDurationUsesMillisAndMissingOrInvalidValuesRemainUnknown() = runBlocking {
        val rows = JSONArray()
        for ((id, value) in listOf("first" to 1999L, "second" to 2000L, "third" to JSONObject.NULL,
            "fourth" to -1, "fifth" to "bad")) {
            rows.put(JSONObject().put("id", id).put("type", "VIDEO").put("visibility", "timeline").put("duration", value))
        }
        val response = JSONObject().put("assets", JSONObject().put("items", rows).put("nextCursor", JSONObject.NULL))
        val inventory = VideoDiscovery { _, _, _ -> response }.load(VideoScope(auth, null)).durations
        assertEquals(mapOf("first" to 1999L, "second" to 2000L, "third" to null, "fourth" to null, "fifth" to null), inventory)
    }

    @Test fun filterFailureNeverRetriesUnrestricted() = runBlocking {
        var calls=0
        val discovery=VideoDiscovery { _,_,body ->
            calls++; assertTrue(body!!.getJSONObject("filter").getJSONObject("hasPeople").getBoolean("eq"))
            throw DiscoveryFailure("test_denied")
        }
        try { discovery.load(VideoScope(auth,null,true)); fail("Expected failure") }
        catch(e: DiscoveryFailure) { assertEquals("test_denied",e.reason) }
        assertEquals(1,calls)
    }
}
