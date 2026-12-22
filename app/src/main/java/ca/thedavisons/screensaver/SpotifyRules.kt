package ca.thedavisons.screensaver

internal data class SpotifyPlaylist(val id: String, val name: String) {
    val uri get() = "spotify:playlist:$id"
}
internal data class SpotifyDevice(val id: String, val name: String, val restricted: Boolean, val type: String = "", val active: Boolean = false)
internal data class SpotifyPlayback(val deviceId: String, val contextUri: String, val playing: Boolean, val track: String, val artist: String, val repeatState: String = "", val shuffleState: Boolean? = null, val progressMs: Long? = null, val durationMs: Long? = null)
internal data class SpotifyAccount(val id: String, val name: String)
internal object SpotifyRules {
    fun eligible(d: SpotifyDevice) = d.id.isNotBlank() && d.id != "null" && !d.restricted
    fun targetError(devices: List<SpotifyDevice>, name: String): String {
        val matches=devices.filter { it.name == name }
        return when {
            matches.isEmpty() -> "TV '$name' not found for this Spotify account. Open Spotify on the TV and sign in to the selected account, then refresh devices. Your playlist is retained."
            matches.none(::eligible) -> "Spotify found '$name' but does not expose a controllable device."
            matches.count(::eligible)>1 -> "Multiple controllable devices named '$name'. Select a uniquely named TV in Settings."
            else -> "TV available"
        }
    }
    fun accountChanged(oldId: String?, newId: String): Boolean = oldId != newId
    fun retainedPlaylist(selected: SpotifyPlaylist?, available: List<SpotifyPlaylist>): SpotifyPlaylist? =
        selected?.let { p -> available.firstOrNull { it.id == p.id } }
    fun canRecover(state: SpotifyPlayback?, deviceId: String?, uri: String?, wantsMusic: Boolean, pausedChecks: Int, attempted: Boolean): Boolean =
        wantsMusic && pausedChecks >= 2 && !attempted && owns(state,deviceId,uri) && state?.playing == false

    fun target(devices: List<SpotifyDevice>, name: String): SpotifyDevice? =
        devices.filter { it.name == name && eligible(it) }.singleOrNull()
    fun owns(state: SpotifyPlayback?, deviceId: String?, uri: String?): Boolean =
        deviceId != null && uri != null && state?.deviceId == deviceId && state.contextUri == uri
    fun filter(playlists: List<SpotifyPlaylist>, query: String) = playlists.filter { it.name.contains(query.trim(), ignoreCase = true) }
    fun pageStart(index: Int, count: Int, visible: Int): Int =
        (index - visible / 2).coerceIn(0, (count - visible).coerceAtLeast(0))
}
