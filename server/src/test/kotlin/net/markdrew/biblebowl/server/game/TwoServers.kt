package net.markdrew.biblebowl.server.game

import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.markdrew.biblebowl.api.FeatureAccess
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

private val study = inventedStudyService(
    "acts",
    InventedChapter("The Long Road" to listOf("A baker walked home."), "The Winter" to listOf("It was cold.")),
    InventedChapter("The Storm" to listOf("The wind rose."), "The Calm" to listOf("Everyone slept.")),
    InventedChapter("The Harvest" to listOf("The farmers sang.")),
    InventedChapter("The Feast" to listOf("They ate until morning.")),
    InventedChapter("The Journey" to listOf("They left at dawn.")),
)
internal val classJwt = JwtService(secret = "test-secret")
private val seasons = InMemorySeasonRepository(DEFAULT_SEASON.copy(studySet = "acts", liveGameAccess = FeatureAccess.ON))

/** A server on a port of its own, that can stop and start again. */
internal class Machine {
    val port = ServerSocket(0).use { it.localPort }
    @Volatile private var server: EmbeddedServer<*, *>? = null
    val isUp get() = server != null

    fun start() {
        val db = TestPostgres.db
        server = embeddedServer(Netty, port, "127.0.0.1") {
            module(
                users = PostgresUserRepository(db), games = PostgresGameRepository(db), jwt = classJwt, seasons = seasons,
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
internal class Proxy(private val machines: List<Machine>, private val allowsSockets: Boolean = true) : AutoCloseable {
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

/** Two servers over one Postgres, reached as they are behind Fly, for a host with this token. The second address refuses live connections. */
internal fun withTwoServers(body: suspend CoroutineScope.(token: String, machines: List<Machine>, url: String, urlWithoutSockets: String) -> Unit) {
    TestPostgres.lock()
    val db = TestPostgres.db
    val host = PostgresUserRepository(db)
        .create("host-${System.nanoTime()}@tbb.org", "Host", null, adult = true, passwordHash = "x", roles = emptyList())
    val machines = List(2) { Machine() }.onEach { it.start() }
    try {
        Proxy(machines).use { proxy ->
            Proxy(machines, allowsSockets = false).use { strict ->
                runBlocking(Dispatchers.Default) {
                    withTimeout(3.minutes) { body(classJwt.issue(host.id, host.email), machines, proxy.url, strict.url) }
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
