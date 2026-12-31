package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.server.data.GameHostsTable
import net.markdrew.biblebowl.server.data.HostMemory
import net.markdrew.biblebowl.server.data.LiveGamesTable
import net.markdrew.biblebowl.server.data.PostgresGameRepository
import net.markdrew.biblebowl.server.data.PostgresUserRepository
import net.markdrew.biblebowl.server.game.GameResult
import net.markdrew.biblebowl.server.game.RIGHT
import net.markdrew.biblebowl.server.game.next
import net.markdrew.biblebowl.server.game.testSettings
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.AfterClass
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** [GameRepositoryChecks] on a real Postgres, and what only a real one can show. Skips when there is none. */
class PostgresGameRepositoryTest : GameRepositoryChecks() {

    companion object {
        @JvmStatic
        @AfterClass
        fun unlockSuite() = TestPostgres.unlock()
    }

    override fun gameStore(): Store? {
        if (!TestPostgres.available) return null
        TestPostgres.lock()
        transaction(TestPostgres.db) {
            LiveGamesTable.deleteAll()
            GameHostsTable.deleteAll()
        }
        val users = PostgresUserRepository(TestPostgres.db)
        return Store(
            user = { email ->
                (users.findByEmail(email) ?: users.create(email, "Host", null, adult = true, passwordHash = "x", roles = emptyList())).id
            },
            games = { codes -> PostgresGameRepository(TestPostgres.db, codes) },
        )
    }

    private fun <T> atOnce(jobs: List<() -> T>): List<T> {
        val threads = Executors.newFixedThreadPool(16)
        try {
            return threads.invokeAll(jobs.map { Callable(it) }).map { it.get() }
        } finally {
            threads.shutdownNow()
        }
    }

    @Test
    fun fiftyAnswersAtOnceAreAllKept() = check { games ->
        val names = List(50) { "P$it" }
        val code = assertNotNull(games.create(newGame(*names.toTypedArray()), now)).code
        val shown = games.toChoices(code)
        // Each twice, as when a phone sends again.
        atOnce((names + names).map { name -> { games.answers(code, name, RIGHT, shown) } })
        assertEquals(50, games.pulse(code)?.answers)
        assertEquals(50, games.byCode(code)?.players?.count { it.answers.size == 1 })
    }

    @Test
    fun anAnswerAndTheEndOfAQuestionNeverOverlap() = check { games ->
        val names = List(20) { "P$it" }
        val code = assertNotNull(games.create(newGame(*names.toTypedArray()), now)).code
        val shown = games.toChoices(code)
        var kept = -1
        val end = {
            games.change(code, shown) { state ->
                kept = state.players.count { it.answers.isNotEmpty() }
                state.next(state.phase, state.asking, shown)
            }
        }
        val answers = names.map { name -> { games.answers(code, name, RIGHT, shown) } }
        val results = atOnce(answers.take(10) + end + answers.drop(10))
        assertEquals(GamePhase.ANSWER, games.byCode(code)?.phase)
        // Whoever was told that their answer counts was there when the question ended, and nobody else was.
        assertEquals(kept, results.count { it is GameResult.Ok } - 1)
        assertEquals(kept, games.pulse(code)?.answers)
    }

    @Test
    fun fiftyRacersAtOnceAreAllKept() = check { games ->
        val names = List(50) { "P$it" }
        val code = newRace(games, *names.toTypedArray())
        for (number in 0..3) {
            // Each twice, and one of each pair is kept.
            val replies = atOnce((names + names).map { name -> { games.races(code, name, RIGHT, number) } })
            assertEquals(50, replies.count { it?.kept != null })
        }
        assertEquals(200, games.pulse(code)?.answers)
        val players = assertNotNull(games.byCode(code)).players
        assertEquals(setOf(4), players.map { it.raced.last().run }.toSet())
        assertEquals(setOf(1), players.map { it.raced.size }.toSet(), "only the latest is read while the race is on")
    }

    @Test
    fun closingAnAccountErasesItsGameAndSettings() = check { games ->
        val state = assertNotNull(games.create(newGame("Ann"), now))
        games.remember(state.hostUserId, HostMemory("acts", testSettings))
        PostgresUserRepository(TestPostgres.db).deleteAccount(state.hostUserId)
        assertNull(games.byCode(state.code))
        assertNull(games.host(state.hostUserId))
    }
}
