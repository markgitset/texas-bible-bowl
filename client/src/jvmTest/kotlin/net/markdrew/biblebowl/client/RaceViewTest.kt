package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.PlayerRaceDto
import net.markdrew.biblebowl.api.PlayerViewDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RaceViewTest {

    private fun view(phase: GamePhase, number: Int = 0, asking: Int = 4, isRace: Boolean = true) = PlayerViewDto(
        code = "12345", phase = phase, asking = asking, name = "Ann", number = 0, total = 20, remainingMs = null, headStart = 0, score = 0,
        race = if (isRace) PlayerRaceDto(toWin = 10, run = 0, number = number) else null,
    )

    @Test
    fun aLiveConnectionCantTakeAPhoneBackToAQuestionItHasAnswered() {
        val shown = view(GamePhase.RACING, number = 3)
        assertTrue(view(GamePhase.RACING, number = 2).isOlderThan(shown))
        assertFalse(view(GamePhase.RACING, number = 3).isOlderThan(shown))
        assertFalse(view(GamePhase.RACING, number = 4).isOlderThan(shown))
    }

    @Test
    fun aSlowReplyCantTakeAPhoneBackIntoARaceThatIsOver() {
        assertTrue(view(GamePhase.RACING, number = 9).isOlderThan(view(GamePhase.PODIUM)))
        assertTrue(view(GamePhase.RACING, number = 9).isOlderThan(view(GamePhase.LOBBY)))
        assertTrue(view(GamePhase.RACING, number = 9).isOlderThan(view(GamePhase.COUNTDOWN, asking = 5)))
    }

    @Test
    fun aRaceGoesForward() {
        val game = listOf(
            view(GamePhase.LOBBY, asking = 3), view(GamePhase.COUNTDOWN), view(GamePhase.RACING), view(GamePhase.RACING, number = 5),
            view(GamePhase.PODIUM, number = 5), view(GamePhase.LOBBY), view(GamePhase.COUNTDOWN, asking = 5), view(GamePhase.RACING, asking = 5),
        )
        game.zipWithNext().forEach { (before, after) -> assertFalse(after.isOlderThan(before), "$before to $after") }
    }

    @Test
    fun theOtherKindOfGameShowsWhateverComes() {
        val shown = view(GamePhase.ANSWER, asking = 7, isRace = false)
        assertFalse(view(GamePhase.ANSWERING, asking = 6, isRace = false).isOlderThan(shown))
    }

    @Test
    fun aRacesTimeIsInMinutesAndSeconds() {
        assertEquals(listOf("0:07", "1:05", "12:00"), listOf(7_400L, 65_000L, 720_999L).map(::raceTime))
    }
}
