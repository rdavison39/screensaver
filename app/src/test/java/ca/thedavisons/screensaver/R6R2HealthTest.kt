package ca.thedavisons.screensaver

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class R6R2HealthTest {
    @Test fun failedPlaybackReadDoesNotInvalidateAcceptedControls() {
        val store=SpotifyEvidence()
        val write=store.begin("test-account",SpotifySignal.CONTROLS)
        store.finish(write,SpotifyReading("Next accepted",1_000))
        val read=store.begin("test-account",SpotifySignal.PLAYBACK)
        store.finish(read,SpotifyReading("Playback details timed out",2_000,SpotifyIssue.TIMEOUT))
        val details=store.snapshot("test-account")
        assertEquals("Next accepted",details[SpotifySignal.CONTROLS]?.label)
        assertTrue(details[SpotifySignal.CONTROLS]?.authenticated == true)
        assertEquals("Playback details timed out",spotifyOverlayStatus("",details[SpotifySignal.PLAYBACK],2_500))
        assertEquals("",spotifyOverlayStatus("",details[SpotifySignal.PLAYBACK],80_000))
        assertTrue(details[SpotifySignal.PLAYBACK]?.detail(80_000)?.startsWith("Stale") == true)
    }

    @Test fun obsoleteRequestsAndAccountChangesCannotOverwriteStatus() {
        val store=SpotifyEvidence()
        val stale=store.begin("a",SpotifySignal.PLAYBACK)
        val fresh=store.begin("a",SpotifySignal.PLAYBACK)
        store.finish(fresh,SpotifyReading("No active player",2_000))
        store.finish(stale,SpotifyReading("old",1_000))
        assertEquals("No active player",store.snapshot("a")[SpotifySignal.PLAYBACK]?.label)
        val other=store.begin("b",SpotifySignal.PLAYBACK)
        store.finish(stale,SpotifyReading("old account",3_000))
        assertTrue(store.snapshot("b").isEmpty())
        store.reset()
        store.finish(other,SpotifyReading("old session",3_500))
        assertTrue(store.snapshot("b").isEmpty())
    }

    @Test fun spotifyFailuresRemainCapabilitySpecific() {
        assertEquals(SpotifyIssue.AUTH,spotifyHttpIssue(401))
        assertEquals(SpotifyIssue.PERMISSION,spotifyHttpIssue(403))
        assertEquals(SpotifyIssue.NO_DEVICE,spotifyHttpIssue(404))
        assertEquals(SpotifyIssue.RATE_LIMIT,spotifyHttpIssue(429))
        assertEquals(SpotifyIssue.TIMEOUT,spotifyIssue(java.net.SocketTimeoutException()))
        assertEquals(SpotifyIssue.NETWORK,spotifyIssue(java.net.UnknownHostException()))
        assertEquals(SpotifyIssue.TLS,spotifyIssue(javax.net.ssl.SSLException("synthetic")))
    }

    @Test fun mountAndUnmonitoredReadDoNotInventDownstreamVerification() {
        val input=JSONObject("""{"version":"2.10.0-dev1-r6-r2","service":{"state":"healthy","cached_clips":3},
            "host":{"state":"healthy","observed_at":100,
            "components":{"storage_mount":{"state":"healthy","reason":"measured","mount_type":"cifs"},
                "media_read":{"state":"not_monitored","reason":"no_sentinel"}}}}""")
        val rows=preparationReadings(true,false,input,null)
        assertEquals("3",rows.getValue("prep").fields["Ready temporary clips"])
        assertEquals(HealthState.HEALTHY,rows.getValue("storage_mount").state)
        assertEquals("cifs",rows.getValue("storage_mount").fields["Observed filesystem"])
        assertEquals(HealthState.NOT_MONITORED,rows.getValue("media_read").state)
        assertEquals(HealthState.NOT_MONITORED,rows.getValue("immich_postgres").state)
        assertEquals(HealthState.UNKNOWN,rows.getValue("upstream").state)
    }
}
