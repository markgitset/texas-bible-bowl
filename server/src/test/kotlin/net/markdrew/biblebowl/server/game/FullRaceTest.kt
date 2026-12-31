package net.markdrew.biblebowl.server.game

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
import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.JoinMember
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.client.TbbApi
import net.markdrew.biblebowl.client.untilItLands
import net.markdrew.biblebowl.server.TestPostgres
import org.junit.AfterClass
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

private const val RACERS = 50
private const val TO_WIN = 12

/** A full class racing with the real client on two servers and one Postgres, while phones drop out and a server stops. */
class FullRaceTest {

    companion object {
        @JvmStatic
        @AfterClass
        fun unlock() = TestPostgres.unlock()
    }

    /** One device. It knows its own streak from what it was told about each answer. */
    private class Racer(val number: Int, private val api: TbbApi, private val code: String, private val answers: Map<String, String>) {
        val name = "Player $number"
        private val key = "a-long-secret-for-$number"
        private val random = Random(number)
        val view = MutableStateFlow<PlayerViewDto?>(null)
        val replyMs = CopyOnWriteArrayList<Long>()
        val outcomes = CopyOnWriteArrayList<Boolean>()
        private var watching: Job? = null

        suspend fun join() {
            untilItLands { api.joinGame(code, JoinRequest(key, name, members = listOf(JoinMember(name)))) }
        }

        fun start(scope: CoroutineScope) {
            watching = scope.launch {
                launch { api.playerView(code, key).run(onView = ::show, onOffline = {}) }
                while (true) {
                    val now = view.first { it?.question != null && it.race?.place == null }!!
                    val (question, race) = assertNotNull(now.question) to assertNotNull(now.race)
                    delay(race.pauseMs + random.nextLong(250, 600))
                    val right = random.nextInt(100) < 97
                    val choice = question.choices.indices.first { (question.choices[it] == answers[question.prompt]) == right }
                    show(answer(RaceAnswerRequest(now.asking, race.number, choice, 300)))
                }
            }
        }

        private suspend fun answer(answer: RaceAnswerRequest): PlayerViewDto {
            val next: PlayerViewDto
            replyMs += measureTime { next = untilItLands { api.answerRace(code, key, answer) } }.inWholeMilliseconds
            return next
        }

        /** What a live connection says may be older than the reply to an answer. */
        @Synchronized
        private fun show(next: PlayerViewDto) {
            val (before, after) = (view.value?.race?.number ?: 0) to (next.race?.number ?: Int.MAX_VALUE)
            if (after < before) return
            if (after == before + 1) outcomes += assertNotNull(next.race?.last).right
            view.value = next
        }

        suspend fun dropFor(ms: Long, scope: CoroutineScope) {
            watching?.cancelAndJoin()
            delay(ms)
            start(scope)
        }
    }

    @Test
    fun aFullClassRaces() {
        if (!TestPostgres.available) { println("Postgres not reachable — skipping"); return }
        withTwoServers { token, machines, url, urlWithoutSockets -> play(token, machines, url, urlWithoutSockets) }
    }

    private suspend fun play(token: String, machines: List<Machine>, url: String, urlWithoutSockets: String) = coroutineScope {
        val watching = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val api = TbbApi(url)
        assertNotNull(api.restoreSession(token))
        val reading = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 5, 1))
        val made = api.createGame(
            GameSettingsDto(reading, listOf(GameKindDto(PracticeKind.HEADING, on = true, reading)), mode = GameMode.RACE, toWin = TO_WIN),
        )
        val code = made.code
        api.commandGame(code, HostCommand.OpenLobby)
        val screen = MutableStateFlow(api.hostLook(code))
        watching.launch { api.hostView(code).run(onOffline = {}, onView = { screen.value = it }) }
        val answers = made.preview.associate { it.prompt to it.answer }
        val (guests, guestsWithoutSockets) = TbbApi(url) to TbbApi(urlWithoutSockets)
        val racers = List(RACERS) { Racer(it, if (it % 10 == 9) guestsWithoutSockets else guests, code, answers) }
        racers.map { launch { it.join(); it.start(watching) } }.forEach { it.join() }
        withTimeout(30.seconds) { screen.first { view -> view.players.count { it.connected } == RACERS } }

        untilItLands { api.commandGame(code, HostCommand.Next(GamePhase.LOBBY, screen.value.asking)) }
        withTimeout(10.seconds) { screen.first { it.phase == GamePhase.RACING } }
        delay(3_000)
        // Measured before anything is stopped, since after that it is the wait for a server that would be measured.
        val replies = racers.flatMap { it.replyMs }.sorted()
        machines[0].stop()
        for (racer in racers.filter { it.number % 5 == 2 }) launch { racer.dropFor(Random(racer.number).nextLong(200, 2_000), watching) }
        delay(2_000)
        machines[0].start()

        val end = withTimeout(90.seconds) { screen.first { it.awards != null } }
        withTimeout(10.seconds) { racers.forEach { racer -> racer.view.first { it?.isOver == true } } }
        watching.cancel()

        println("Replies: ${replies.size}, median ${replies[replies.size / 2]} ms, slowest ${replies.last()} ms")
        assertTrue(replies.size > RACERS && replies[replies.size * 95 / 100] < 300, "nearly all within 300 ms: ${replies.takeLast(20)}")
        for (racer in racers) {
            val finish = assertNotNull(racer.view.value?.finish, racer.name)
            assertEquals(racer.outcomes.size to racer.outcomes.count { it }, finish.asked to finish.right, racer.name)
            assertEquals(RACERS, finish.of)
        }
        val finished = racers.filter { racer -> racer.outcomes.takeLast(TO_WIN).let { it.size == TO_WIN && false !in it } }
        // Two answers can arrive in the same millisecond, and then they share a place.
        val places = finished.map { it.view.value!!.finish!!.place }.sorted()
        assertEquals(places.map { place -> places.count { it < place } + 1 }, places, "finishers come first")
        assertTrue(racers.filter { it !in finished }.all { it.view.value!!.finish!!.place > finished.size })
        assertEquals(racers.filter { it.view.value!!.finish!!.place == 1 }.map { it.name }.toSet(), end.podium.last().names.toSet())
        assertNull(end.top)
    }
}
