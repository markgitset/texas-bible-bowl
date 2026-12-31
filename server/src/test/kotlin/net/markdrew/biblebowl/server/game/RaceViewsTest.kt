package net.markdrew.biblebowl.server.game

import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.PlayerFinishDto
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.PlayerRaceDto
import net.markdrew.biblebowl.api.RaceAnswerDto
import net.markdrew.biblebowl.api.RaceTrackDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RaceViewsTest {

    private val json = Json { encodeDefaults = true }
    private fun TestGame.host() = state.hostView(now, connected)
    private fun TestGame.phone(name: String) = assertNotNull(state.playerView(name, now))
    private fun TestGame.tracks() = host().players.associate { it.name to it.track }

    @Test
    fun theLobbyShowsWhereEveryoneStarts() {
        val game = raceGame("Ann", toWin = 10)
        game.join("Ben", share = 70)
        assertEquals(listOf(0, 3), game.host().players.map { it.headStart })
        assertEquals(3, game.phone("Ben").headStart)
        assertTrue(game.host().players.all { it.track == null })
    }

    @Test
    fun theCountdownShowsNoQuestion() {
        val game = raceGame("Ann")
        game.next()
        game.pass(1_000)
        assertEquals(2_000L to 2_000L, game.host().remainingMs to game.phone("Ann").remainingMs)
        assertNull(game.phone("Ann").question)
        assertEquals(RaceTrackDto(0), game.tracks()["Ann"])
    }

    @Test
    fun aPhoneShowsItsOwnQuestionAndHowTheLastOneWent() {
        val game = raceGame("Ann", "Ben", toWin = 10, questions = 100)
        game.startRace()
        val first = game.phone("Ann")
        assertEquals(PlayerRaceDto(toWin = 10, run = 0, number = 0), first.race)
        assertNull(first.remainingMs, "nothing is timed until the last minute")
        val question = assertNotNull(first.question)
        assertEquals(4, question.choices.size)
        game.race("Ann", RIGHT)
        assertEquals(PlayerRaceDto(10, run = 1, number = 1, last = RaceAnswerDto(true, question.prompt)), game.phone("Ann").race)
        val asked = assertNotNull(game.phone("Ann").question)
        val second = asked.prompt
        game.race("Ann", WRONG)
        game.pass(1_000)
        val missed = assertNotNull(game.phone("Ann").race)
        assertEquals(second.replace("Prompt", "Right") to 2_000L, missed.last?.answer to missed.pauseMs)
        val miss = assertNotNull(missed.last?.miss)
        assertEquals(asked.choices, miss.choices, "in the places they were tapped in")
        assertEquals(missed.last?.answer, asked.choices[miss.correctChoice])
        assertEquals(game.player("Ann").raced.last().choice, miss.chosen)
        assertEquals(0 to 2, missed.run to missed.number)
        assertEquals(0, game.phone("Ben").race?.number)
    }

    @Test
    fun nothingGivesARightAnswerAwayBeforeAMiss() {
        val game = raceGame("Ann", "Ben", toWin = 10)
        game.startRace()
        game.race("Ann", RIGHT)
        for (view in listOf(json.encodeToString(game.host()), json.encodeToString(game.phone("Ann")), json.encodeToString(game.phone("Ben")))) {
            for (secret in listOf("Ref ", "Note ", "correctChoice")) assertFalse(secret in view, "$secret in $view")
        }
        assertFalse("Prompt" in json.encodeToString(game.host()), "the big screen never says which question anyone is on")
        assertNull(game.phone("Ann").race?.last?.answer)
    }

    @Test
    fun theLastMinuteCountsDownEverywhere() {
        val game = raceGame("Ann", "Ben")
        game.startRace()
        game.win("Ann")
        game.pass(1_000)
        assertEquals(59_000L to 59_000L, game.host().remainingMs to game.phone("Ben").remainingMs)
        assertEquals(RaceTrackDto(5, place = 1), game.tracks()["Ann"])
        assertEquals(1, game.phone("Ann").race?.place)
        assertNull(game.phone("Ann").question)
        game.win("Ben")
        assertEquals(2, game.phone("Ben").race?.place)
        game.now = checkNotNull(game.state.phaseEndsAt) - 1_000
        assertEquals(0L, game.phone("Ben").remainingMs, "not the time kept for late arrivals")
    }

    @Test
    fun someoneWhoCameTooLateIsToldSo() {
        val game = raceGame("Ann")
        game.startRace()
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.join("Late")
        assertEquals(true, game.phone("Late").race?.isWaiting)
        assertNull(game.phone("Late").question)
        assertNull(game.tracks()["Late"])
    }

    @Test
    fun thePodiumOfARace() {
        val game = raceGame("Ann", "Ben", "Cal")
        game.startRace()
        game.race("Ben", RIGHT, WRONG)
        game.race("Cal", WRONG)
        game.win("Ann")
        game.pass(62_000)
        assertEquals(GamePhase.PODIUM, game.state.phase)
        assertFalse(game.phone("Cal").isOver)
        assertEquals(emptyList(), game.host().mostMissed)
        repeat(2) { game.pass(2_000) }
        val host = game.host()
        assertEquals(listOf(null, game.state.finishes.first().timeMs), host.podium.map { it.timeMs })
        assertEquals(1, host.podium.first().score)
        assertEquals(listOf(listOf(50), listOf(100)), host.podium.map { it.percents })
        assertEquals(listOf("Ann"), assertNotNull(host.awards).mostRight)
        assertEquals(emptyList(), host.awards?.longestRun)
        assertTrue(host.mostMissed.isNotEmpty() && host.mostMissed.all { it.answer.startsWith("Right") })
        assertFalse(host.canReplay)
        assertEquals(PlayerFinishDto(place = 2, of = 2, right = 1, asked = 2), game.phone("Ben").finish)
        assertNull(game.phone("Cal").finish)
        assertTrue(game.phone("Cal").isOver)
        assertEquals(5, game.phone("Cal").race?.toWin)
    }

    @Test
    fun aPhoneInTheLobbyKnowsThatItIsARaceAndWhereItStarts() {
        val game = raceGame("Ann", toWin = 10)
        game.apply(game.state.setHeadStart("Ann", HeadStartSize.MEDIUM))
        assertEquals(PlayerRaceDto(toWin = 10, run = 3, number = 0), game.phone("Ann").race)
    }
}
