package ca.thedavisons.screensaver
import org.junit.Assert.assertEquals
import org.junit.Test
class StartupVolumePolicyTest {
    @Test fun defaultsCapNetflix() { assertEquals(25,StartupVolumePolicy().target(50,100,null)) }
    @Test fun defaultsReduceQuietTV() { assertEquals(15,StartupVolumePolicy().target(20,100,null)) }
    @Test fun matchStillCapped() { assertEquals(25,StartupVolumePolicy(mode=StartupVolumeMode.MATCH).target(40,100,null)) }
    @Test fun fixedUsesDeviceScale() { assertEquals(3,StartupVolumePolicy(mode=StartupVolumeMode.FIXED).target(10,20,null)) }
    @Test fun lastUsesPercentage() { assertEquals(20,StartupVolumePolicy(mode=StartupVolumeMode.LAST).target(40,100,20)) }
    @Test fun lastFallback() { assertEquals(12,StartupVolumePolicy(mode=StartupVolumeMode.LAST).target(12,100,null)) }
    @Test fun zeroAndMinimum() { assertEquals(0,StartupVolumePolicy().target(0,100,null)); assertEquals(1,StartupVolumePolicy().target(0,15,null,1)) }
}
