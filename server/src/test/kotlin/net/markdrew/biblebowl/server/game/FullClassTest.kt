package net.markdrew.biblebowl.server.game

import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.markdrew.biblebowl.api.FeatureAccess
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
import net.markdrew.biblebowl.server.InventedChapter
import net.markdrew.biblebowl.server.TestPostgres
import net.markdrew.biblebowl.server.data.DEFAULT_SEASON
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.data.PeopleTable
import net.markdrew.biblebowl.server.data.PostgresGameRepository
import net.markdrew.biblebowl.server.data.PostgresUserRepository
import net.markdrew.biblebowl.server.data.UsersTable
import net.markdrew.biblebowl.server.inventedStudyService
import net.markdrew.biblebowl.server.module
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.study.StudyDataRegistry
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.AfterClass
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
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

    private val study = inventedStudyService(
        "acts",
        InventedChapter("The Long Road" to listOf("A baker walked home."), "The Winter" to listOf("It was cold.")),
        InventedChapter("The Storm" to listOf("The wind rose."), "The Calm" to listOf("Everyone slept.")),
        InventedChapter("The Harvest" to listOf("The farmers sang.")),
        InventedChapter("The Feast" to listOf("They ate until morning.")),
        InventedChapter("The Journey" to listOf("They left at dawn.")),
    )
    private val jwt = JwtService(secret = "test-secret")
    private val seasons = InMemorySeasonRepository(DEFAULT_SEASON.copy(studySet = "acts", liveGameAccess = FeatureAccess.ON))

    /** A server on a port of its own, that can stop and start again. */
    private inner class Machine(val name: String) {
        val port = ServerSocket(0).use { it.localPort }
        @Volatile private var server: EmbeddedServer<*, *>? = null
        val isUp get() = server != null

        fun start() {
            val db = TestPostgres.db
            server = embeddedServer(Netty, port, "127.0.0.1") {
                module(
                    users = PostgresUserRepository(db), games = PostgresGameRepository(db), jwt = jwt, seasons = seasons,
                    study = StudyDataRegistry.fixed(study),
                )
            }.start(wait = false)
        }

        fun stop() {
            val stopping = server
            server = null
            stopping?.stop(0, 0)
        }
    }

    /** Stands where Fly's proxy does: sends each connection to a server that is up, and hangs up when there is none. */
    private class Proxy(private val machines: List<Machine>, private val allowsSockets: Boolean = true) : AutoCloseable {
        private val door = ServerSocket(0)
        private val open = ConcurrentHashMap.newKeySet<Socket>()
        private val turn = AtomicInteger()
        val url = "http://127.0.0.1:${door.localPort}"

        init {
            thread(isDaemon = true) { runCatching { while (true) accept(door.accept()) } }
        }

        private fun accept(client: Socket) {
            thread(isDaemon = true) {
                val up = machines.filter { it.isUp }
                val server = if (up.isEmpty()) null else runCatching { Socket("127.0.0.1", up[turn.getAndIncrement() % up.size].port) }.getOrNull()
                if (server == null) return@thread client.close()
                open += client
                open += server
                thread(isDaemon = true) { pump(server, client, checks = false) }
                pump(client, server, checks = !allowsSockets)
            }
        }

        private fun pump(from: Socket, to: Socket, checks: Boolean) {
            val bytes = ByteArray(16_384)
            runCatching {
                while (true) {
                    val read = from.getInputStream().read(bytes)
                    if (read < 0 || (checks && String(bytes, 0, read).lineSequence().first().contains("/live "))) break
                    to.getOutputStream().write(bytes, 0, read)
                }
            }
            for (socket in listOf(from, to)) {
                open -= socket
                runCatching { socket.close() }
            }
        }

        override fun close() {
            door.close()
            open.forEach { runCatching { it.close() } }
        }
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
        TestPostgres.lock()
        val db = TestPostgres.db
        val host = PostgresUserRepository(db)
            .create("host-${System.nanoTime()}@tbb.org", "Host", null, adult = true, passwordHash = "x", roles = emptyList())
        val machines = listOf(Machine("one"), Machine("two")).onEach { it.start() }
        try {
            Proxy(machines).use { proxy ->
                Proxy(machines, allowsSockets = false).use { strict ->
                    runBlocking(Dispatchers.Default) {
                        withTimeout(3.minutes) { play(jwt.issue(host.id, host.email), machines, proxy.url, strict.url) }
                    }
                }
            }
        } finally {
            machines.forEach { it.stop() }
            transaction(db) {
                UsersTable.update({ UsersTable.id eq host.id }) { it[personId] = null } // the two refer to each other
                PeopleTable.deleteWhere { managedByUserId eq host.id }
                UsersTable.deleteWhere { UsersTable.id eq host.id }
            }
        }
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
