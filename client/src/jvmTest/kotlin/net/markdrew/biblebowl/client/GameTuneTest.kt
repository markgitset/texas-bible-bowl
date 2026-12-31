package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameTuneTest {

    @Test
    fun musicPlaysFromTheLobbyToTheLastAnswer() {
        assertEquals(GameTune.LOBBY, gameTune(GamePhase.LOBBY, winnersShown = false, places = 0))
        for (phase in listOf(GamePhase.COUNTDOWN, GamePhase.RACING, GamePhase.READING, GamePhase.ANSWERING, GamePhase.ANSWER, GamePhase.INTERRUPTED)) {
            assertEquals(GameTune.THINKING, gameTune(phase, winnersShown = false, places = 0), "$phase")
        }
    }

    @Test
    fun theDrumsRollUntilTheWinnersAreShown() {
        assertEquals(GameTune.DRUMROLL, gameTune(GamePhase.PODIUM, winnersShown = false, places = 0))
        assertEquals(GameTune.FANFARE, gameTune(GamePhase.PODIUM, winnersShown = true, places = 3))
    }

    @Test
    fun nobodyOnThePodiumMeansNoFanfare() {
        assertEquals(GameTune.LOBBY, gameTune(GamePhase.PODIUM, winnersShown = true, places = 0))
    }

    @Test
    fun somethingFollowsEveryTuneThatEnds() {
        assertEquals(GameTune.LOBBY, GameTune.FANFARE.next)
        for (tune in GameTune.entries) {
            assertEquals(tune.lastsMs == null, tune.next == null, "$tune")
            assertEquals(tune.lastsMs == null, tune.loops, "$tune")
            assertTrue(tune.next?.loops != false, "$tune")
        }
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
    fun aRaceQuickensForItsLastMinuteAndAgainForItsLastTenSeconds() {
        assertEquals(1.0, raceSpeed(remainingMs = null))
        assertEquals(1.1, raceSpeed(60_000))
        assertEquals(1.1, raceSpeed(10_000))
        assertTrue(raceSpeed(5_000) > 1.1)
        assertEquals(1.3, raceSpeed(0))
        assertEquals(1.3, raceSpeed(-500))
        assertEquals(5, (0L..60_000L step 50).map(::raceSpeed).distinct().size)
    }

    @Test
    fun aShortQuestionStartsAtTheUsualSpeedToo() {
        assertEquals(1.0, thinkingSpeed(remainingMs = 10_000, seconds = 10))
        assertEquals(1.0, thinkingSpeed(remainingMs = 5_000, seconds = 10))
    }
}
