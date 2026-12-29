package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.PlayerViewDto
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Games in which the host, the players, the clock and the network do anything at all, in any order. */
class GameRandomTest {

    private val timed = setOf(GamePhase.READING, GamePhase.ANSWERING)

    @Test
    fun nothingWedgesOrGivesAnythingAway() {
        val finished = (0 until 3_000).count { seed ->
            runCatching { play(Random(seed)) }.getOrElse { throw AssertionError("seed $seed", it) }
        }
        assertTrue(finished > 300, "only $finished games reached first place, so this shows too little")
    }

    private fun play(random: Random): Boolean {
        val settings = testSettings.copy(auto = random.nextBoolean(), seconds = 10)
        val game = TestGame("A", "B", "C", questions = random.nextInt(1, 4), settings = settings)
        var names = 0
        var podiumPlaces = emptyList<Int>()
        repeat(100) {
            val state = game.state
            val someone = state.players.randomOrNull(random)?.id ?: "nobody"
            val result: GameResult? = when (random.nextInt(16)) {
                0 -> state.join(game.solo("N${names++}", share = random.nextInt(101)))
                1 -> state.remove(someone)
                2 -> state.setHeadStart(someone, HeadStartSize.entries.random(random))
                3 -> state.setAuto(random.nextBoolean(), game.now)
                4 -> state.hold()
                5 -> state.lock(random.nextBoolean())
                6 -> if (random.nextInt(4) == 0) state.replay(game.now) else null
                in 7..8 -> state.next(state.phase, state.asking - random.nextInt(5) / 4, game.now)
                in 9..12 -> state.answer(someone, state.asking - random.nextInt(5) / 4, random.nextInt(4), random.nextLong(12_000), game.now)
                else -> null
            }
            if (result is GameResult.Ok) game.state = result.state
            if (result == null) {
                game.hostHere = random.nextInt(5) > 0
                game.connected = game.state.players.map { it.id }.filter { random.nextInt(5) > 0 }.toSet()
                game.pass(if (random.nextInt(30) == 0) 3_600_000 else random.nextLong(6_000))
            }
            check(state, game)
            val places = game.state.podium().map { it.place }
            if (state.phase == GamePhase.PODIUM && game.state.phase == GamePhase.PODIUM) {
                assertTrue(podiumPlaces.all { it in places || game.state.players.size < state.players.size }, "$podiumPlaces became $places")
            }
            podiumPlaces = places
        }
        return 1 in podiumPlaces
    }

    private fun check(before: GameState, game: TestGame) {
        val state = game.state
        val again = state.tick(game.now, game.connected, game.hostHere)
        assertEquals(again, again.tick(game.now, game.connected, game.hostHere), "a second server changes nothing")
        assertEquals(state.phase in timed, state.phase in timed && state.phaseEndsAt != null, "a question without a clock")
        for (player in state.players) {
            assertTrue(player.answers.keys.all { it in player.from..state.index && it in state.questions.indices })
            assertTrue(state.score(player) >= 0)
        }
        val host = state.hostView(game.now, game.connected)
        if (state.phase in timed) {
            assertNull(host.answer)
            assertNull(host.top)
        }
        // Nobody can tell from their own device how anyone, themselves included, is doing on the question on screen.
        if (before.phase == GamePhase.ANSWERING && state.phase == GamePhase.ANSWERING && before.asking == state.asking &&
            before.players.map { it.id to it.size } == state.players.map { it.id to it.size }
        ) {
            fun PlayerViewDto.unanswered() = copy(chosen = null, remainingMs = null)
            for (player in state.players) assertEquals(
                assertNotNull(before.playerView(player.id, game.now)).unanswered(),
                assertNotNull(state.playerView(player.id, game.now)).unanswered(),
            )
        }
    }
}
