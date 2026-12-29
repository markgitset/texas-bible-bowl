package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.CreateCongregationRequest
import net.markdrew.biblebowl.api.Gender
import net.markdrew.biblebowl.api.ParticipantDto
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.Role
import net.markdrew.biblebowl.api.RoleGrant
import net.markdrew.biblebowl.api.SetPinRequest
import net.markdrew.biblebowl.api.ShirtSize
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.api.UpsertRosterEntryRequest
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.server.data.AddMemberResult
import net.markdrew.biblebowl.server.data.CreateCongregationResult
import net.markdrew.biblebowl.server.data.DEFAULT_SEASON
import net.markdrew.biblebowl.server.data.InMemoryCongregationRepository
import net.markdrew.biblebowl.server.data.InMemoryGameRepository
import net.markdrew.biblebowl.server.data.InMemoryPracticePins
import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import net.markdrew.biblebowl.server.data.InMemoryQuestionRepository
import net.markdrew.biblebowl.server.data.InMemoryRegistrationRepository
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.data.InMemoryUserRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.security.Passwords
import net.markdrew.biblebowl.server.study.StudyDataRegistry
import net.markdrew.biblebowl.server.study.StudyDataService
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

internal const val PASSWORD = "password123"
internal const val PIN = "4821"
private val passwordHash = Passwords.hash(PASSWORD) // slow on purpose, so once is enough

/** An app with practice in it, and shorthand for calling it. */
internal class PracticeWorld(
    access: FeatureAccess = FeatureAccess.ON,
    studySet: String = "acts",
    liveGames: FeatureAccess = FeatureAccess.OFF,
    val clock: MovingClock = MovingClock(Instant.now()),
) {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val season = DEFAULT_SEASON.copy(
        registrationOpensOn = "2000-01-01", registrationClosesOn = "2999-12-31", registrationEnabled = true,
        practiceAccess = access, liveGameAccess = liveGames, studySet = studySet,
    )
    val users = InMemoryUserRepository()
    val seasons = InMemorySeasonRepository(season)
    val congregations = InMemoryCongregationRepository()
    val questions = InMemoryQuestionRepository()
    val practice = InMemoryPracticeRepository()
    val pins = InMemoryPracticePins()
    val games = InMemoryGameRepository()
    val people = InMemoryRegistrationRepository(congregations, history = practice)
    val jwt = JwtService(secret = "test-secret")
    lateinit var http: HttpClient

    fun account(email: String, name: String = "Pat Parent", role: Role = Role.CONTESTANT, adult: Boolean = true): UserRecord =
        users.create(email, name, accountBirthdate(15).takeUnless { adult }, adult, passwordHash, listOf(RoleGrant(role)))

    fun token(user: UserRecord) = jwt.issue(user.id, user.email)

    suspend fun send(method: HttpMethod, path: String, token: String?): HttpResponse =
        http.request(path) { this.method = method; token?.let { header(HttpHeaders.Authorization, "Bearer $it") } }

    suspend inline fun <reified T : Any> send(method: HttpMethod, path: String, token: String?, body: T): HttpResponse =
        http.request(path) {
            this.method = method
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            setBody(body)
        }

    suspend inline fun <reified T> HttpResponse.ok(): T {
        val text = bodyAsText()
        assertTrue(status.value in 200..299, "$status $text")
        return json.decodeFromString(text)
    }

    suspend fun HttpResponse.refused(): Pair<HttpStatusCode, String> =
        status to json.decodeFromString<ApiError>(bodyAsText()).code

    suspend fun list(token: String) = send(HttpMethod.Get, "/practice/people", token).ok<PracticePeopleResponse>()
    suspend fun tryAdd(token: String, name: String, birthdate: String) =
        send(HttpMethod.Post, "/practice/people", token, AddPracticePersonRequest(name, birthdate))
    suspend fun add(token: String, name: String, birthdate: String = "2015-05-01") = tryAdd(token, name, birthdate).ok<PracticePersonDto>()
    suspend fun setPin(token: String, pin: String = PIN) = send(HttpMethod.Put, "/practice/pin", token, SetPinRequest(pin))
    suspend fun device(token: String, id: String) = send(HttpMethod.Post, "/practice/people/$id/device", token)
    suspend fun switch(token: String, request: SwitchRequest) = send(HttpMethod.Post, "/practice/switch", token, request)
    suspend fun switchPeople(token: String, request: SwitchRequest) =
        send(HttpMethod.Post, "/practice/switch/people", token, request)

    /** A parent with a child on a device of their own. */
    inner class Family(email: String = "parent@tbb.org") {
        val parent = account(email)
        val parentToken = token(parent)
        lateinit var child: PracticePersonDto
        lateinit var childToken: String
    }

    suspend fun family(email: String = "parent@tbb.org") = Family(email).apply {
        child = add(parentToken, "Sam Parent")
        assertEquals(HttpStatusCode.NoContent, setPin(parentToken).status)
        childToken = device(parentToken, child.id).ok<PracticeDeviceResponse>().token
    }

    /** A coach enters a contestant; returns their roster entry, which has the claim code. */
    fun roster(
        name: String,
        birthdate: String,
        year: Int = season.eventYear,
        congregation: String = "Church of $name $year",
    ): ParticipantDto {
        val coach = account("coach-${UUID.randomUUID()}@tbb.org", "Coach", Role.COACH)
        val request = CreateCongregationRequest(congregation, "Waco", "TX", mailingAddress = "1 Main St", zip = "76701")
        val congregation = (congregations.create(request, coach.id) as CreateCongregationResult.Created).congregation
        val team = assertNotNull(people.addTeam(congregation.id, year.toString(), "Team A"))
        val entry = UpsertRosterEntryRequest(name, birthdate = birthdate, shirtSize = ShirtSize.YL, gender = Gender.MALE)
        return (people.addMember(team.id, entry) as AddMemberResult.Added).entry
    }

    fun practiced(personId: String) = practice.setStudiedThrough(personId, "acts", ChapterRef(Book.ACT, 9))
    fun studied(personId: String) = practice.studiedThrough(personId, "acts")
}

/** A clock that tests move by hand. */
internal class MovingClock(var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC // the server mustn't rely on this: days run on Texas time
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
}

/** Runs [test] against a server holding [world]'s stores. */
internal fun practiceTest(world: PracticeWorld, study: StudyDataService? = null, test: suspend PracticeWorld.() -> Unit) =
    testApplication {
        world.http = serve(world, study)
        world.test()
    }

/** Starts a server holding [world]'s stores, and returns a client for it. */
internal fun ApplicationTestBuilder.serve(world: PracticeWorld, study: StudyDataService?): HttpClient {
    application {
        module(
            world.users, world.questions, jwt = world.jwt, seasons = world.seasons, congregations = world.congregations,
            practice = world.practice, pins = world.pins, games = world.games, registrations = world.people, clock = world.clock,
            study = study?.let(StudyDataRegistry::fixed),
        )
    }
    return createClient {
        install(ContentNegotiation) { json(world.json) }
        install(WebSockets)
        defaultRequest { contentType(ContentType.Application.Json) }
    }
}
