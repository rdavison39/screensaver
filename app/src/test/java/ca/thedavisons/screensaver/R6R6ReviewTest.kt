package ca.thedavisons.screensaver

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class R6R6ReviewTest {
    private fun key(n: Int) = n.toString(16).padStart(64,'0')

    @Test fun quarantineSurvivesLargeLibraryRestartAndExpires() {
        val quarantine=VideoQuarantine()
        repeat(3_607) { quarantine.mark(key(it),1_000L) }
        val restarted=VideoQuarantine.decode(quarantine.encode(1_001L))
        assertTrue(restarted.contains(key(0),1_001L))
        assertTrue(restarted.contains(key(3_606),1_001L))
        assertFalse(restarted.contains(key(0),1_000L+6*60*60_000L))
        assertFalse(VideoQuarantine.decode(restarted.encode(1_000L+6*60*60_000L))
            .contains(key(0),1_000L+6*60*60_000L))
    }

    @Test fun incompatibleAssetsLeaveThePoolWhileTransientUnseenKeepTheirPlaces() {
        val rotation=VideoRotation()
        val quarantine=VideoQuarantine()
        val now=1_000L
        val all=setOf(key(1),key(2),key(3))
        quarantine.mark(key(3),now)
        val eligible=all.filterNot { quarantine.contains(it,now) }.toSet()
        val first=rotation.select(eligible,emptySet(),emptySet(),Random(1),true)!!
        rotation.present(first)
        val second=rotation.select(eligible,emptySet(),emptySet(),Random(2),true)!!
        assertNotEquals(first.asset,second.asset)
        rotation.present(second)
        val next=rotation.select(eligible,emptySet(),emptySet(),Random(3),true)!!
        assertTrue(next.newCycle)
        assertTrue(next.asset in eligible)
        assertNull(rotation.select(all,setOf(key(3)),emptySet(),Random(3),false))
        val afterExpiry=all.filterNot { quarantine.contains(it,now+6*60*60_000L) }.toSet()
        assertEquals(all,afterExpiry)
        assertEquals(key(3),rotation.select(afterExpiry,emptySet(),emptySet(),Random(3),true)?.asset)
    }

    private fun preferences(values: MutableMap<String,Any>): SharedPreferences {
        lateinit var prefs: SharedPreferences
        lateinit var editor: SharedPreferences.Editor
        val loader=SharedPreferences::class.java.classLoader
        editor=Proxy.newProxyInstance(loader,arrayOf(SharedPreferences.Editor::class.java)) { _,method,args ->
            when(method.name) {
                "putString","putInt","putBoolean" -> { values[args!![0] as String]=args[1]!!; editor }
                "remove" -> { values.remove(args!![0] as String); editor }
                "clear" -> { values.clear(); editor }
                "apply","commit" -> if(method.name=="commit") true else null
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences.Editor
        prefs=Proxy.newProxyInstance(loader,arrayOf(SharedPreferences::class.java)) { _,method,args ->
            when(method.name) {
                "getString","getInt","getBoolean" -> values[args!![0] as String] ?: args[1]
                "edit" -> editor
                "contains" -> values.containsKey(args!![0] as String)
                else -> throw IllegalStateException(method.name)
            }
        } as SharedPreferences
        return prefs
    }

    @Test fun legacyTvPolicyMigratesOnceToSingleMaximum35() {
        val tv=mutableMapOf<String,Any>("mode" to "RELATIVE","relative" to 15,
            "fixed" to 15,"maximum" to 25,"fade" to true,"respectMute" to true,"last" to 28)
        val prefs=preferences(tv)
        val policy=StartupVolumeSettings.readPreferences(prefs, 35)
        assertEquals(35,policy.maximum)
        assertEquals(35,tv["maximum"])
        assertEquals(true,tv["single_maximum_migrated"])
        assertFalse(tv.containsKey("mode"))
        assertFalse(tv.containsKey("relative"))
        assertFalse(tv.containsKey("fixed"))
        assertFalse(tv.containsKey("fade"))
        assertFalse(tv.containsKey("respectMute"))
        assertFalse(tv.containsKey("last"))
        assertEquals(35,StartupVolumeSettings.readPreferences(preferences(tv), 15).maximum)
    }

    @Test fun migrationUsesDeviceMaximumWhenLowerThan35() {
        val legacy=mutableMapOf<String,Any>("mode" to "MATCH","maximum" to 60,"r6_volume_migrated" to true)
        val prefs=preferences(legacy)
        val policy=StartupVolumeSettings.readPreferences(prefs, 15)
        assertEquals(15,policy.maximum)
        assertEquals(15,legacy["maximum"])
        assertEquals(true,legacy["single_maximum_migrated"])
    }

    @Test fun subsequentMaximumChangesPersistAcrossRestartAndDoNotRemigrate() {
        val values=mutableMapOf<String,Any>()
        val prefs=preferences(values)
        assertEquals(35,StartupVolumeSettings.readPreferences(prefs, 35).maximum)
        StartupVolumeSettings.savePreferences(prefs, StartupVolumePolicy(50))
        val restarted=StartupVolumeSettings.readPreferences(preferences(values), 15)
        assertEquals(50,restarted.maximum)
        assertEquals(true,values["single_maximum_migrated"])
        assertFalse(values.containsKey("mode"))
    }

    @Test fun oldCustomModesMigrateOnceToSingleDefault35() {
        val legacy=mutableMapOf<String,Any>("mode" to "FIXED","fixed" to 20,
            "maximum" to 60,"relative" to 15,"r6_volume_migrated" to true)
        val policy=StartupVolumeSettings.readPreferences(preferences(legacy), 35)
        assertEquals(35,policy.maximum)
        assertEquals(true,legacy["single_maximum_migrated"])
        assertFalse(legacy.containsKey("mode"))
        assertFalse(legacy.containsKey("fixed"))
        assertFalse(legacy.containsKey("relative"))
    }

    @Test fun volumeGuardClaimsOnceAndProtectsManualOrChangedVolume() {
        val session=StartupVolumeGuard()
        assertTrue(session.claim())
        assertFalse(session.claim())
        assertTrue(session.mayRestore(true,true,35,35))
        assertFalse(session.mayRestore(false,true,35,35))
        assertFalse(session.mayRestore(true,true,35,34))
        session.userVolume()
        assertFalse(session.mayRestore(true,true,35,35))
        assertFalse(session.claim())
    }
}
