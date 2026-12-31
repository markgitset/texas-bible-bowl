package net.markdrew.biblebowl.client

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.JoinMember
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.LoginRequest
import net.markdrew.biblebowl.api.PLAYER_KEY_HEADER
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The live-game requests [TbbApi] sends, and what proves who sent each. */
class TbbApiGameTest {

    private data class Sent(val call: String, val token: String?, val key: String?, val body: String)

    private val sent = mutableListOf<Sent>()
    private val settings = GameSettingsDto(ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 1, 9)), kinds = emptyList())
    private val settingsJson = """{"reading":{"from":{"bookCode":"ACT","chapter":1,"verse":1},"to":{"bookCode":"ACT","chapter":1,"verse":9}},"kinds":[]}"""
    private val hostView =
        """{"code":"12345","phase":"LOBBY","asking":0,"settings":$settingsJson,"number":0,"total":2,"remainingMs":null,"locked":false,"held":false,"isReplay":false,"players":[]}"""
    private val playerView =
        """{"code":"12345","phase":"LOBBY","asking":0,"name":"Ann","number":0,"total":2,"remainingMs":null,"headStart":0,"score":0}"""
    private val replies = mapOf(
        "POST /auth/login" to """{"token":"adult123","user":{"id":"u1","email":"a@tbb.org","displayName":"A"}}""",
        "GET /games/mine" to """{"openCode":null,"settings":null,"chapters":[]}""",
        "POST /games" to hostView,
        "PUT /games/12345/settings" to hostView,
        "POST /games/12345/host" to "",
        "GET /games/12345/passage" to """{"verses":[]}""",
        "DELETE /games/12345" to "",
        "GET /games/12345" to """{"code":"12345","locked":false}""",
        "POST /games/12345/players" to playerView,
        "POST /games/12345/answers" to "",
        "POST /games/12345/race/answers" to playerView,
    )

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val call = "${exchange.requestMethod} ${exchange.requestURI}"
            sent += Sent(
                call, exchange.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer "),
                exchange.requestHeaders.getFirst(PLAYER_KEY_HEADER), exchange.requestBody.readAllBytes().decodeToString(),
            )
            val reply = replies[call].orEmpty().encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (call !in replies) 404 else if (reply.isEmpty()) 204 else 200, if (reply.isEmpty()) -1 else reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        start()
    }

    private val api = TbbApi("http://127.0.0.1:${server.address.port}")

    @AfterTest
    fun stop() = server.stop(0)

    private fun signedIn(test: suspend () -> Unit) = runBlocking {
        api.login(LoginRequest("a@tbb.org", "secret"))
        sent.clear()
        test()
    }

    @Test
    fun aHostUsesTheAccount() = signedIn {
        api.practiceToken = "child456"
        api.hostHome()
        api.createGame(settings)
        api.changeGame("12345", settings)
        api.commandGame("12345", HostCommand.Lock(true))
        api.gamePassage("12345")
        api.closeGame("12345")
        assertEquals(
            listOf(
                "GET /games/mine", "POST /games", "PUT /games/12345/settings", "POST /games/12345/host",
                "GET /games/12345/passage", "DELETE /games/12345",
            ),
            sent.map { it.call },
        )
        assertEquals(setOf<String?>("adult123"), sent.map { it.token }.toSet())
        assertEquals("""{"type":"lock","on":true}""", sent[3].body)
    }

    @Test
    fun aGuestSendsNoTokenAndASignedInPlayerSendsTheirOwn() = signedIn {
        fun join(person: String?) = JoinRequest("a-long-secret-key", "Ann", members = listOf(JoinMember("Ann", person)))
        api.gameDoor("12345")
        api.joinGame("12345", join(null))
        api.joinGame("12345", join("p1"))
        api.practiceToken = "child456"
        api.joinGame("12345", join("me"))
        assertEquals(listOf(null, null, "adult123", "child456"), sent.map { it.token })
    }

    @Test
    fun anAnswerIsProvedByTheKeyAlone() = signedIn {
        api.answerGame("12345", "a-long-secret-key", GameAnswerRequest(asking = 3, choice = 1, elapsedMs = 900))
        assertEquals(
            Sent("POST /games/12345/answers", null, "a-long-secret-key", """{"asking":3,"choice":1,"elapsedMs":900}"""), sent.single(),
        )
    }

    @Test
    fun aRaceAnswerBringsBackWhatToShowNext() = signedIn {
        val next = api.answerRace("12345", "a-long-secret-key", RaceAnswerRequest(asking = 3, number = 7, choice = 1, elapsedMs = 900))
        assertEquals("Ann", next.name)
        assertEquals(
            Sent("POST /games/12345/race/answers", null, "a-long-secret-key", """{"asking":3,"number":7,"choice":1,"elapsedMs":900}"""),
            sent.single(),
        )
    }
}
