package ca.thedavisons.screensaver
import org.junit.Assert.*
import org.junit.Test
class SpotifyRenewalTest {
    @Test fun monthEnd() { assertEquals("2027-02-28",SpotifyRenewal.estimatedExpiry("2026-08-31")) }
    @Test fun leapYear() { assertEquals("2028-02-29",SpotifyRenewal.estimatedExpiry("2027-08-31")) }
    @Test fun thresholds() { assertNull(SpotifyRenewal.warning("2026-01-01","2026-05-01")); assertNotNull(SpotifyRenewal.warning("2026-01-01","2026-06-01")); assertNotNull(SpotifyRenewal.warning("2026-01-01","2026-06-24")); assertNotNull(SpotifyRenewal.warning("2026-01-01","2026-07-01")) }
}
