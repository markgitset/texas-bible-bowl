package net.markdrew.biblebowl.server.game

import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.AheadDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.PlayerFinishDto
import net.markdrew.biblebowl.api.PlayerResultDto
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.StandingDto
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameViewsTest {

    private val json = Json { encodeDefaults = true }
    private fun TestGame.host(): HostViewDto = state.hostView(now, connected)
    private fun TestGame.phone(name: String): PlayerViewDto = assertNotNull(state.playerView(name, now))
    private fun sent(view: HostViewDto) = json.encodeToString(view)
    private fun sent(view: PlayerViewDto) = json.encodeToString(view)

    @Test
    fun nothingGivesTheAnswerAwayBeforeTheQuestionEnds() {
        val game = TestGame("Ann", "Ben", "Cal", settings = testSettings)
        game.next()
        fun all() = listOf(sent(game.host())) + listOf("Ann", "Ben", "Cal").map { sent(game.phone(it)) }
        for (view in all()) {
            assertContains(view, "Prompt 0")
            for (secret in listOf("Right 0", "Wrong 0", "Ref 0", "Note 0")) assertFalse(secret in view, "$secret in $view")
        }
        game.pass(4_000)
        game.apply(game.answer("Ann", RIGHT))
        game.apply(game.answer("Ben", WRONG))
        for (view in all()) {
            assertContains(view, "Right 0") // among the choices
            for (secret in listOf("Ref 0", "Note 0")) assertFalse(secret in view, "$secret in $view")
        }
        assertNull(game.host().answer)
        // Someone right and someone wrong are told the same, apart from their own names and what they chose.
        fun anonymous(name: String) = game.phone(name).copy(name = "", chosen = null)
        assertEquals(anonymous("Ann"), anonymous("Ben"))
        assertEquals(anonymous("Ann"), anonymous("Cal"))
        assertEquals(listOf(RIGHT, WRONG, null), listOf("Ann", "Ben", "Cal").map { game.phone(it).chosen })
        // The questions still to come are nowhere.
        for (view in all()) assertFalse("Prompt 1" in view)
    }

    @Test
    fun theBigScreenShowsCountsAndNamesNobodysMiss() {
        val game = TestGame("Ann", "Ben", "Cal", "Dot")
        game.ask("Ann" to RIGHT, "Ben" to WRONG, "Cal" to 2)
        val view = game.host()
        val answer = assertNotNull(view.answer)
        assertEquals(listOf(1, 1, 1, 0), answer.counts)
        assertEquals("Right 0", answer.answer)
        assertEquals(listOf("Ref 0"), answer.references)
        // "Answered" is all a player's own line says, and it says the same for right and wrong.
        fun line(name: String) = view.players.single { it.name == name }.copy(id = "", name = "", members = emptyList())
        assertEquals(line("Ann"), line("Ben"))
    }

    @Test
    fun aPhoneShowsItsOwnResultPlaceAndGap() {
        val game = TestGame("Ann", "Ben", "Cal")
        game.ask("Ann" to RIGHT, "Ben" to WRONG)
        assertEquals(PlayerResultDto(true, 1000, 1, "Right 0"), game.phone("Ann").result)
        assertEquals(PlayerResultDto(false, 0, 1, "Right 0"), game.phone("Ben").result)
        assertEquals(PlayerResultDto(null, 0, 1, "Right 0"), game.phone("Cal").result)
        assertEquals(1 to null, game.phone("Ann").run { place to ahead })
        assertEquals(2 to AheadDto("Ann", 1000), game.phone("Cal").run { place to ahead })
        assertNull(game.state.playerView("Nobody", game.now))
    }

    @Test
    fun theTopFiveShowAfterEachQuestion() {
        val names = Array(7) { "P$it" }
        val game = TestGame(*names)
        game.ask(*names.mapIndexed { i, name -> name to if (i == 3) RIGHT else WRONG }.toTypedArray())
        val top = assertNotNull(game.host().top)
        assertEquals(StandingDto(1, "P3", 1000), top.first())
        assertEquals(listOf(1, 2, 2, 2, 2), top.map { it.place })
    }

    @Test
    fun placesAreHiddenForTheLastThreeQuestions() {
        fun shownFor(questions: Int): Int {
            val game = TestGame("Ann", "Ben", questions = questions)
            return (0 until questions).count {
                game.ask("Ann" to RIGHT)
                val shown = game.host().top != null
                assertEquals(shown, game.phone("Ben").place != null)
                assertEquals(shown, game.phone("Ben").ahead != null)
                shown
            }
        }
        assertEquals(17, shownFor(20))
        assertEquals(7, shownFor(10))
        assertEquals(8, shownFor(9))
        assertEquals(0, shownFor(1))
    }

    @Test
    fun phonesWaitForThePodiumAndThenSayWhereTheyFinished() {
        val game = TestGame("Ann", "Ben", questions = 2)
        game.ask("Ann" to RIGHT, "Ben" to WRONG)
        game.join("Late")
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Late" to RIGHT)
        game.next()
        assertNull(game.phone("Ann").finish)
        assertNull(game.phone("Ann").place)
        assertNull(game.host().awards)
        assertFalse(game.host().canReplay)
        while (game.state.phaseEndsAt != null) game.pass(4_000)
        assertEquals(PlayerFinishDto(place = 1, of = 3, right = 2, asked = 2), game.phone("Ann").finish)
        assertEquals(PlayerFinishDto(place = 2, of = 3, right = 1, asked = 1), game.phone("Late").finish)
        assertNotNull(game.host().awards)
        assertTrue(game.host().canReplay)
    }

    @Test
    fun whoeverComesWhileAnAnswerIsShowingWasNotAskedIt() {
        val game = TestGame("Ann", "Ben", questions = 2)
        game.ask("Ann" to RIGHT)
        game.join("Late")
        assertNull(game.phone("Late").result)
        assertEquals(null, assertNotNull(game.phone("Ben").result).right, "Ben was asked, and didn't answer")
        game.ask("Late" to WRONG)
        assertEquals(false, assertNotNull(game.phone("Late").result).right)
    }

    @Test
    fun whoeverComesAfterTheLastQuestionIsNotPlaced() {
        val game = TestGame("Ann", questions = 1)
        game.ask("Ann" to RIGHT)
        game.join("After", share = 50)
        game.next()
        game.join("Later", share = 50)
        while (game.state.phaseEndsAt != null) game.pass(4_000)
        assertEquals(listOf(listOf("Ann")), game.host().podium.map { it.names })
        assertEquals(PlayerFinishDto(place = 1, of = 1, right = 1, asked = 1), game.phone("Ann").finish)
        assertNull(game.phone("After").finish)
        assertNull(game.phone("Later").finish)
        // They play from the next game on.
        game.apply(game.state.newGame())
        assertEquals(listOf(0, 0, 0), game.state.players.map { it.from })
    }

    @Test
    fun noViewHoldsAKeyAPersonOrAnExpectedShare() {
        val game = TestGame()
        game.join("Ann", share = 63)
        game.join("Ben")
        game.ask("Ann" to RIGHT)
        for (view in listOf(sent(game.host()), sent(game.phone("Ann")), sent(game.phone("Ben")))) {
            for (secret in listOf("key-", "p-Ann", "63")) assertFalse(secret in view, "$secret in $view")
        }
        assertEquals(listOf(true, false), game.host().players.map { it.signedIn })
    }

    @Test
    fun theClockCountsOnlyTheTimeToAnswer() {
        val game = TestGame("Ann")
        assertNull(game.host().remainingMs)
        game.next()
        assertEquals(3_400, game.host().remainingMs)
        game.pass(3_400)
        assertEquals(20_000, game.phone("Ann").remainingMs)
        game.pass(21_000)
        assertEquals(0, game.phone("Ann").remainingMs)
        assertEquals(GamePhase.ANSWERING, game.host().phase)
        game.pass(1_000)
        assertNull(game.host().remainingMs)
    }

    @Test
    fun questionsAreListedOnlyWhileChoosingSettings() {
        val game = TestGame("Ann", questions = 3)
        assertEquals(emptyList(), game.host().preview)
        assertFalse("Prompt" in sent(game.host()))
        game.state = game.state.copy(phase = GamePhase.SETUP)
        assertEquals(listOf("Right 0", "Right 1", "Right 2"), game.host().preview.map { it.answer })
        assertFalse("Prompt" in sent(game.phone("Ann")))
    }
}
