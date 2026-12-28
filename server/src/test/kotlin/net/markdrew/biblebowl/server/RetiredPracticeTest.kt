package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.RetiredPractice
import kotlin.test.Test
import kotlin.test.assertEquals

class RetiredPracticeTest {

    /** Counts how often it's asked to erase old practice, and always fails at it. */
    private class Failing(val days: MutableList<Int> = mutableListOf()) : PracticeRepository by InMemoryPracticeRepository() {
        override fun eraseRetired(currentStudySet: String, today: Int): Int {
            days += today
            error("the database is away")
        }
    }

    @Test
    fun itRunsOnceADayAndAFailureStopsNobody() {
        val practice = Failing()
        val retired = RetiredPractice(practice) { "acts" }
        for (day in listOf(500, 500, 501, 501)) retired.eraseOncePerDay(day)
        assertEquals(listOf(500, 501), practice.days)
    }
}
