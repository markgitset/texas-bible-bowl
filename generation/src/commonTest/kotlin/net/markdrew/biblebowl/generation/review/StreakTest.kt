package net.markdrew.biblebowl.generation.review

import kotlin.test.Test
import kotlin.test.assertEquals

/** Days are named from 2027-01-03, a Sunday. */
class StreakTest {

    private val sun = 20821
    private val mon = sun + 1
    private val tue = sun + 2
    private val wed = sun + 3
    private val thu = sun + 4
    private val fri = sun + 5
    private val sat = sun + 6

    @Test
    fun countsDaysInARow() = assertEquals(4, practiceStreak(setOf(sun, mon, tue, wed), today = wed))

    @Test
    fun todayIsNotMissedUntilItIsOver() = assertEquals(4, practiceStreak(setOf(sun, mon, tue, wed), today = thu))

    @Test
    fun oneMissedDayAWeekIsForgivenButNotCounted() =
        assertEquals(5, practiceStreak(setOf(sun, mon, wed, thu, fri), today = fri))

    @Test
    fun aSecondMissedDayInAWeekEndsIt() =
        assertEquals(2, practiceStreak(setOf(sun, mon, thu, fri), today = fri))

    @Test
    fun aMissedSaturdayAndSundayAreInDifferentWeeks() {
        val nextMon = sat + 2
        assertEquals(7, practiceStreak(setOf(sun, mon, tue, wed, thu, fri, nextMon), today = nextMon))
    }

    @Test
    fun nothingRecentIsNoStreak() {
        assertEquals(0, practiceStreak(emptySet(), today = wed))
        assertEquals(0, practiceStreak(setOf(wed - 21), today = wed))
    }
}
