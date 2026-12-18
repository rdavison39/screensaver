package ca.thedavisons.screensaver

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoR6PolicyTest {
    @Test fun missingOrExcludedVpnRoutesAreRejected() {
        assertFalse(usableVpnRoute(emptyList()))
        assertFalse(usableVpnRoute(listOf(VpnRouteMatch(32,false,true))))
        assertFalse(usableVpnRoute(listOf(VpnRouteMatch(0,true,true), VpnRouteMatch(32,true,false))))
        assertFalse(usableVpnRoute(listOf(VpnRouteMatch(32,true,true), VpnRouteMatch(32,false,true))))
        assertTrue(usableVpnRoute(listOf(VpnRouteMatch(32,true,true))))
        assertTrue(usableVpnRoute(listOf(VpnRouteMatch(0,false,true), VpnRouteMatch(128,true,true))))
    }

    @Test fun spotifyReachabilityAndAuthorizationHaveDifferentStates() {
        assertEquals(HealthState.HEALTHY,spotifyResponse(200,true).state)
        assertEquals(HealthState.HEALTHY,spotifyResponse(204,true).state)
        assertEquals(HealthState.UNKNOWN,spotifyResponse(401,false).state)
        assertEquals(HealthState.DEGRADED,spotifyResponse(401,true).state)
        assertEquals(HealthState.DEGRADED,spotifyResponse(429,true).state)
    }

    @Test fun replacedOrClearedHandoffsCannotCompleteTheNextReveal() {
        val generations = HandoffGeneration()
        val firstReveal = generations.advance()
        assertTrue(generations.isCurrent(firstReveal))
        val nextReveal = generations.advance()
        assertFalse(generations.isCurrent(firstReveal))
        assertTrue(generations.isCurrent(nextReveal))
        generations.advance()
        assertFalse(generations.isCurrent(nextReveal))
    }

    @Test fun acceptsOnlyWholeCountsWithinOneToOneHundred() {
        for (value in listOf(1,7,10,100)) assertEquals(value,parseVideoFrequency(value.toString()))
        for (value in listOf("","0","101","1.7","garbage","99999999999999999999")) assertNull(parseVideoFrequency(value))
        assertEquals(10,videoFrequency(null))
        assertEquals(10,videoFrequency(101))
        assertEquals(7,videoFrequency(7))
    }

    @Test fun aDualPhotoCountsEachIdentityOnceHistoryAddsNothing() {
        val cadence = VideoCadence()
        cadence.beginPhotoDisplay()
        cadence.visible("one",true)
        cadence.visible("one",true)
        cadence.visible("two",true)
        assertTrue(cadence.due(2))
        assertFalse(cadence.due(3))
        cadence.visible("old",false)
        assertFalse(cadence.due(3))
    }

    @Test fun validatesPairWithoutExposingKeyThroughEndpoint() {
        val key = "synthetic-test-key-123456789"
        val setup = VideoPrepConfig.parse("https://prep.example.invalid/base",key)
        assertNotNull(setup)
        assertFalse(setup!!.endpoint.toString().contains(key))
        assertNull(VideoPrepConfig.parse("https://prep.example.invalid?credential=x",key))
        assertNull(VideoPrepConfig.parse("https://prep.example.invalid","short"))
        assertNull(VideoPrepConfig.parse("https://prep.example.invalid",""))
    }

    @Test fun failureNeverOverwritesLastSuccessfulObservation() {
        val ledger = HealthHistory()
        ledger.update(HealthReading(HealthState.HEALTHY,"OK",1000),2000)
        ledger.update(HealthReading(HealthState.OFFLINE,"Connection failed"),8000)
        assertEquals(1000L,ledger.lastSuccess)
        assertEquals(8000L,ledger.lastChecked)
        assertEquals("Connection failed",ledger.lastError)
        assertEquals(HealthState.OFFLINE,ledger.state(8000))
        assertEquals(HealthState.STALE,ledger.state(158_001))
    }

    @Test fun aWorkingPreparationServiceDoesNotImplyNasHealth() {
        val payload = JSONObject("""{"service":{"state":"healthy"},"upstream":{"state":"offline","reason":"upstream_unreachable"}}""")
        val result = preparationReadings(true,true,payload,null)
        assertEquals(HealthState.HEALTHY,result.getValue("prep").state)
        assertEquals(HealthState.OFFLINE,result.getValue("upstream").state)
        assertEquals(HealthState.UNKNOWN,result.getValue("storage_mount").state)
        assertEquals(HealthState.UNKNOWN,result.getValue("vpn").state)
    }

    @Test fun staleCollectorMeasurementsStayStaleAndRetainTheirTimestamp() {
        val payload = JSONObject("""{"service":{"state":"healthy"},"host":{"state":"stale","observed_at":100,
            "components":{"storage_mount":{"state":"healthy","reason":"measured"}}}}""")
        val result = preparationReadings(true,false,payload,null)
        assertEquals(HealthState.STALE,result.getValue("storage_mount").state)
        assertEquals(100_000L,result.getValue("storage_mount").observedAt)
        assertEquals(HealthState.HEALTHY,result.getValue("vpn").state)
    }
}
