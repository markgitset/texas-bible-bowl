package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.data.HOST_SCREEN
import net.markdrew.biblebowl.server.data.HostMemory
import net.markdrew.biblebowl.server.game.GameMember
import net.markdrew.biblebowl.server.game.GamePlayer
import net.markdrew.biblebowl.server.game.GameResult
import net.markdrew.biblebowl.server.game.GameState
import net.markdrew.biblebowl.server.game.RIGHT
import net.markdrew.biblebowl.server.game.WRONG
import net.markdrew.biblebowl.server.game.answer
import net.markdrew.biblebowl.server.game.join
import net.markdrew.biblebowl.server.game.lock
import net.markdrew.biblebowl.server.game.newGame
import net.markdrew.biblebowl.server.game.next
import net.markdrew.biblebowl.server.game.raceAgain
import net.markdrew.biblebowl.server.game.raceAnswer
import net.markdrew.biblebowl.server.game.remove
import net.markdrew.biblebowl.server.game.setHeadStart
import net.markdrew.biblebowl.server.game.testQuestion
import net.markdrew.biblebowl.server.game.testSettings
import net.markdrew.biblebowl.server.game.tick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A code that no game is ever given: they start at 10000. */
internal const val NO_GAME = "00000"

/** What game storage promises, checked against both the in-memory and the Postgres versions. */
abstract class GameRepositoryChecks {

    /** A clean store that takes its codes from [codes], or null to skip. [user] makes a user and returns their id. */
    protected class Store(val user: (String) -> String, val games: (codes: () -> String) -> GameRepository)

    protected abstract fun gameStore(): Store?

    private var nextCode = 12_345
    protected val now = 1_000_000L

    protected fun check(body: Store.(GameRepository) -> Unit) {
        val store = gameStore() ?: run { println("Postgres not reachable — skipping"); return }
        store.body(store.games { (nextCode++).toString() })
    }

    protected fun player(name: String) =
        GamePlayer("id-$name", "key-$name", name, isTeam = false, members = listOf(GameMember(name)))

    protected fun Store.newGame(vararg players: String, host: String = "host@tbb.org") = GameState(
        code = "", hostUserId = user(host), studySet = "acts", settings = testSettings, phase = GamePhase.LOBBY,
        questions = List(3) { testQuestion(it) }, players = players.map(::player),
    )

    private fun GameRepository.does(code: String, at: Long = now, rule: GameState.() -> GameResult): GameState =
        assertIs<GameResult.Ok>(change(code, at) { it.rule() }).state

    /** Starts the next question and shows its choices. Returns when that was. */
    protected fun GameRepository.toChoices(code: String, at: Long = now): Long {
        val reading = does(code, at) { next(phase, asking, at) }
        val shown = assertNotNull(reading.phaseEndsAt)
        assertEquals(GamePhase.ANSWERING, does(code, shown) { GameResult.Ok(tick(shown, emptySet(), true)) }.phase)
        return shown
    }

    protected fun GameRepository.answers(code: String, name: String, choice: Int, at: Long, asking: Int = 1) =
        answer(code, "key-$name") { it.answer("id-$name", asking, choice, elapsedMs = 0, now = at) }

    @Test
    fun aSavedGameComesBackWhole() = check { games ->
        val game = assertNotNull(games.create(newGame("Ann"), now))
        assertEquals("12345", game.code)
        val team = player("Team").copy(isTeam = true, members = listOf(GameMember("Ben", "person", 55), GameMember("Cal")))
        games.does(game.code) { join(team) }
        games.does(game.code) { setHeadStart("id-Ann", HeadStartSize.SMALL) }
        val shown = games.toChoices(game.code)
        games.answers(game.code, "Ann", RIGHT, shown)
        games.answers(game.code, "Team", WRONG, shown)
        val saved = assertNotNull(games.byCode(game.code))
        assertEquals(listOf(player("Ann").copy(size = HeadStartSize.SMALL), team), saved.players.map { it.copy(answers = emptyMap()) })
        assertEquals(listOf(true, false), saved.players.map { it.answers.getValue(0).correct })
        assertEquals(game.questions, saved.questions)
        assertEquals(testSettings, saved.settings)
        val asked = games.does(game.code, shown) { next(phase, asking, shown) }
        assertEquals(asked, games.byCode(game.code))
        assertNull(games.byCode(NO_GAME))
        assertNull(games.change(NO_GAME, now) { it.lock(true) })
        assertNull(games.answers(NO_GAME, "Ann", RIGHT, shown))
    }

    @Test
    fun twoGamesNeverShareACode() {
        val store = gameStore() ?: return
        val codes = listOf("11111", "11111", "22222").iterator()
        with(store) {
            val games = games { codes.next() }
            assertEquals("11111", games.create(newGame(), now)?.code)
            assertEquals("22222", games.create(newGame(host = "other@tbb.org"), now)?.code)
        }
    }

