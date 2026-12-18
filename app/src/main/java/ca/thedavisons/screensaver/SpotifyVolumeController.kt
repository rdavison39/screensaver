package ca.thedavisons.screensaver

import android.content.Context
import android.media.AudioManager
import android.util.Log

internal class StartupVolumeGuard {
    private var attempted = false
    private var manual = false
    fun claim(): Boolean {
        if (attempted) return false
        attempted = true
        return true
    }
    fun userVolume() { manual = true }
    fun isManual() = manual
    fun mayRestore(safe: Boolean, changed: Boolean, expected: Int, current: Int): Boolean =
        safe && changed && !manual && current == expected
}

internal interface StartupVolumePort {
    fun current(): Int
    fun muted(): Boolean
    fun max(): Int
    fun min(): Int
    fun isVolumeFixed(): Boolean
    fun setVolume(value: Int)
    fun mute()
    fun readPolicy(): StartupVolumePolicy
    fun report(message: String)
    /** Sanitized audio-route diagnostic; default empty for test ports. */
    fun route(): String = ""
}

internal class StartupVolumeOwnership {
    private var owner: SpotifyVolumeController? = null
    fun isOwner(candidate: SpotifyVolumeController) = owner === candidate
    /** Makes candidate the owner and returns the superseded owner, if any. */
    fun acquire(candidate: SpotifyVolumeController): SpotifyVolumeController? {
        val previous = owner?.takeIf { it !== candidate }
        owner = candidate
        return previous
    }
    fun release(candidate: SpotifyVolumeController) { if (owner === candidate) owner = null }
}

internal object StartupVolumeSettings {
    const val DEFAULT_MAXIMUM = 35
    private const val KEY_MAXIMUM = "maximum"
    private const val KEY_MIGRATED = "single_maximum_migrated"
    private fun prefs(c: Context) = c.getSharedPreferences("spotify_startup_volume", Context.MODE_PRIVATE)
    internal fun deviceMaximum(c: Context): Int = runCatching {
        (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }.getOrDefault(DEFAULT_MAXIMUM).coerceAtLeast(0)
    internal fun initialMaximum(deviceMax: Int?): Int =
        if (deviceMax != null && deviceMax > 0) minOf(DEFAULT_MAXIMUM, deviceMax) else DEFAULT_MAXIMUM
    fun read(c: Context, deviceMax: Int? = null): StartupVolumePolicy =
        readPreferences(prefs(c), initialMaximum(deviceMax ?: deviceMaximum(c)))
    internal fun readPreferences(p: android.content.SharedPreferences, defaultMaximum: Int = DEFAULT_MAXIMUM): StartupVolumePolicy {
        if (p.getBoolean(KEY_MIGRATED, false)) {
            return StartupVolumePolicy(p.getInt(KEY_MAXIMUM, defaultMaximum).coerceAtLeast(0))
        }
        val replacement = StartupVolumePolicy(initialMaximum(defaultMaximum))
        savePreferences(p, replacement)
        return replacement
    }
    fun save(c: Context, p: StartupVolumePolicy) = savePreferences(prefs(c), p)
    internal fun savePreferences(prefs: android.content.SharedPreferences, p: StartupVolumePolicy) {
        prefs.edit().clear().putInt(KEY_MAXIMUM, p.maximum.coerceAtLeast(0))
            .putBoolean(KEY_MIGRATED, true).apply()
    }
}

internal class AndroidStartupVolumePort(private val c: Context) : StartupVolumePort {
    private val audio = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val stream = AudioManager.STREAM_MUSIC
    override fun current() = audio.getStreamVolume(stream)
    override fun muted() = audio.isStreamMute(stream)
    override fun max() = audio.getStreamMaxVolume(stream)
    override fun min() = if(android.os.Build.VERSION.SDK_INT>=28) audio.getStreamMinVolume(stream) else 0
    override fun isVolumeFixed() = audio.isVolumeFixed
    override fun setVolume(value: Int) { audio.setStreamVolume(stream,value,0) }
    override fun mute() { audio.adjustStreamVolume(stream,AudioManager.ADJUST_MUTE,0) }
    override fun readPolicy() = StartupVolumeSettings.read(c, max())
    override fun report(message: String) { Log.i("ScreenSaverVolume",message) }
    override fun route(): String = runCatching {
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { device ->
            when (device.type) {
                android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
                android.media.AudioDeviceInfo.TYPE_HDMI -> "hdmi"
                android.media.AudioDeviceInfo.TYPE_HDMI_ARC -> "hdmi_arc"
                else -> if (android.os.Build.VERSION.SDK_INT >= 31 &&
                    device.type == android.media.AudioDeviceInfo.TYPE_HDMI_EARC) "hdmi_earc" else null
            }
        }.distinct().joinToString(",")
        val systemAudio = runCatching {
            android.provider.Settings.Global.getInt(c.contentResolver, "hdmi_system_audio_control_enabled", -1)
        }.getOrDefault(-1)
        "outputs=${outputs.ifBlank { "none" }} systemAudio=$systemAudio"
    }.getOrElse { "outputs=unknown systemAudio=unknown" }
}

