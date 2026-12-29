package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameTuneTest {

    @Test
    fun theLobbyAndTheClockHaveTheirOwnTunes() {
        assertEquals(GameTune.LOBBY, gameTune(GamePhase.LOBBY, winnersShown = false, places = 0))
        assertEquals(GameTune.THINKING, gameTune(GamePhase.ANSWERING, winnersShown = false, places = 0))
    }

    @Test
    fun itIsQuietWhileSomeoneReadsOrTalks() {
        for (phase in listOf(GamePhase.SETUP, GamePhase.READING, GamePhase.ANSWER, GamePhase.INTERRUPTED)) {
            assertNull(gameTune(phase, winnersShown = false, places = 0), "$phase")
        }
    }

    @Test
    fun theDrumsRollUntilTheWinnersAreShown() {
        assertEquals(GameTune.DRUMROLL, gameTune(GamePhase.PODIUM, winnersShown = false, places = 0))
        assertEquals(GameTune.FANFARE, gameTune(GamePhase.PODIUM, winnersShown = true, places = 3))
    }

    @Test
    fun nobodyOnThePodiumMeansNoFanfare() {
        assertNull(gameTune(GamePhase.PODIUM, winnersShown = true, places = 0))
    }

    @Test
    fun theThinkingTuneQuickensInAFewSteps() {
        assertEquals(7, (0L..20_000L step 50).map { thinkingSpeed(it, 20) }.distinct().size)
    }

    @Test
    fun theThinkingTuneQuickensAsTimeRunsOut() {
        assertEquals(1.0, thinkingSpeed(remainingMs = 20_000, seconds = 20))
        assertEquals(1.0, thinkingSpeed(remainingMs = 10_000, seconds = 20))
        assertTrue(thinkingSpeed(3_000, 20) > thinkingSpeed(8_000, 20))
        assertEquals(1.3, thinkingSpeed(remainingMs = 0, seconds = 20))
        assertEquals(1.3, thinkingSpeed(remainingMs = -500, seconds = 20))
    }

    @Test
    fun aShortQuestionStartsAtTheUsualSpeedToo() {
        assertEquals(1.0, thinkingSpeed(remainingMs = 10_000, seconds = 10))
        assertEquals(1.0, thinkingSpeed(remainingMs = 5_000, seconds = 10))
    }
}
