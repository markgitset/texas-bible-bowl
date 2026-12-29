package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.HeadStartSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScoringTest {

    private val limit = 20_000L

    @Test
    fun twoFastRightAnswersNeverBeatThreeSlowOnes() {
        assertTrue(2 * points(true, 0, limit, speedBonus = true) < 3 * points(true, limit, limit, speedBonus = true))
    }

    @Test
    fun speedFallsSteadilyToNothing() {
        fun at(ms: Long) = points(true, ms, limit, speedBonus = true)
        assertEquals(listOf(1200, 1150, 1100, 1050, 1000), listOf(0L, 5_000, 10_000, 15_000, 20_000).map(::at))
        assertEquals(1000, points(true, 0, limit, speedBonus = false))
        assertEquals(0, points(false, 0, limit, speedBonus = true))
    }

    @Test
    fun aTimeThatCouldNotBeTrueIsRaised() {
        assertEquals(5_000, creditedMs(claimedMs = 0, serverMs = 8_000, limitMs = limit))
        assertEquals(2_000, creditedMs(claimedMs = 2_000, serverMs = 4_500, limitMs = limit))
        assertEquals(0, creditedMs(claimedMs = -50, serverMs = 1_000, limitMs = limit))
        assertEquals(limit, creditedMs(claimedMs = 90_000, serverMs = 21_000, limitMs = limit))
        assertEquals(limit, creditedMs(claimedMs = 0, serverMs = 90_000, limitMs = limit))
    }

    @Test
    fun headStartsMatchTheDesign() {
        assertEquals(
            listOf(4000, 4000, 2000, 1000, 500, 0, 0),
            listOf(30, 50, 70, 80, 85, 90, 100).map { headStart(it, questions = 20) },
        )
        assertEquals(listOf(2000, 1000, 500), listOf(50, 70, 80).map { headStart(it, questions = 10) })
        assertEquals(listOf(0, 1000, 2000, 4000), HeadStartSize.entries.map { headStart(it, questions = 20) })
    }

    @Test
    fun aShareMovesAtMostFivePointsAGame() {
        assertEquals(65, shareAfterGame(60, right = 20, answered = 20))
        assertEquals(55, shareAfterGame(60, right = 0, answered = 20))
        assertEquals(60, shareAfterGame(60, right = 12, answered = 20))
        assertEquals(63, shareAfterGame(60, right = 10, answered = 16)) // 62.5%
        assertEquals(100, shareAfterGame(98, right = 20, answered = 20))
        assertEquals(60, shareAfterGame(60, right = 9, answered = 9), "too few to go by")
        assertEquals(65, shareAfterGame(60, right = 10, answered = 10))
    }

    @Test
    fun someoneNewStartsFromTheirDivision() {
        val shares = listOf(null, Division.ELEMENTARY, Division.JUNIOR, Division.SENIOR, Division.ADULT).map(::startingShare)
        assertEquals(listOf(50, 55, 70, 80, 85), shares)
    }

    @Test
    fun equalScoresShareAPlace() {
        val scores = mapOf("Ann" to 10, "Ben" to 30, "Cal" to 30, "Dot" to 20, "Eli" to 10)
        assertEquals(
            listOf(1 to "Ben", 1 to "Cal", 3 to "Dot", 4 to "Ann", 4 to "Eli"),
            scores.keys.toList().ranked { scores.getValue(it) },
        )
        assertEquals(emptyList(), emptyList<String>().ranked { 0 })
    }
}
