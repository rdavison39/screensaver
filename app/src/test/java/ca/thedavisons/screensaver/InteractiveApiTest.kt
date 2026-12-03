package ca.thedavisons.screensaver

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InteractiveApiTest {
    @Test fun metadataFieldsAndMissingValues() {
        val json = JSONObject("""{"originalFileName":"sample.jpg","localDateTime":"2024-07-18T14:34:00","exifInfo":{"city":"Banff","state":"Alberta","country":"Canada","model":"Camera","latitude":51.1,"longitude":-115.5,"description":null},"people":[{"name":"Example"},{"name":""}]}""")
        val summary = PhotoInformation.text(json)
        assertTrue(summary.contains("2024-07-18 14:34:00")); assertTrue(summary.contains("Banff, Alberta, Canada")); assertTrue(summary.contains("People: Example"))
        assertFalse(summary.contains("sample.jpg")); assertFalse(summary.contains("null"))
        val details = PhotoInformation.text(json,true); assertTrue(details.contains("sample.jpg")); assertTrue(details.contains("GPS: 51.1, -115.5")); assertFalse(details.contains("Description:"))
    }
    @Test fun noMetadataIsNotInvented() { assertEquals("No metadata available.",PhotoInformation.text(JSONObject())) }
    @Test fun onlyPinnedHttpsWithOriginAndTokenAccepted() {
        val secret = "a".repeat(64)
        assertTrue(MailSettings("https://192.168.0.115:8766",secret,secret).valid())
        for (url in listOf("http://192.168.0.115:8766","https://u:p@192.168.0.115","https://192.168.0.115/path","https://192.168.0.115/?q=1")) assertFalse(MailSettings(url,secret,secret).valid())
        assertFalse(MailSettings("https://192.168.0.115:8766","bad",secret).valid())
    }
    @Test fun photoRequestUsesExplicitArrays() {
        val payload = photoMailPayload(listOf("first", "second"), linkedSetOf("ron", "sonya"), "request")
        assertEquals(2, payload.getJSONArray("assets").length())
        assertEquals("second", payload.getJSONArray("assets").getString(1))
        assertEquals("ron", payload.getJSONArray("recipients").getString(0))
        assertEquals("request", payload.getString("requestId"))
        assertEquals(setOf("assets", "recipients", "requestId"), payload.keys().asSequence().toSet())
    }
    @Test fun failureTraceNeverIncludesExceptionMessages() {
        val error = java.io.IOException("secret-token", IllegalArgumentException("private asset"))
        assertEquals("IOException/IllegalArgumentException", mailFailureType(error))
    }
}