    @Test
    fun aHostHasOneGameAtATime() = check { games ->
        val first = assertNotNull(games.create(newGame(), now))
        assertNull(games.create(first, now))
        assertEquals(first.code, games.codeOfGameBy(first.hostUserId))
        games.close(first.code)
        assertNull(games.codeOfGameBy(first.hostUserId))
        assertNotNull(games.create(first, now))
    }

    @Test
    fun aClosedGameIsGone() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann"), now)).code
        val shown = games.toChoices(code)
        games.answers(code, "Ann", RIGHT, shown)
        games.seen(code, setOf("id-Ann"), now + 99)
        games.close(code)
        assertNull(games.byCode(code))
        assertNull(games.pulse(code))
        assertNull(games.change(code, now) { it.lock(true) })
        assertNull(games.answers(code, "Ann", RIGHT, shown))
        games.seen(code, setOf("id-Ann"), now + 99) // as a phone still connected would
        games.close(code)
    }

    @Test
    fun idleGamesAreErased() = check { games ->
        val idle = assertNotNull(games.create(newGame(), now)).code
        val busy = assertNotNull(games.create(newGame(host = "other@tbb.org"), now)).code
        games.does(busy, at = now + 1) { lock(true) }
        assertEquals(emptyList(), games.closeIdle(before = now))
        assertEquals(listOf(idle), games.closeIdle(before = now + 1))
        assertNull(games.byCode(idle))
        assertNotNull(games.byCode(busy))
    }

    @Test
    fun aRefusedChangeChangesNothing() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann"), now)).code
        val before = games.byCode(code)
        val pulse = games.pulse(code)
        assertIs<GameResult.Refused>(games.change(code, now) { it.remove("nobody") })
        assertIs<GameResult.Refused>(games.answers(code, "Ann", RIGHT, now))
        games.does(code) { GameResult.Ok(this) }
        assertEquals(before, games.byCode(code))
        assertEquals(pulse, games.pulse(code), "nor does a rule with nothing to do")
    }

    @Test
    fun theFirstAnswerStands() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann", "Ben"), now)).code
        val shown = games.toChoices(code)
        games.answers(code, "Ann", WRONG, shown)
        assertIs<GameResult.Ok>(games.answers(code, "Ann", RIGHT, shown))
        assertEquals(WRONG, games.byCode(code)?.players?.first()?.answers?.get(0)?.choice)
    }

    @Test
    fun answersThatARuleDropsAreDeleted() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann", "Ben"), now)).code
        val shown = games.toChoices(code)
        games.answers(code, "Ann", RIGHT, shown)
        games.answers(code, "Ben", RIGHT, shown)
        games.does(code) { remove("id-Ben") }
        assertEquals(1, games.pulse(code)?.answers)
        games.does(code, shown) { next(phase, asking, shown) }
        val again = games.toChoices(code, shown)
        games.answers(code, "Ann", RIGHT, again, asking = 2)
        assertEquals(2, games.pulse(code)?.answers)
        // Nobody was running it when it should have ended, so that question is asked again.
        games.does(code) { GameResult.Ok(tick(again + 60_000, emptySet(), true)) }
        assertEquals(setOf(0), games.byCode(code)?.players?.single()?.answers?.keys)
        games.does(code) { newGame() }
        assertEquals(0, games.pulse(code)?.answers)
    }

    @Test
    fun thePulseMovesWithEverythingAScreenShows() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann", "Ben"), now)).code
        val pulses = mutableListOf(games.pulse(code))
        fun moved(what: String, change: () -> Unit) {
            change()
            val after = assertNotNull(games.pulse(code))
            assertNotEquals(pulses.last(), after, what)
            pulses += after
        }
        moved("a change") { games.does(code) { lock(true) } }
        moved("a question") { games.toChoices(code) }
        moved("an answer") { games.answers(code, "Ann", RIGHT, now + 4_000) }
        moved("an arrival") { games.seen(code, setOf("id-Ann", HOST_SCREEN), now + 12_000) }
        assertNull(games.pulse(NO_GAME))
    }

    @Test
    fun aScreenIsConnectedUntilItsTimeIsUp() = check { games ->
        val code = assertNotNull(games.create(newGame("Ann"), now)).code
        fun seenAfter(time: Long) = games.pulse(code)?.seenAfter(time)
        games.seen(code, setOf("id-Ann"), now + 12_000)
        assertEquals(setOf("id-Ann"), seenAfter(now + 11_999))
        assertEquals(emptySet(), seenAfter(now + 12_000))
        games.seen(code, setOf("id-Ann", HOST_SCREEN), now + 9_000)
        assertEquals(setOf("id-Ann"), seenAfter(now + 11_999), "an older sighting takes nothing away")
        assertEquals(setOf("id-Ann", HOST_SCREEN), seenAfter(now))
    }

    // --- races ---------------------------------------------------------------------------

    /** A race under way. */
    protected fun Store.newRace(games: GameRepository, vararg players: String): String {
        val race = newGame(*players).copy(
            settings = testSettings.copy(mode = GameMode.RACE, toWin = 5), questions = List(8) { testQuestion(it) },
        )
        val code = assertNotNull(games.create(race, now)).code
        games.does(code) { next(phase, asking, now) }
        assertEquals(GamePhase.RACING, games.does(code) { GameResult.Ok(tick(now + 3_000, emptySet(), true)) }.phase)
        return code
    }

    protected fun GameRepository.races(code: String, name: String, choice: Int, number: Int, at: Long = now + 10_000 + number * 1_000) =
        raceAnswer(code, "key-$name") { it.raceAnswer("id-$name", asking = 1, number, choice, elapsedMs = 700, now = at) }

    private fun GameRepository.latest(code: String, name: String) =
        assertNotNull(byCode(code)).players.single { it.name == name }.raced.lastOrNull()

    @Test
    fun aRaceComesBackAsItWasLeft() = check { games ->
        val code = newRace(games, "Ann", "Ben")
        for (number in 0..2) assertNotNull(assertNotNull(games.races(code, "Ann", RIGHT, number)).kept)
        assertNotNull(games.races(code, "Ben", WRONG, 0))
        val ann = assertNotNull(games.latest(code, "Ann"))
        assertEquals(listOf(3, 3), listOf(ann.run, ann.best))
        assertEquals(now + 12_000 to 700L, ann.answeredAt to ann.elapsedMs)
        assertEquals(0 to false, games.latest(code, "Ben")?.let { it.run to it.correct })
        // Whatever changes the game sees every answer.
        games.does(code) {
            assertEquals(listOf(3, 1), players.map { it.raced.size })
            lock(true)
        }
        assertNull(games.races(NO_GAME, "Ann", RIGHT, 0))
    }

    @Test
    fun aRaceAnswerSentTwiceIsKeptOnce() = check { games ->
        val code = newRace(games, "Ann")
        assertEquals(true, games.races(code, "Ann", RIGHT, 0)?.kept?.correct)
        val again = assertNotNull(games.races(code, "Ann", WRONG, 0))
        assertNull(again.kept)
        assertEquals(1, assertIs<GameResult.Ok>(again.result).state.players.single().raced.single().run)
        val early = assertNotNull(games.races(code, "Ann", RIGHT, 5))
        assertNull(early.kept)
        assertIs<GameResult.Refused>(early.result)
        assertEquals(1, games.pulse(code)?.answers)
    }

    @Test
    fun theNextRaceStartsWithNoAnswers() = check { games ->
        val code = newRace(games, "Ann", "Ben")
        for (number in 0..4) games.races(code, "Ann", RIGHT, number)
        games.races(code, "Ben", WRONG, 0)
        games.does(code) { remove("id-Ben") }
        assertEquals(5, games.pulse(code)?.answers)
        val over = games.does(code) { GameResult.Ok(tick(now + 11_000, emptySet(), true)) }
        assertEquals(GamePhase.PODIUM, over.phase)
        assertEquals(over, games.byCode(code), "with every answer, once it is over")
        games.does(code) { raceAgain() }
        assertEquals(0, games.pulse(code)?.answers)
        assertEquals(5, assertNotNull(games.byCode(code)).players.single().tally.met.size)
        games.does(code) { next(phase, asking, now) }
        assertNull(games.latest(code, "Ann"))
    }

    @Test
    fun eachKindOfGameKeepsItsOwnSettings() = check { games ->
        val host = user("host@tbb.org")
        val race = testSettings.copy(mode = GameMode.RACE, toWin = 7)
        val memory = HostMemory("acts").afterSetting(race)
        games.remember(host, memory)
        assertEquals(memory, games.host(host))
        assertEquals(HostMemory("acts", testSettings, emptyList(), race, GameMode.QUESTIONS), memory.afterSetting(testSettings))
    }

    @Test
    fun onlyTheLastTwoGamesAreRemembered() = check { games ->
        val host = user("host@tbb.org")
        assertNull(games.host(host))
        var memory = HostMemory("acts", testSettings)
        for (key in listOf("a", "b", "c")) memory = memory.afterGame(listOf(key))
        games.remember(host, HostMemory("luke", testSettings.copy(seconds = 5)))
        games.remember(host, memory)
        assertEquals(HostMemory("acts", testSettings, listOf(listOf("c"), listOf("b"))), games.host(host))
        assertTrue(games.host(user("other@tbb.org")) == null)
    }
}
