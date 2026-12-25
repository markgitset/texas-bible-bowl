package net.markdrew.biblebowl.client

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.FindVerseRunRequest
import net.markdrew.biblebowl.api.LoginRequest
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.SetPinRequest
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.api.VerseAnswerDto
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The practice requests [TbbApi] sends, and which token goes with each. */
class TbbApiPracticeTest {

    private data class Sent(val call: String, val token: String?, val body: String)

    private val sent = mutableListOf<Sent>()

    private val person = """{"id":"p1","name":"Sam Parent","firstName":"Sam","division":null,"isSelf":false,"registered":false}"""
    private val people = """{"people":[$person],"hasPin":true}"""
    private val device = """{"token":"child456","person":$person}"""
    private val home = """{"person":$person,"through":null,"streak":0,"daily":"NOT_STARTED","answered":0,"total":0}"""
    private val session = """{"id":"s1","questions":[],"answers":{},"completed":true}"""

    /** What the pretend server answers, by method and path. */
    private val replies = mapOf(
        "POST /auth/login" to """{"token":"adult123","user":{"id":"u1","email":"a@tbb.org","displayName":"A"}}""",
        "GET /auth/me" to """{"id":"u1","email":"a@tbb.org","displayName":"A"}""",
        "GET /practice/people" to people,
        "POST /practice/people" to person,
        "PUT /practice/pin" to "",
        "POST /practice/people/p1/device" to device,
        "DELETE /practice/people/p1/history" to "",
        "DELETE /practice/people/p1" to "",
        "DELETE /practice/devices" to "",
        "POST /practice/switch/people" to people,
        "POST /practice/switch" to device,
        "GET /practice/people/p1" to home,
        "PUT /practice/people/p1/through" to home,
        "POST /practice/people/p1/daily" to session,
        "POST /practice/people/p1/chapter" to session,
        "POST /practice/people/p1/sessions/s1/answers" to """{"completed":true,"streak":3}""",
        "GET /practice/people/p1/progress" to """{"chapters":[],"verseRuns":[]}""",
        "POST /practice/people/p1/find-the-verse" to "[]",
        "POST /practice/people/p1/find-the-verse/runs" to """{"date":"2027-01-04","total":1,"right":1,"elapsedMs":5}""",
    )

    /** On a child's own device the person is always "me". */
    private fun replyTo(call: String) = replies[call] ?: replies[call.replace("/people/me", "/people/p1")]

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val call = "${exchange.requestMethod} ${exchange.requestURI}"
            val token = exchange.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")
            sent += Sent(call, token, exchange.requestBody.readAllBytes().decodeToString())
            val reply = replyTo(call)
            exchange.responseHeaders.add("Content-Type", "application/json")
            when {
                reply == null -> exchange.sendResponseHeaders(404, -1)
                reply.isEmpty() -> exchange.sendResponseHeaders(204, -1)
                else -> {
                    exchange.sendResponseHeaders(200, reply.encodeToByteArray().size.toLong())
                    exchange.responseBody.use { it.write(reply.encodeToByteArray()) }
                }
            }
            exchange.close()
        }
        start()
    }

    private val api = TbbApi("http://127.0.0.1:${server.address.port}")

    @AfterTest
    fun stop() = server.stop(0)

    private val chapter = ChapterDto("ACT", 9)

    /** Every call one person's practice needs, which works from the account or from the child's own device. */
    private suspend fun practiceCalls() {
        api.practiceHome("p1")
        api.setStudiedThrough("p1", chapter)
        api.startDaily("p1")
        api.startChapterPractice("p1", chapter)
        assertEquals(3, api.sendPracticeAnswer("p1", "s1", PracticeAnswerRequest(4, 1, true, 900)).streak)
        api.practiceProgress("p1")
        api.findTheVerse("p1")
        api.saveVerseRun("p1", FindVerseRunRequest("r1", listOf(VerseAnswerDto("V:1", true, 5))))
    }

    private val practicePaths = listOf(
        "GET /practice/people/p1",
        "PUT /practice/people/p1/through",
        "POST /practice/people/p1/daily",
        "POST /practice/people/p1/chapter",
        "POST /practice/people/p1/sessions/s1/answers",
        "GET /practice/people/p1/progress",
        "POST /practice/people/p1/find-the-verse",
        "POST /practice/people/p1/find-the-verse/runs",
    )

    @Test
    fun theAccountManagesItsPeople() = runBlocking {
        api.login(LoginRequest("a@tbb.org", "password123"))
        sent.clear()
        assertEquals("Sam", api.practicePeople().people.single().firstName)
        api.addPracticePerson(AddPracticePersonRequest("Sam Parent", "2015-05-01"))
        api.setPracticePin(SetPinRequest("4821"))
        assertEquals("child456", api.practiceDevice("p1").token)
        api.erasePractice("p1")
        api.removePracticePerson("p1")
        api.signOutPracticeDevices()
        assertEquals(
            listOf(
                Sent("GET /practice/people", "adult123", ""),
                Sent("POST /practice/people", "adult123", """{"name":"Sam Parent","birthdate":"2015-05-01"}"""),
                Sent("PUT /practice/pin", "adult123", """{"pin":"4821"}"""),
                Sent("POST /practice/people/p1/device", "adult123", ""),
                Sent("DELETE /practice/people/p1/history", "adult123", ""),
                Sent("DELETE /practice/people/p1", "adult123", ""),
                Sent("DELETE /practice/devices", "adult123", ""),
            ),
            sent,
        )
    }

    @Test
    fun practicingFromTheAccountUsesItsToken() = runBlocking {
        api.login(LoginRequest("a@tbb.org", "password123"))
        sent.clear()
        practiceCalls()
        assertEquals(practicePaths.map { it to "adult123" }, sent.map { it.call to it.token })
        assertEquals("""{"bookCode":"ACT","chapter":9}""", sent[1].body)
        assertEquals("""{"bookCode":"ACT","chapter":9}""", sent[3].body)
        assertEquals("""{"index":4,"attempt":1,"correct":true,"elapsedMs":900}""", sent[4].body)
        assertEquals("""{"runId":"r1","answers":[{"questionKey":"V:1","correct":true,"elapsedMs":5}]}""", sent[7].body)
    }

    @Test
    fun aChildsDeviceUsesItsOwnTokenForPracticeOnly() = runBlocking {
        api.login(LoginRequest("a@tbb.org", "password123"))
        api.practiceToken = "child456"
        sent.clear()
        practiceCalls()
        api.practiceSwitchPeople(SwitchRequest(pin = "4821"))
        api.practiceSwitch(SwitchRequest(pin = "4821", personId = "p1"))
        assertEquals(setOf<String?>("child456"), sent.map { it.token }.toSet())
        val asMe = practicePaths.map { it.replace("/p1", "/me") }
        assertEquals(asMe + listOf("POST /practice/switch/people", "POST /practice/switch"), sent.map { it.call })

        sent.clear()
        api.me()
        api.practicePeople()
        assertEquals(listOf<String?>("adult123", "adult123"), sent.map { it.token }, "account pages never use the child's")
    }

    @Test
    fun signedOutOfTheAccountAChildsTokenGoesNowhereElse() = runBlocking {
        api.practiceToken = "child456"
        api.practiceHome("p1")
        runCatching { api.me() }
        assertEquals(listOf("child456", null), sent.map { it.token })
    }
}
