package net.markdrew.biblebowl.server.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.JoinMember
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.client.TbbApi
import net.markdrew.biblebowl.client.untilItLands
import net.markdrew.biblebowl.server.TestPostgres
import org.junit.AfterClass
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private const val PLAYERS = 50
private const val QUESTIONS = 6

/**
 * A full classroom playing a whole game with the real client, over real connections, on two servers and one Postgres,
 * while phones drop out and servers stop. It takes about a minute, because it runs in real time.
 */
class FullClassTest {

    companion object {
        @JvmStatic
        @AfterClass
        fun unlock() = TestPostgres.unlock()
    }

    /** One device, which taps each question once and remembers what the server took. */
    private inner class Phone(val number: Int, private val api: TbbApi, val code: String) {
        val name = "Player $number"
        private val key = "a-long-secret-for-$number"
        val view = MutableStateFlow<PlayerViewDto?>(null)
        val seen = CopyOnWriteArrayList<PlayerViewDto>()

        /** What the server accepted, by asking. */
        val answered = ConcurrentHashMap<Int, Int>()
        private val tapped = ConcurrentHashMap.newKeySet<Int>()
        private var watching: Job? = null

        suspend fun join() {
            untilItLands { api.joinGame(code, JoinRequest(key, name, members = listOf(JoinMember(name)))) }
        }

        fun watch(scope: CoroutineScope) {
            watching = scope.launch {
                api.playerView(code, key).run(onOffline = {}, onView = { now ->
                    seen += now
                    view.value = now
                    // Taken, though the reply was lost when a server stopped or this phone dropped out.
                    now.chosen?.let { answered[now.asking] = it }
                    val choices = now.question?.choices.orEmpty().size
                    if (now.phase == GamePhase.ANSWERING && choices > 0 && tapped.add(now.asking)) {
                        launch { tap(now.asking, (number * 7 + now.asking) % choices) }
                    }
                })
            }
        }

        private suspend fun tap(asking: Int, choice: Int) {
            try {
                delay(Random(number * 100 + asking).nextLong(100, 1_500))
                untilItLands { api.answerGame(code, key, GameAnswerRequest(asking, choice, 500)) }
                answered[asking] = choice
            } catch (e: CancellationException) {
                tapped -= asking // dropped out first, so it taps when it is back
                throw e
            } catch (e: ApiException) {
                // Too late: the question had ended while this phone was away.
            }
        }

        suspend fun dropFor(ms: Long, scope: CoroutineScope) {
            watching?.cancelAndJoin()
            delay(ms)
            watch(scope)
        }
    }

    @Test
    fun aFullClassPlaysAWholeGame() {
        if (!TestPostgres.available) { println("Postgres not reachable — skipping"); return }
        withTwoServers { token, machines, url, urlWithoutSockets -> play(token, machines, url, urlWithoutSockets) }
    }

    private suspend fun play(token: String, machines: List<Machine>, url: String, urlWithoutSockets: String) = coroutineScope {
        val watching = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val api = TbbApi(url)
        assertNotNull(api.restoreSession(token))
        val reading = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 5, 1))
        // Nothing for speed, so that a score is simply 1,000 for each right answer.
        val settings = GameSettingsDto(
            reading, listOf(GameKindDto(PracticeKind.HEADING, on = true, reading)), QUESTIONS, seconds = 10, speedBonus = false,
        )
        val code = api.createGame(settings).code
        api.commandGame(code, HostCommand.OpenLobby)

        val screen = MutableStateFlow(api.hostLook(code))
        /** The end of each question that ended, by asking. */
        val ended = ConcurrentHashMap<Int, HostViewDto>()
        watching.launch {
            api.hostView(code).run(onOffline = {}, onView = { view ->
                if (view.phase == GamePhase.ANSWER) ended.putIfAbsent(view.asking, view)
                screen.value = view
            })
        }
        val (guests, guestsWithoutSockets) = TbbApi(url) to TbbApi(urlWithoutSockets)
        val phones = List(PLAYERS) { Phone(it, if (it % 10 == 9) guestsWithoutSockets else guests, code) }
        phones.map { launch { it.join(); it.watch(watching) } }.forEach { it.join() }
        suspend fun everyoneIsHere() = withTimeout(30.seconds) { screen.first { view -> view.players.count { it.connected } == PLAYERS } }
        everyoneIsHere()

        suspend fun next() = screen.value.let { shown ->
            untilItLands { api.commandGame(code, HostCommand.Next(shown.phase, shown.asking)) }
        }
        suspend fun reach(vararg phases: GamePhase, number: Int = screen.value.number) =
            withTimeout(40.seconds) { screen.first { it.phase in phases && it.number == number } }

        for (number in 1..QUESTIONS) {
            next()
            reach(GamePhase.ANSWERING, number = number)
            when (number) {
                2 -> machines[0].stop()
                3 -> for (phone in phones.filter { it.number % 5 == 2 }) {
                    launch { phone.dropFor(Random(phone.number).nextLong(200, 3_000), watching) }
                }
                4 -> {
                    machines[1].stop()
                    delay(19_000) // longer than the question had left, so nobody was there when it should have ended
                    machines.forEach { it.start() }
                    reach(GamePhase.INTERRUPTED)
                    everyoneIsHere()
                    next()
                }
            }
            reach(GamePhase.ANSWER, number = number)
        }
        next()
        withTimeout(40.seconds) { screen.first { it.awards != null } }
        withTimeout(10.seconds) { phones.forEach { phone -> phone.view.first { it?.finish != null } } }
        watching.cancel()

        assertEquals(QUESTIONS, ended.size, "each question ended once")
        assertEquals((1..QUESTIONS).toList(), ended.toSortedMap().values.map { it.number })
        val right = ended.mapValues { (_, view) -> assertNotNull(view.answer).correctChoice }
        for ((asking, view) in ended) {
            val taken = phones.count { it.answered.containsKey(asking) }
            assertEquals(taken, assertNotNull(view.answer).counts.sum(), "answers counted for question ${view.number}")
            // Even in question 3, which waits for the phones that dropped out.
            assertEquals(PLAYERS, taken, "question ${view.number}")
        }
        for (phone in phones) {
            val last = assertNotNull(phone.view.value)
            val rights = phone.answered.count { (asking, choice) -> right[asking] == choice }
            assertEquals(phone.name, last.name)
            assertEquals(rights * 1_000, last.score, phone.name)
            assertEquals(rights, assertNotNull(last.finish).right, phone.name)
            assertTrue(phone.seen.zipWithNext().all { (before, after) -> after.asking >= before.asking }, "never goes back")
        }
    }
}
