package ca.thedavisons.screensaver

import org.junit.Assert.*
import org.junit.Test

class SpotifyRulesTest {
    private val tv=SpotifyDevice("tv","Sony",false)
    private val phone=SpotifyDevice("phone","Phone",false)
    private val playlist=SpotifyPlaylist("abc","Country")
    @Test fun onlyExactUnrestrictedTarget() {
        assertEquals(tv,SpotifyRules.target(listOf(phone,tv),"Sony"))
        assertNull(SpotifyRules.target(listOf(phone),"Sony"))
        assertNull(SpotifyRules.target(listOf(tv.copy(restricted=true)),"Sony"))
        assertNull(SpotifyRules.target(listOf(tv,tv.copy(id="second")),"Sony"))
        assertNull(SpotifyRules.target(listOf(tv.copy(id="")),"Sony"))
    }
    @Test fun stopGuardRequiresSameDeviceAndPlaylist() {
        val state=SpotifyPlayback("tv",playlist.uri,true,"Track","Artist")
        assertTrue(SpotifyRules.owns(state,"tv",playlist.uri))
        assertFalse(SpotifyRules.owns(state.copy(deviceId="phone"),"tv",playlist.uri))
        assertFalse(SpotifyRules.owns(state.copy(contextUri="spotify:playlist:other"),"tv",playlist.uri))
        assertFalse(SpotifyRules.owns(null,"tv",playlist.uri))
        assertFalse(SpotifyRules.owns(state,null,playlist.uri))
        assertFalse(SpotifyRules.owns(state,"tv",null))
    }
    @Test fun allPlaylistsRemainSelectable() {
        val items=(1..127).map { SpotifyPlaylist("$it","Playlist $it") }
        assertEquals(127,SpotifyRules.filter(items,"").size)
        assertEquals(listOf(items.last()),SpotifyRules.filter(items," PLAYLIST 127 "))
        assertEquals(0,SpotifyRules.pageStart(0,127,5))
        assertEquals(122,SpotifyRules.pageStart(126,127,5))
        assertEquals(0,SpotifyRules.pageStart(0,0,5))
        for(i in items.indices) { val first=SpotifyRules.pageStart(i,items.size,5); assertTrue(i in first until minOf(first+5,items.size)) }
    }
    @Test fun accountSwitchAndSelectionValidation() {
        assertTrue(SpotifyRules.accountChanged(null,"new"))
        assertTrue(SpotifyRules.accountChanged("old","new"))
        assertFalse(SpotifyRules.accountChanged("same","same"))
        assertNull(SpotifyRules.retainedPlaylist(playlist,listOf(SpotifyPlaylist("other","Other"))))
        assertEquals(playlist.copy(name="Renamed"),SpotifyRules.retainedPlaylist(playlist,listOf(playlist.copy(name="Renamed"))))
    }
    @Test fun preciseDeviceErrorsAndInvalidIds() {
        assertTrue(SpotifyRules.targetError(listOf(phone),"Sony").contains("not found"))
        assertTrue(SpotifyRules.targetError(listOf(tv.copy(restricted=true)),"Sony").contains("does not expose"))
        assertTrue(SpotifyRules.targetError(listOf(tv,tv.copy(id="second")),"Sony").contains("Multiple"))
        assertNull(SpotifyRules.target(listOf(tv.copy(id="null")),"Sony"))
        assertEquals("TV available",SpotifyRules.targetError(listOf(tv),"Sony"))
    }
    @Test fun recoveryOnlyForOwnedUnexpectedPause() {
        val paused=SpotifyPlayback("tv",playlist.uri,false,"Track","Artist")
        assertTrue(SpotifyRules.canRecover(paused,"tv",playlist.uri,true,2,false))
        assertFalse(SpotifyRules.canRecover(paused,"tv",playlist.uri,false,2,false))
        assertFalse(SpotifyRules.canRecover(paused,"tv",playlist.uri,true,1,false))
        assertFalse(SpotifyRules.canRecover(paused,"tv",playlist.uri,true,2,true))
        assertFalse(SpotifyRules.canRecover(paused.copy(playing=true),"tv",playlist.uri,true,2,false))
        assertFalse(SpotifyRules.canRecover(paused.copy(deviceId="phone"),"tv",playlist.uri,true,2,false))
        assertFalse(SpotifyRules.canRecover(paused.copy(contextUri="other"),"tv",playlist.uri,true,2,false))
        assertFalse(SpotifyRules.canRecover(null,"tv",playlist.uri,true,2,false))
    }
    @Test fun unavailableDeviceGuidancePreservesPlaylist() {
        val message=SpotifyRules.targetError(emptyList(),"Sony")
        assertTrue(message.contains("sign in to the selected account"))
        assertTrue(message.contains("playlist is retained"))
    }
}
