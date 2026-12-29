package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.security.WrongCodes
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WrongCodesTest {

    private val clock = MovingClock(Instant.parse("2027-01-06T19:00:10Z"))
    private val codes = WrongCodes(clock)

    @Test
    fun sixtyInAMinuteAreTooMany() {
        repeat(59) { codes.add("here") }
        assertFalse(codes.isBlocked("here"))
        codes.add("here")
        assertTrue(codes.isBlocked("here"))
        assertFalse(codes.isBlocked("elsewhere"))
    }

    @Test
    fun aMinuteLaterTheyAreCountedAfresh() {
        repeat(60) { codes.add("here") }
        clock.now = clock.now.plusSeconds(59)
        assertTrue(codes.isBlocked("here"))
        clock.now = clock.now.plusSeconds(1)
        assertFalse(codes.isBlocked("here"))
        repeat(59) { codes.add("here") }
        assertFalse(codes.isBlocked("here"))
    }
}
