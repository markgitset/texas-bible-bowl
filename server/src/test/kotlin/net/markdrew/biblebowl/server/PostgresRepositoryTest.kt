package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import net.markdrew.biblebowl.api.ClaimPersonResponse
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.data.closeAccount
import net.markdrew.biblebowl.api.CreateCongregationRequest
import net.markdrew.biblebowl.api.ContactInfoDto
import net.markdrew.biblebowl.api.ContactPreference
import net.markdrew.biblebowl.api.Gender
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.api.Role
import net.markdrew.biblebowl.api.RoleGrant
import net.markdrew.biblebowl.api.ShirtSize
import net.markdrew.biblebowl.api.UpdateCongregationRequest
import net.markdrew.biblebowl.api.UpsertGuestRequest
import net.markdrew.biblebowl.api.UpsertIndividualRequest
import net.markdrew.biblebowl.api.UpsertRosterEntryRequest
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.Round
import net.markdrew.biblebowl.model.StandardStudySet
import net.markdrew.biblebowl.api.StudyMaterialType
import net.markdrew.biblebowl.api.StudySection
import net.markdrew.biblebowl.api.SubmitQuestionRequest
import net.markdrew.biblebowl.api.UpsertStudyMaterialRequest
import net.markdrew.biblebowl.server.data.GameResultLine
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.PracticeSession
import net.markdrew.biblebowl.server.data.QuestionScope
import net.markdrew.biblebowl.api.AddCabinAssignmentRequest
import net.markdrew.biblebowl.api.SeedMemberDto
import net.markdrew.biblebowl.api.UpsertCabinRequest
import net.markdrew.biblebowl.api.UpsertTribeRequest
import net.markdrew.biblebowl.server.data.AddLeaderResult
import net.markdrew.biblebowl.server.data.AddMemberResult
import net.markdrew.biblebowl.server.data.CabinAssignmentsTable
import net.markdrew.biblebowl.server.data.CabinResult
import net.markdrew.biblebowl.server.data.TribeResult
import net.markdrew.biblebowl.server.data.CabinsTable
import net.markdrew.biblebowl.server.data.CheckoutDutiesTable
import net.markdrew.biblebowl.server.data.PostgresHousingRepository
import net.markdrew.biblebowl.server.data.PostgresSeasonRepository
import net.markdrew.biblebowl.server.data.PostgresTribeRepository
import net.markdrew.biblebowl.server.data.TribeLeadersTable
import net.markdrew.biblebowl.server.data.TribesTable
import net.markdrew.biblebowl.server.data.CongregationsTable
import net.markdrew.biblebowl.server.data.CreateCongregationResult
import net.markdrew.biblebowl.server.data.DELETED_USER_NAME
import net.markdrew.biblebowl.server.data.DatabaseFactory
import net.markdrew.biblebowl.server.data.DbSettings
import net.markdrew.biblebowl.server.data.EnrollResult
import net.markdrew.biblebowl.server.data.MergeResult
import net.markdrew.biblebowl.server.data.ParticipantsTable
import net.markdrew.biblebowl.server.data.PeopleTable
import net.markdrew.biblebowl.server.data.PersonClaimResult
import net.markdrew.biblebowl.server.data.PostgresCongregationRepository
import net.markdrew.biblebowl.server.data.PostgresPracticePins
import net.markdrew.biblebowl.server.data.PostgresPracticeRepository
import net.markdrew.biblebowl.server.data.PostgresQuestionRepository
import net.markdrew.biblebowl.server.data.PostgresRegistrationRepository
import net.markdrew.biblebowl.server.data.PostgresScoreRepository
import net.markdrew.biblebowl.server.data.PostgresTesterIdRepository
import net.markdrew.biblebowl.server.data.PostgresUserRepository
import net.markdrew.biblebowl.server.data.QuestionStatsTable
import net.markdrew.biblebowl.server.data.QuestionVotesTable
import net.markdrew.biblebowl.server.data.QuestionsTable
import net.markdrew.biblebowl.server.data.RegistrationsTable
import net.markdrew.biblebowl.server.data.RoleGrantsTable
import net.markdrew.biblebowl.server.data.ScoreReleasesTable
import net.markdrew.biblebowl.server.data.ScoresTable
import net.markdrew.biblebowl.server.data.PostgresStudyMaterialRepository
import net.markdrew.biblebowl.server.data.SeasonSitesTable
import net.markdrew.biblebowl.server.data.StudyMaterialFile
import net.markdrew.biblebowl.server.data.StudyMaterialsTable
import net.markdrew.biblebowl.server.data.TeamsTable
import net.markdrew.biblebowl.server.data.UpdateCongregationResult
import net.markdrew.biblebowl.server.data.UsersTable
import net.markdrew.biblebowl.api.EventSiteDto
import net.markdrew.biblebowl.server.data.DEFAULT_SEASON
import net.markdrew.biblebowl.server.security.Passwords
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.eq
import org.junit.AfterClass
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.ClaimPersonRequest
import net.markdrew.biblebowl.api.MergePeopleRequest
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.security.JwtService
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.UUID
import java.sql.DriverManager
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource
import org.postgresql.ds.PGSimpleDataSource
import io.ktor.http.HttpStatusCode
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.server.data.SeasonRepository
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Integration test against a real Postgres (docker-compose `postgres` service). Skips (vacuously passes)
 * when Postgres isn't reachable so unit-test runs don't require Docker.
 * Run: `docker compose up -d postgres && ./gradlew :server:test`
 *
 * Concurrent runs are safe but serialized: the suite holds a Postgres advisory lock for the
 * duration of the class (see [lockSuite]), so a `:server:test` started while another is mid-class
 * waits its turn instead of corrupting it (#147).
 */
class PostgresRepositoryTest : PracticeRepositoryChecks() {

    companion object {
        private val available: Boolean by lazy {
            runCatching {
                DriverManager.getConnection(
                    "jdbc:postgresql://localhost:5432/biblebowl", "biblebowl", "biblebowl-dev",
                ).close()
            }.isSuccess
        }

        // One pool for the whole suite: every DatabaseFactory.connect() builds a fresh Hikari pool
        // (5 eager connections) that nothing ever closes, so per-test connects leak pools until
        // Postgres's connection cap — CI died with "FATAL: sorry, too many clients already".
        private val db by lazy { DatabaseFactory.connect() }

        // Everything on this machine shares the one dev Postgres at :5432, so two overlapping
        // `:server:test` runs (e.g. parallel worktree sessions) interleave their per-test
        // cleanTables sweeps with each other's test bodies — the FK-violation/deadlock bursts of
        // issue #147. A session-level advisory lock serializes whole suite runs instead: the
        // first cleanTables blocks until any other run's JVM releases it (in [unlockSuite], or by
        // exiting). Held on a dedicated connection so pool churn can't drop it early.
        private const val SUITE_LOCK_KEY = 0x7BB7E57L // "TBB TEST"
        private var suiteLockConnection: java.sql.Connection? = null

        private fun lockSuite() {
            if (suiteLockConnection != null) return
            val settings = DbSettings.fromEnv()
            suiteLockConnection = DriverManager.getConnection(
                settings.jdbcUrl, settings.user, settings.password,
            ).also { conn ->
                conn.createStatement().use { statement ->
                    val locked = statement.executeQuery("SELECT pg_try_advisory_lock($SUITE_LOCK_KEY)")
                        .use { it.next() && it.getBoolean(1) }
                    if (!locked) {
                        println("Another PostgresRepositoryTest run holds the suite lock — waiting for it to finish")
                        statement.execute("SELECT pg_advisory_lock($SUITE_LOCK_KEY)")
                    }
                }
            }
        }

        @JvmStatic
        @AfterClass
        fun unlockSuite() {
            suiteLockConnection?.close() // closing the session releases the advisory lock
            suiteLockConnection = null
        }
    }

    @BeforeTest
    fun cleanTables() {
        if (!available) return
        lockSuite() // before db: the pool + Flyway migration also stay inside the lock
        transaction(db) {
            QuestionVotesTable.deleteAll()
            QuestionsTable.deleteAll()
            ScoresTable.deleteAll()
            ScoreReleasesTable.deleteAll()
            TribeLeadersTable.deleteAll()
            TribesTable.deleteAll()
            CabinAssignmentsTable.deleteAll()
            CabinsTable.deleteAll()
            CheckoutDutiesTable.deleteAll()
            ParticipantsTable.deleteAll() // before teams/registrations/people (FK-references all)
            TeamsTable.deleteAll()
            RegistrationsTable.deleteAll()
            SeasonSitesTable.deleteAll()
            CongregationsTable.deleteAll()
            RoleGrantsTable.deleteAll()
            StudyMaterialsTable.deleteAll() // before users (created_by FK)
            QuestionStatsTable.deleteAll() // the other practice tables go with their people (cascade)
            // users.person_id <-> people.managed_by_user_id is a cycle: break both links first.
            UsersTable.update { it[personId] = null }
            PeopleTable.update { it[managedByUserId] = null }
            UsersTable.deleteAll()
            PeopleTable.deleteAll()
            // Seasons rows are kept: PostgresSeasonRepository seeds the default and ensureSeasonRow
            // fills any referenced year, so tests don't need to recreate them each time.
        }
    }

    override fun practiceStores(): Stores? = if (available) storesOn(db) else null

    private fun storesOn(db: Database): Stores {
        val practice = PostgresPracticeRepository(db)
        val registrations = PostgresRegistrationRepository(db, history = practice)
        return Stores(
            practice, PostgresPracticePins(db), PostgresUserRepository(db), PostgresCongregationRepository(db),
            registrations, registrations,
        )
    }

    @Test
    fun deletingAnAccountClearsItsPracticePin() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val pins = PostgresPracticePins(db)
        val parent = users.create("pin@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
        pins.set(parent.id, "hash")
        assertTrue(users.deleteAccount(parent.id))
        assertTrue(!pins.hasPin(parent.id))
    }

    @Test
    fun aTeenLeavingErasesTheirPracticeButStaysOnTheirParentsAccount() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val practice = PostgresPracticeRepository(db)
        val registrations = PostgresRegistrationRepository(db, history = practice)
        val parent = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
        val teen = users.create("teen@tbb.org", "Teen", "2010-05-01", adult = false, passwordHash = "x", roles = emptyList())
        val teenPersonId = assertNotNull(users.findById(teen.id)?.personId)
        transaction(db) { PeopleTable.update({ PeopleTable.id eq teenPersonId }) { it[managedByUserId] = parent.id } }
        practice.setStudiedThrough(teenPersonId, "acts", ChapterRef(Book.ACT, 5))
        registrations.releaseAccount(teen.id)
        assertTrue(!practice.hasHistory(teenPersonId))
        assertTrue(teenPersonId in registrations.peopleManagedBy(parent.id).map { it.person.id })
    }

    @Test
    fun aParentLeavingKeepsThePracticeOfAChildWithTheirOwnAccount() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val practice = PostgresPracticeRepository(db)
        val registrations = PostgresRegistrationRepository(db, history = practice)
        val parent = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
        val teen = users.create("teen@tbb.org", "Teen", "2010-05-01", adult = false, passwordHash = "x", roles = emptyList())
        val teenPersonId = assertNotNull(users.findById(teen.id)?.personId)
        transaction(db) { PeopleTable.update({ PeopleTable.id eq teenPersonId }) { it[managedByUserId] = parent.id } }
        practice.setStudiedThrough(teenPersonId, "acts", ChapterRef(Book.ACT, 5))

        registrations.releaseAccount(parent.id)
        assertTrue(practice.hasHistory(teenPersonId), "the teen still has an account of their own")
        registrations.releaseAccount(teen.id)
        assertTrue(!practice.hasHistory(teenPersonId))
    }

    @Test
    fun someoneWithAnAccountCannotBeRemoved() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val teen = users.create("teen@tbb.org", "Teen", "2010-05-01", adult = false, passwordHash = "x", roles = emptyList())
        val people = PostgresRegistrationRepository(db, history = PostgresPracticeRepository(db))
        assertTrue(!people.removePerson(assertNotNull(users.findById(teen.id)?.personId)))
    }

    /** Runs [write] in a transaction that stays open while [meanwhile] starts, as when two requests overlap. */
    private fun overlapping(write: () -> Unit, meanwhile: () -> Unit) {
        val written = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val threads = Executors.newFixedThreadPool(2)
        try {
            val writing = threads.submit { transaction(db) { write(); written.countDown(); finish.await(10, TimeUnit.SECONDS) } }
            assertTrue(written.await(10, TimeUnit.SECONDS))
            val other = threads.submit(meanwhile)
            Thread.sleep(300) // long enough for it to reach whatever it will wait for
            finish.countDown()
            writing.get(10, TimeUnit.SECONDS)
            other.get(10, TimeUnit.SECONDS)
        } finally {
            threads.shutdownNow()
        }
    }

    private fun PracticeRepository.startReview(person: String, day: Int = 500): PracticeSession {
        val question = PracticeQuestionDto("item", PracticeKind.DETAIL, "item", "Who?", listOf("a", "b"), 0, answer = "a")
        return createSession(PracticeSession(UUID.randomUUID().toString(), person, "acts", day, null, listOf(question), emptyMap(), false))
    }

    @Test
    fun practiceBeingSavedSurvivesAMergeOrARosterRemoval() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        with(stores) {
            val parent = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
            val keep = assertNotNull(people.addPerson("Sam", "2015-05-01", parent.id)).id
            val merge = assertNotNull(people.addPerson("Samuel", "2015-05-01", parent.id)).id
            val session = practice.startReview(merge)
            overlapping(
                write = { practice.recordAnswer(merge, session.id, 0, 0, true, 1000, null, 500) },
                meanwhile = { people.mergePeople(keep, merge) },
            )
            assertEquals(mapOf("item" to MemoryState(1, 501)), practice.memory(keep, "acts"))
            assertEquals(setOf(500), practice.completedDays(keep, "acts"))

            val church = assertIs<CreateCongregationResult.Created>(congregations.create(
                CreateCongregationRequest("First Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"), parent.id,
            )).congregation
            val team = assertNotNull(registrations.addTeam(church.id, "2027", "Team A"))
            val rostered = assertIs<AddMemberResult.Added>(registrations.addMember(
                team.id, UpsertRosterEntryRequest("Ruth", "2015-05-01", ShirtSize.YM, Gender.FEMALE),
            )).entry
            val ruth = assertNotNull(registrations.contestantIdForMember(rostered.id))
            overlapping(write = { practice.startReview(ruth) }, meanwhile = { registrations.deleteMember(rostered.id) })
            assertNotNull(practice.dailySession(ruth, "acts", 500))
        }
    }

    /** One adult account, "val@tbb.org", calling a server on the real database. */
    private class Claiming(val stores: Stores, val adult: UserRecord, val api: HttpClient) {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        suspend fun people() = json.decodeFromString<PracticePeopleResponse>(api.get("/practice/people").bodyAsText()).people
        suspend fun claim(code: String): PersonRelation =
            json.decodeFromString<ClaimPersonResponse>(api.post("/people/claim") { setBody(ClaimPersonRequest(code)) }.bodyAsText()).relation
    }

    private fun claiming(name: String, test: suspend Claiming.() -> Unit) {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        val open = DEFAULT_SEASON.copy(practiceAccess = FeatureAccess.ON, registrationEnabled = true)
        val jwt = JwtService(secret = "test-secret")
        val adult = stores.users.create("val@tbb.org", name, null, adult = true, passwordHash = "x", roles = listOf(RoleGrant(Role.ADMIN)))
        testApplication {
            application {
                module(
                    stores.users, jwt = jwt, seasons = InMemorySeasonRepository(open), congregations = stores.congregations,
                    practice = stores.practice, registrations = stores.registrations,
                )
            }
            val api = createClient {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
                defaultRequest {
                    contentType(ContentType.Application.Json)
                    header(HttpHeaders.Authorization, "Bearer ${jwt.issue(adult.id, adult.email)}")
                }
            }
            Claiming(stores, adult, api).test()
        }
    }

    /** Registers a guest whose contact email is "val@tbb.org"; returns their person id and claim code. */
    private fun Claiming.guest(name: String, year: String = "2027"): Pair<String, String> {
        val church = assertIs<CreateCongregationResult.Created>(stores.congregations.create(
            CreateCongregationRequest("Church $year", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"), adult.id,
        )).congregation
        val known = transaction(db) { PeopleTable.selectAll().map { it[PeopleTable.id] } }
        stores.registrations.addGuest(church.id, year, UpsertGuestRequest(
            name, ShirtSize.AM, gender = Gender.FEMALE, contact = ContactInfoDto(email = "val@tbb.org"),
        ))
        return transaction(db) {
            PeopleTable.selectAll().single { it[PeopleTable.id] !in known }
                .let { it[PeopleTable.id] to it[PeopleTable.claimCode] }
        }
    }

    // Signed up before being registered, so there are two of them until they claim the registration.
    @Test
    fun anAdultsPracticeFollowsThemThroughAClaimAndAMerge() = claiming("Val") {
        val before = assertNotNull(adult.personId)
        stores.practice.startReview(before)
        val (registered, code) = guest("Val Volunteer")
        assertEquals(before, people().single().id)

        assertEquals(PersonRelation.SELF, claim(code))
        assertEquals(Triple(registered, true, true), people().single().let { Triple(it.id, it.isSelf, it.registered) })
        assertNotNull(stores.practice.dailySession(registered, "acts", 500))

        val corrected = assertNotNull(stores.people.addPerson("Valerie Volunteer", null, adult.id)).id
        api.post("/admin/people/merge") { setBody(MergePeopleRequest(keepId = corrected, mergeId = registered)) }
        assertEquals(corrected to true, people().single().let { it.id to it.isSelf })
        assertNotNull(stores.practice.dailySession(corrected, "acts", 500))
    }

    // Guests are a new person each season, so an adult claims a new one every year.
    @Test
    fun anAdultClaimingTheirNextRegistrationKeepsTheirPractice() = claiming("Val") {
        val (first, code) = guest("Val Volunteer", "2026")
        claim(code)
        stores.practice.startReview(first)
        val (second, nextCode) = guest("Val Volunteer", "2027")
        assertEquals(PersonRelation.SELF, claim(nextCode))
        assertEquals(listOf(second to true), people().map { it.id to it.isSelf })
        assertNotNull(stores.practice.dailySession(second, "acts", 500))
    }

    // The same first name under the same email is enough to call them the account holder, but not to merge two records.
    @Test
    fun anAdultClaimingUnderAnotherSurnameKeepsBothRecordsAndTheirPractice() = claiming("Val") {
        val (maiden, code) = guest("Val Miller", "2026")
        claim(code)
        stores.practice.startReview(maiden)
        val (married, nextCode) = guest("Val Volunteer", "2027")
        assertEquals(PersonRelation.SELF, claim(nextCode))
        assertEquals(setOf(married to true, maiden to false), people().map { it.id to it.isSelf }.toSet())
        assertNotNull(stores.practice.dailySession(married, "acts", 500))
        assertTrue(!stores.practice.hasHistory(maiden))
    }

    @Test
    fun approvingOrWithdrawingAQuestionIsNoticed() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val questions = PostgresQuestionRepository(db)
        val author = PostgresUserRepository(db).create("author@tbb.org", "Author", null, adult = true, passwordHash = "x", roles = emptyList())
        val request = SubmitQuestionRequest(Round.FACT_FINDER, "Who?", "a", listOf("Acts 1:1"), listOf("a", "b"), "ACT", 1)
        val question = questions.submit(author.id, null, request, Book.ACT)
        val before = questions.approvals
        questions.setStatus(question.id, QuestionStatus.APPROVED)
        assertEquals(before + 1, questions.approvals)
        questions.seedApproved(author.id, null, listOf(request))
        assertEquals(before + 2, questions.approvals)
    }

    /** Counts trips to the database, which is far enough from the server that each one costs about 45 ms. */
    @Test
    fun anAnswerTakesFewTripsToTheDatabase() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val trips = AtomicInteger()
        val stores = storesOn(Database.connect(countingTrips(trips)))
        val jwt = JwtService(secret = "test-secret")
        var seasonReads = 0
        val season = InMemorySeasonRepository(DEFAULT_SEASON.copy(practiceAccess = FeatureAccess.ON))
        val seasons = object : SeasonRepository by season {
            override fun current() = season.current().also { seasonReads++ }
        }
        val parent = stores.users.create("val@tbb.org", "Val", null, adult = true, passwordHash = "x", roles = emptyList())
        val sam = assertNotNull(stores.people.addPerson("Sam", "2015-05-01", parent.id)).id
        val today = LocalDate.now(TBB_ZONE).toEpochDay().toInt()
        val question = PracticeQuestionDto("item", PracticeKind.DETAIL, "item", "Who?", listOf("a", "b"), 0, answer = "a")
        val session = stores.practice.createSession(
            PracticeSession(UUID.randomUUID().toString(), sam, "acts", today, null, listOf(question, question), emptyMap(), false),
        )
        val token = jwt.issuePractice(stores.practice.addDevice(parent.id, sam))
        testApplication {
            application {
                module(
                    stores.users, jwt = jwt, seasons = seasons, congregations = stores.congregations,
                    practice = stores.practice, registrations = stores.registrations,
                )
            }
            suspend fun answer(index: Int, attempt: Int) {
                val status = client.post("/practice/people/me/sessions/${session.id}/answers") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody(Json.encodeToString(PracticeAnswerRequest(index, attempt, false, 1000)))
                }.status
                assertEquals(HttpStatusCode.OK, status)
            }
            answer(0, 0) // the day's first request also tidies up
            trips.set(0)
            seasonReads = 0
            answer(0, 1)
            assertTrue(trips.get() in 5..12, "${trips.get()} trips")
            assertEquals(1, seasonReads)
        }
    }

    /** A connection pool of one that adds every statement and commit it sends to [trips]. */
    private fun countingTrips(trips: AtomicInteger): DataSource {
        val settings = DbSettings.fromEnv()
        fun <T : Any> counted(target: Any, type: Class<T>): T = type.cast(
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                if (method.name.startsWith("execute") || method.name == "commit") trips.incrementAndGet()
                val result = try {
                    method.invoke(target, *args.orEmpty())
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                }
                if (result is PreparedStatement) counted(result, PreparedStatement::class.java) else result
            },
        )
        return object : PGSimpleDataSource() {
            override fun getConnection(): Connection = counted(super.getConnection(), Connection::class.java)
        }.apply { setUrl(settings.jdbcUrl); user = settings.user; password = settings.password }
    }

    // A coach may register a child, or a spouse, under the parent's email and without a birthday.
    @Test
    fun claimingSomeoneElseUnderYourEmailLeavesYouYourself() = claiming("Val Volunteer") {
        val me = assertNotNull(adult.personId)
        stores.practice.startReview(me)
        val (timmy, code) = guest("Timmy Volunteer")
        assertEquals(PersonRelation.MANAGED, claim(code))
        assertEquals(listOf(me to true, timmy to false), people().map { it.id to it.isSelf })
        assertNotNull(stores.practice.dailySession(me, "acts", 500))
        assertTrue(!stores.practice.hasHistory(timmy))
    }

    @Test
    fun twoAccountsClaimingOnePersonAtOnceCannotBothHaveThem() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        with(stores) {
            val (mom, dad) = listOf("mom@tbb.org", "dad@tbb.org")
                .map { users.create(it, "Parent", null, adult = true, passwordHash = "x", roles = emptyList()).id }
            val sam = assertNotNull(people.addPerson("Sam", "2015-05-01", mom))
            transaction(db) { PeopleTable.update({ PeopleTable.id eq sam.id }) { it[managedByUserId] = null } }
            val code = assertNotNull(sam.claimCode)
            overlapping(
                write = { assertIs<PersonClaimResult.Claimed>(people.claimPerson(code, mom)) },
                meanwhile = { assertIs<PersonClaimResult.AlreadyClaimed>(people.claimPerson(code, dad)) },
            )
            assertTrue(people.manages(mom, sam.id))
        }
    }

    @Test
    fun nobodyIsAddedToAnAccountBeingDeleted() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        with(stores) {
            fun parent() = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList()).id
            val leaving = parent()
            overlapping(
                write = { users.deleteAccount(leaving) },
                meanwhile = { assertNull(people.addPerson("Sam", "2015-05-01", leaving)) },
            )
            // Added after the people were released, but before the account was gone.
            val second = parent()
            val slow = object : UserRepository by users {
                override fun deleteAccount(userId: String): Boolean {
                    assertNotNull(people.addPerson("Sam", "2015-05-01", userId))
                    return users.deleteAccount(userId)
                }
            }
            slow.closeAccount(second, people)
            assertEquals(emptyList(), people.searchPeople("Sam"))
        }
    }

    @Test
    fun aGameAnswerForSomeoneWhoIsGoneIsSkipped() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        val line = GameResultLine("item1", "question1", correct = false, elapsedMs = 1000)
        assertFalse(stores.practice.recordGameAnswer("nobody", "acts", line, null, today = 500, countInTotals = true))
        assertFalse(stores.practice.setExpectedShare("nobody", 60))
        assertEquals(emptyList(), stores.practice.questionTotals("acts"))
    }

    @Test
    fun deletingAnAccountForgetsItsDevices() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        with(stores) {
            val parent = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
            val device = practice.addDevice(parent.id, assertNotNull(people.addPerson("Sam", "2015-05-01", parent.id)).id)
            users.deleteAccount(parent.id)
            assertNull(practice.device(device))
        }
    }

    @Test
    fun practiceBeingSavedIsErasedWithTheAccount() {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        with(stores) {
            val parent = users.create("p@tbb.org", "Parent", null, adult = true, passwordHash = "x", roles = emptyList())
            val church = assertIs<CreateCongregationResult.Created>(congregations.create(
                CreateCongregationRequest("First Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"), parent.id,
            )).congregation
            val team = assertNotNull(registrations.addTeam(church.id, "2027", "Team A"))
            val rostered = assertIs<AddMemberResult.Added>(registrations.addMember(
                team.id, UpsertRosterEntryRequest("Ruth", "2015-05-01", ShirtSize.YM, Gender.FEMALE),
            )).entry
            val ruth = assertIs<PersonClaimResult.Claimed>(people.claimPerson(rostered.claimCode, parent.id)).person.id
            practice.startReview(ruth, day = 499)
            overlapping(write = { practice.startReview(ruth, day = 500) }, meanwhile = { people.releaseAccount(parent.id) })
            assertNull(practice.dailySession(ruth, "acts", 500))
            assertTrue(!practice.hasHistory(ruth))
        }
    }

    @Test
    fun userRoundTripsWithRoleGrants() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)

        val created = users.create(
            email = "Coach@TBB.org", // case-insensitivity check
            displayName = "Coach Paul",
            birthdate = null,
            adult = true,
            passwordHash = Passwords.hash("password123"),
            roles = listOf(RoleGrant(Role.COACH), RoleGrant(Role.CONTESTANT)),
        )
        val byEmail = users.findByEmail("coach@tbb.org")
        assertNotNull(byEmail)
        assertEquals(created.id, byEmail.id)
        assertEquals(setOf(Role.COACH, Role.CONTESTANT), byEmail.roles.map { it.role }.toSet())
        assertEquals(created.id, users.findById(created.id)?.id)

        // Contact info (item 9, F3) persists via updateProfile and reads back; blank clears to null.
        val contact = ContactInfoDto(phone = "555-0100", city = "Waco", preference = ContactPreference.PHONE)
        users.updateProfile(created.id, "Coach Paul", null, adult = true, contact = contact)
        assertEquals(contact, users.findById(created.id)?.contact)
        users.updateProfile(created.id, "Coach Paul", null, adult = true, contact = null)
        assertNull(users.findById(created.id)?.contact)
    }

    @Test
    fun questionLifecycleSubmitVoteModerate() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val questions = PostgresQuestionRepository(db)

        val author = users.create("kid@tbb.org", "Timothy", "2013-05-01", adult = false,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        val voter = users.create("friend@tbb.org", "Silas", "2013-06-01", adult = false,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))

        val q = questions.submit(author.id, author.displayName, SubmitQuestionRequest(
            roundType = Round.FIND_THE_VERSE,
            prompt = "\"Repent and be baptized every one of you\"",
            answer = "Acts 2:38",
            references = listOf("ACT2:38"),
            chapter = 2,
        ), book = Book.ACT)
        assertEquals(QuestionStatus.PENDING, q.status)
        assertEquals("ACT", q.bookCode)

        // Voting is idempotent per user.
        questions.vote(q.id, voter.id)
        val voted = questions.vote(q.id, voter.id)
        assertEquals(1, voted?.votes)

        // Moderation flips status; approved question appears in the chapter-scoped list.
        val approved = questions.setStatus(q.id, QuestionStatus.APPROVED)
        assertEquals(QuestionStatus.APPROVED, approved?.status)
        val listed = questions.list(QuestionStatus.APPROVED, QuestionScope.Chapter(Book.ACT.chapterRef(2)))
        assertTrue(listed.any { it.id == q.id })
        assertEquals("Timothy", listed.first { it.id == q.id }.authorName)
        assertEquals("ACT", listed.first { it.id == q.id }.bookCode)
        assertTrue(
            questions.list(QuestionStatus.APPROVED, QuestionScope.Chapter(Book.ACT.chapterRef(3)))
                .none { it.id == q.id },
        )
        // The same chapter of a DIFFERENT book must not match — chapter numbers are book-relative.
        assertTrue(
            questions.list(QuestionStatus.APPROVED, QuestionScope.Chapter(Book.JOH.chapterRef(2)))
                .none { it.id == q.id },
        )
    }

    @Test
    fun seedApprovedBulkInsertsAndCountByAuthorGuardsIdempotency() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val questions = PostgresQuestionRepository(db)

        val seeder = users.create("seeder@tbb.org", "Seeder", null, adult = true,
            passwordHash = "!", roles = emptyList())
        assertEquals(0, questions.countByAuthor(seeder.id))

        val requests = (1..3).map { n ->
            SubmitQuestionRequest(
                roundType = Round.FACT_FINDER,
                prompt = "Seeded question $n?",
                answer = "Choice A",
                references = listOf("Acts 2:$n"),
                choices = listOf("Choice A", "Choice B", "Choice C", "Choice D"),
                chapter = 2,
            )
        }
        assertEquals(3, questions.seedApproved(seeder.id, seeder.displayName, requests))
        assertEquals(3, questions.countByAuthor(seeder.id))

        val listed = questions.list(QuestionStatus.APPROVED, QuestionScope.Chapter(Book.ACT.chapterRef(2)))
            .filter { it.authorId == seeder.id }
        assertEquals(3, listed.size)
        assertTrue(listed.all { it.roundType == Round.FACT_FINDER && it.status == QuestionStatus.APPROVED })
        assertTrue(listed.all { it.answer in it.choices && it.votes == 0 })
        assertTrue(listed.all { it.references.single().startsWith("Acts 2:") })
        // seedApproved infers the book from the references when the request doesn't carry a bookCode.
        assertTrue(listed.all { it.bookCode == "ACT" })
        assertEquals("Seeder", listed.first().authorName)
    }

    @Test
    fun questionListScopesByStudySetRangesInConstantStatements() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val questions = PostgresQuestionRepository(db)
        val author = users.create("scoped@tbb.org", "Scoped", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))

        fun submit(book: Book, chapter: Int?): String = questions.submit(
            author.id, author.displayName,
            SubmitQuestionRequest(
                roundType = Round.FACT_FINDER,
                prompt = "About ${book.name} ${chapter ?: "as a whole"}?",
                answer = "Yes",
                chapter = chapter,
            ),
            book = book,
        ).id.also { questions.setStatus(it, QuestionStatus.APPROVED) }

        val exo5 = submit(Book.EXO, 5)        // in Life of Moses (Exo 1-20)
        val exo25 = submit(Book.EXO, 25)      // in a gap (Exo 21-31 not in the set)
        val num14 = submit(Book.NUM, 14)      // in (Num 10-14)
        val deu32 = submit(Book.DEU, 32)      // in (Deut 31-34)
        val joh3 = submit(Book.JOH, 3)        // different book entirely
        val exoWide = submit(Book.EXO, null)  // book-wide: about Exodus as a whole

        // A multi-book study set is one derived query over its chapter ranges — including, by default,
        // the scoped books' book-wide (chapter IS NULL) questions.
        val moses = QuestionScope.Ranges(StandardStudySet.LIFE_OF_MOSES.set.chapterRanges)
        val statements = QueryCountInterceptor.measure {
            val ids = questions.list(QuestionStatus.APPROVED, moses).map { it.id }.toSet()
            assertEquals(setOf(exo5, num14, deu32, exoWide), ids)
        }
        // The read is exactly 3 statements (ids+votes, rows, author names) regardless of row count.
        assertEquals(3, statements)

        // Without book-wide rows, only chapter-scoped matches remain.
        val exact = QuestionScope.Ranges(StandardStudySet.LIFE_OF_MOSES.set.chapterRanges, includeBookWide = false)
        assertEquals(
            setOf(exo5, num14, deu32),
            questions.list(QuestionStatus.APPROVED, exact).map { it.id }.toSet(),
        )

        // An unscoped list still sees everything, including the gap and off-set books.
        assertEquals(
            setOf(exo5, exo25, num14, deu32, joh3, exoWide),
            questions.list(QuestionStatus.APPROVED).map { it.id }.toSet(),
        )
    }

    @Test
    fun questionListOrdersByVotesAndAppliesLimitInSql() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val questions = PostgresQuestionRepository(db)
        val author = users.create("ranked@tbb.org", "Ranked", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        val voters = (1..2).map { n ->
            users.create("voter$n@tbb.org", "Voter $n", null, adult = true,
                passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        }

        fun submit(prompt: String): String = questions.submit(
            author.id, author.displayName,
            SubmitQuestionRequest(roundType = Round.FACT_FINDER, prompt = prompt, answer = "A", chapter = 1),
            book = Book.ACT,
        ).id.also { questions.setStatus(it, QuestionStatus.APPROVED) }

        val zero = submit("Zero votes?")
        val two = submit("Two votes?")
        val one = submit("One vote?")
        voters.forEach { questions.vote(two, it.id) }
        questions.vote(one, voters.first().id)

        // The limit must apply AFTER vote ordering (i.e. in SQL), or a capped practice test would
        // draw the wrong pool.
        val top2 = questions.list(QuestionStatus.APPROVED, limit = 2)
        assertEquals(listOf(two, one), top2.map { it.id })
        assertEquals(listOf(2, 1), top2.map { it.votes })
        assertEquals(
            listOf(two, one, zero),
            questions.list(QuestionStatus.APPROVED).map { it.id },
        )
    }

    @Test
    fun testerIdsAssignOnceAndReadBack() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val testerIds = PostgresTesterIdRepository(db)

        // Tester ids now live on participants, so they must reference real participations.
        val coach = users.create("tcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Tester Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        val t2027 = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        fun member(name: String) = assertIs<AddMemberResult.Added>(registrations.addMember(
            t2027.id, UpsertRosterEntryRequest(name, birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry.id
        val e1 = member("Ann")
        val e2 = member("Bob")
        val t2028 = assertNotNull(registrations.addTeam(cong.id, "2028", "Team A"))
        val e3 = assertIs<AddMemberResult.Added>(registrations.addMember(
            t2028.id, UpsertRosterEntryRequest("Cy", birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry.id

        testerIds.assign("2027", e1, 1)
        testerIds.assign("2027", e2, 2)
        testerIds.assign("2028", e3, 5) // seasons are independent
        assertEquals(mapOf(e1 to 1, e2 to 2), testerIds.forSeason("2027"))
        assertEquals(mapOf(e3 to 5), testerIds.forSeason("2028"))

        // Assignments are permanent: a re-assign of the same entry is ignored.
        testerIds.assign("2027", e1, 99)
        assertEquals(1, testerIds.forSeason("2027")[e1])
    }

    @Test
    fun scoreCellsUpsertClearAndReleaseToggle() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val scores = PostgresScoreRepository(db)

        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val grader = users.create("grader@tbb.org", "Grady", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.GRADER)))

        // Scores now FK participants, so the graded entries must be real participations.
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Score Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            grader.id,
        )).congregation
        val team = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        fun member(name: String) = assertIs<AddMemberResult.Added>(registrations.addMember(
            team.id, UpsertRosterEntryRequest(name, birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry.id
        val e1 = member("Ann")
        val e2 = member("Bob")

        scores.set(e1, Round.FIND_THE_VERSE, 38, grader.id)
        scores.set(e1, Round.FIND_THE_VERSE, 40, grader.id) // upsert overwrites
        scores.set(e1, Round.POWER, 45, grader.id)
        scores.set(e2, Round.FIND_THE_VERSE, 22, grader.id)
        assertEquals(
            mapOf(Round.FIND_THE_VERSE to 40, Round.POWER to 45),
            scores.forEntries(listOf(e1, e2))[e1],
        )

        scores.set(e1, Round.POWER, null, grader.id) // null clears the cell
        assertEquals(
            mapOf(Round.FIND_THE_VERSE to 40),
            scores.forEntries(listOf(e1))[e1],
        )

        // Per-site release: Bandina releases while White River stays dark.
        assertNull(scores.releases("2027")["bandina"])
        val releasedAt = scores.setReleased("2027", "bandina", grader.id, released = true)
        assertNotNull(releasedAt)
        assertEquals(releasedAt, scores.releases("2027")["bandina"])
        assertNull(scores.releases("2027")["white-river"]) // the other site is independent
        // Re-releasing keeps the original timestamp; retracting clears just that site.
        assertEquals(releasedAt, scores.setReleased("2027", "bandina", grader.id, released = true))
        assertNull(scores.setReleased("2027", "bandina", grader.id, released = false))
        assertNull(scores.releases("2027")["bandina"])
    }

    @Test
    fun updatingACongregationPersistsFieldsAndEnforcesCodeUniqueness() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)

        val coach = users.create("coach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("First Church", "Austin", state = "TX", mailingAddress = "1 Main St", zip = "78701"),
            coach.id,
        )).congregation
        val other = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Second Church", "Dallas", state = "TX", mailingAddress = "2 Elm St", zip = "75001"),
            coach.id,
        )).congregation

        val updated = assertIs<UpdateCongregationResult.Updated>(congregations.update(
            cong.id, UpdateCongregationRequest("First Christian Church", "Round Rock", state = "ok", mailingAddress = "456 Oak Ave", zip = "78664", code = "fc"),
        )).congregation
        assertEquals("First Christian Church", updated.name)
        assertEquals("Round Rock", updated.city)
        assertEquals("456 Oak Ave", updated.mailingAddress)
        assertEquals("78664", updated.zip)
        assertEquals("OK", updated.state, "state is editable and uppercased")
        assertEquals("FC", updated.code, "code is uppercased")
        assertEquals(updated, congregations.findById(cong.id))

        // Name+city and code collisions are reported distinctly; the other congregation is untouched.
        assertIs<UpdateCongregationResult.NameCityTaken>(congregations.update(
            cong.id, UpdateCongregationRequest("Second Church", "Dallas", state = "TX", mailingAddress = "9 St", zip = "75001")))
        congregations.update(other.id, UpdateCongregationRequest("Second Church", "Dallas", state = "TX", mailingAddress = "2 Elm St", zip = "75001", code = "SC"))
        assertIs<UpdateCongregationResult.CodeTaken>(congregations.update(
            cong.id, UpdateCongregationRequest("First Christian Church", "Round Rock", state = "OK", mailingAddress = "456 Oak Ave", zip = "78664", code = "sc")))
        assertEquals("Second Church", congregations.findById(other.id)!!.name)
    }

    @Test
    fun claimLinksARosterEntryToItsOwnerAccount() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("coach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val owner = users.create("owner@tbb.org", "Owner", "2013-05-01", adult = false,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        val other = users.create("other@tbb.org", "Other", "2013-06-01", adult = false,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))

        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Claim Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        val team = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val added = assertIs<AddMemberResult.Added>(
            registrations.addMember(
                team.id,
                UpsertRosterEntryRequest("Kid", birthdate = "2013-05-01", shirtSize = ShirtSize.YL, gender = Gender.FEMALE),
            )
        ).entry

        assertIs<PersonClaimResult.NotFound>(registrations.claimPerson("ZZZZ9999", owner.id))
        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(added.claimCode, owner.id))
        assertIs<PersonClaimResult.AlreadyClaimed>(registrations.claimPerson(added.claimCode, other.id))
        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(added.claimCode, owner.id)) // idempotent re-claim
        assertEquals(setOf(added.id), registrations.entryIdsOwnedBy(owner.id))
        assertTrue(registrations.entryIdsOwnedBy(other.id).isEmpty())
        // Ownership is durable per person: the entry is owned by the claiming account.
        assertTrue(registrations.find(cong.id, "2027")!!.teams.single().members.single().id in registrations.entryIdsOwnedBy(owner.id))
    }

    @Test
    fun siteChoicePersistsOnTheRegistration() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val seasons = PostgresSeasonRepository(db)

        // Site ids now FK season_sites, so the season must have those two sites configured.
        seasons.update(DEFAULT_SEASON.copy(sites = listOf(
            EventSiteDto("bandina", "Bandina"), EventSiteDto("white-river", "White River"),
        )))

        val coach = users.create("scoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Site Church", "Bandera", state = "TX", mailingAddress = "1 Main St", zip = "78003"),
            coach.id,
        )).congregation

        // Pinning the site creates the draft registration, like teams and guests do.
        val pinned = registrations.setSite(cong.id, "2027", "bandina")
        assertEquals("bandina", pinned.siteId)
        assertEquals("bandina", assertNotNull(registrations.find(cong.id, "2027")).siteId)
        // Re-pinning moves it.
        assertEquals("white-river", registrations.setSite(cong.id, "2027", "white-river").siteId)

        // Reset the season back to the site-less default for the other tests sharing this DB.
        seasons.update(DEFAULT_SEASON)
    }

    @Test
    fun guestsRoundTripOnTheRegistration() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("gcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Guest Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        // Adding a guest creates the draft registration, like teams and individuals do. Adult
        // guests carry their volunteer positions and tribe-leader willingness (backlog F2).
        val volunteer = registrations.addGuest(
            cong.id, "2027",
            UpsertGuestRequest(
                " Aunt Vol ", ShirtSize.AM, gender = Gender.FEMALE,
                positions = listOf("Test Grader", "Kitchen Helper"), tribeLeaderWilling = true,
            ),
        )
        assertEquals("Aunt Vol", volunteer.name)
        assertNull(volunteer.birthdate, "no birthdate collected for adult guests")
        assertEquals(listOf("Test Grader", "Kitchen Helper"), volunteer.positions)
        assertTrue(volunteer.tribeLeaderWilling)
        assertEquals(
            volunteer,
            assertNotNull(registrations.find(cong.id, "2027")).guests.single { it.id == volunteer.id },
            "positions and tribe-leader flag survive the read back",
        )
        val child = registrations.addGuest(
            cong.id, "2027", UpsertGuestRequest("Little Sib", ShirtSize.YS, birthdate = "2020-06-15", gender = Gender.MALE))
        val baby = registrations.addGuest(
            cong.id, "2027", UpsertGuestRequest("Baby Sib", null, birthdate = "2025-06-15", gender = Gender.FEMALE))
        assertNull(baby.shirtSize, "under-3 guests carry no shirt")
        assertEquals(cong.id, registrations.congregationIdForGuest(volunteer.id))
        assertNull(registrations.congregationIdForGuest("nope"))

        val reg = assertNotNull(registrations.find(cong.id, "2027"))
        assertEquals(listOf(volunteer, baby, child), reg.guests, "name-sorted")

        val contact = ContactInfoDto(
            address = "1 Main St", city = "Waco", state = "TX", zip = "76701",
            phone = "555-0100", email = "sib@fam.org", preference = ContactPreference.TEXT,
        )
        val edited = assertNotNull(
            registrations.updateGuest(
                child.id,
                UpsertGuestRequest("Bigger Sib", ShirtSize.YM, birthdate = null, gender = Gender.MALE, contact = contact)))
        assertEquals("Bigger Sib", edited.name)
        assertEquals(ShirtSize.YM, edited.shirtSize)
        assertNull(edited.birthdate)
        assertEquals(Gender.MALE, edited.gender)
        assertEquals(contact, edited.contact)
        assertNull(registrations.updateGuest("nope", UpsertGuestRequest("X", ShirtSize.AM, gender = Gender.MALE)))

        assertTrue(registrations.deleteGuest(volunteer.id))
        assertTrue(!registrations.deleteGuest(volunteer.id))
        assertEquals(listOf(baby, edited), assertNotNull(registrations.find(cong.id, "2027")).guests)

        // Any adult can lead a tribe — the flag round-trips on individual (adult) contestants too.
        val individual = registrations.addIndividual(
            cong.id, "2027", UpsertIndividualRequest("Adult Ace", ShirtSize.AL, Gender.MALE, tribeLeaderWilling = true))
        assertTrue(
            assertNotNull(registrations.find(cong.id, "2027"))
                .individuals.single { it.id == individual.id }.tribeLeaderWilling,
        )
    }

    @Test
    fun durableContestantsLinkAndReuseAcrossSeasons() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("dcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Durable Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        fun add(teamId: String, name: String) = assertIs<AddMemberResult.Added>(
            registrations.addMember(
                teamId,
                UpsertRosterEntryRequest(name, birthdate = "2013-05-01", shirtSize = ShirtSize.YL, gender = Gender.FEMALE),
            )
        ).entry

        val t2027 = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val m2027 = add(t2027.id, "Timothy")
        val contestantId = assertNotNull(registrations.contestantIdForMember(m2027.id))

        // Same person next season (case/space-insensitively) → the same durable contestant.
        val t2028 = assertNotNull(registrations.addTeam(cong.id, "2028", "Team A"))
        val m2028 = add(t2028.id, "  timothy ")
        assertEquals(contestantId, registrations.contestantIdForMember(m2028.id))

        // A different person → a distinct contestant.
        val silas = add(t2028.id, "Silas")
        assertTrue(contestantId != registrations.contestantIdForMember(silas.id))

        // The contestant survives while the 2027 enrollment remains, then is pruned once all are gone.
        assertTrue(registrations.deleteMember(m2028.id))
        assertEquals(contestantId, registrations.contestantIdForMember(add(t2028.id, "Timothy").id))
    }

    @Test
    fun comboTeamAssignmentCrossesCongregationsWithinASeason() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("combo@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val home = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Home Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        val host = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Host Church", "Waco", state = "TX", mailingAddress = "2 Main St", zip = "76701"),
            coach.id,
        )).congregation

        val homeTeam = assertNotNull(registrations.addTeam(home.id, "2027", "Home Team"))
        val member = assertIs<AddMemberResult.Added>(registrations.addMember(
            homeTeam.id,
            UpsertRosterEntryRequest("Betsy", birthdate = "2013-05-01", shirtSize = ShirtSize.YL, gender = Gender.FEMALE),
        )).entry
        val hostTeam = assertNotNull(registrations.addTeam(host.id, "2027", "Host Team"))

        // A different season's team is off-limits; the same-season foreign team makes a combo team.
        val lastYear = assertNotNull(registrations.addTeam(host.id, "2026", "Old Team"))
        assertIs<net.markdrew.biblebowl.server.data.AssignResult.TeamNotFound>(
            registrations.assignMemberToTeam(member.id, lastYear.id))
        assertIs<net.markdrew.biblebowl.server.data.AssignResult.Assigned>(
            registrations.assignMemberToTeam(member.id, hostTeam.id))

        // Host view: a visiting member labeled with her own congregation.
        val visiting = assertNotNull(registrations.find(host.id, "2027")).teams.single().members.single()
        assertEquals("Betsy", visiting.name)
        assertEquals(home.id, visiting.participation.congregationId)
        assertEquals("Home Church", visiting.participation.congregationName)

        // Home view: still on the books here, listed among the away members.
        val homeReg = assertNotNull(registrations.find(home.id, "2027"))
        val away = homeReg.awayMembers.single()
        assertEquals("Betsy" to "Host Team", away.entry.name to away.teamName)
        assertEquals("Host Church", away.congregationName)
        assertTrue(homeReg.teams.single().members.isEmpty())
        assertTrue(homeReg.unassigned.isEmpty())

        // Unassigning pulls her back into the home pool.
        assertIs<net.markdrew.biblebowl.server.data.AssignResult.Assigned>(
            registrations.assignMemberToTeam(member.id, null))
        assertEquals(listOf("Betsy"), assertNotNull(registrations.find(home.id, "2027")).unassigned.map { it.name })
    }

    @Test
    fun returningContestantsAndEnrollAcrossSeasons() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("rcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Return Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        // A 2026 enrollment → a returning candidate for 2027.
        val old = assertNotNull(registrations.addTeam(cong.id, "2026", "Old Team"))
        registrations.addMember(
            old.id, UpsertRosterEntryRequest("Timothy", birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )
        val candidates = registrations.returningContestants(cong.id, "2027")
        assertEquals(listOf("Timothy"), candidates.map { it.name })
        assertEquals("2026", candidates.single().lastSeasonYear)
        assertEquals(ShirtSize.YM, candidates.single().lastShirtSize)
        val contestantId = candidates.single().contestantId

        // Enrolling into 2027 creates that season's entry from the durable contestant and clears the candidate.
        val team2027 = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        assertIs<EnrollResult.Enrolled>(registrations.enrollContestant(cong.id, "2027", contestantId, ShirtSize.YL, team2027.id))
        val member = registrations.find(cong.id, "2027")!!.teams.single().members.single()
        assertEquals("Timothy" to ShirtSize.YL, member.name to member.shirtSize)
        assertEquals(contestantId, registrations.contestantIdForMember(member.id))
        assertTrue(registrations.returningContestants(cong.id, "2027").isEmpty())
        assertIs<EnrollResult.AlreadyEnrolled>(registrations.enrollContestant(cong.id, "2027", contestantId, ShirtSize.YL, null))
    }

    @Test
    fun returningAdultsEnrollAsIndividuals() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("aracoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Adult Return Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        registrations.addIndividual(cong.id, "2027", UpsertIndividualRequest("Pat Adult", ShirtSize.AL, Gender.FEMALE))
        val candidates = registrations.returningContestants(cong.id, "2028")
        assertEquals(listOf("Pat Adult"), candidates.map { it.name })
        assertNull(candidates.single().birthdate, "adults have no birthdate")
        assertEquals("2027", candidates.single().lastSeasonYear)

        // Enrolling a returning adult creates a 2028 individual (not a team member) and clears the candidate.
        assertIs<EnrollResult.Enrolled>(
            registrations.enrollContestant(cong.id, "2028", candidates.single().contestantId, ShirtSize.AM, null),
        )
        assertEquals(listOf("Pat Adult"), registrations.find(cong.id, "2028")!!.individuals.map { it.name })
        assertTrue(registrations.returningContestants(cong.id, "2028").isEmpty())
    }

    /**
     * The registration read paths must run a FIXED number of SQL statements — not one-per-team,
     * one-per-member, or one-per-candidate. These reads run on every roster mutation (each response
     * rebuilds the registration + candidate list), so an N+1 here is what made adding/removing a
     * returning contestant take seconds against a remote Postgres.
     */
    @Test
    fun registrationReadsUseAFixedQueryCountRegardlessOfRosterSize() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("qcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Query Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        // A large prior season (12 contestants) → 12 returning candidates for 2027 …
        repeat(3) { t ->
            val team = assertNotNull(registrations.addTeam(cong.id, "2026", "Old Team $t"))
            repeat(4) { m ->
                registrations.addMember(team.id, UpsertRosterEntryRequest(
                    "Kid $t-$m", birthdate = "2013-05-0${m + 1}", shirtSize = ShirtSize.YM, gender = Gender.MALE,
                ))
            }
        }
        // … plus a current season with teams, members, an individual, and a guest.
        repeat(2) { t ->
            val team = assertNotNull(registrations.addTeam(cong.id, "2027", "Team $t"))
            repeat(3) { m ->
                registrations.addMember(team.id, UpsertRosterEntryRequest(
                    "New $t-$m", birthdate = "2014-05-0${m + 1}", shirtSize = ShirtSize.YM, gender = Gender.FEMALE,
                ))
            }
        }
        registrations.addIndividual(cong.id, "2027", UpsertIndividualRequest("Pat Adult", ShirtSize.AL, Gender.FEMALE))
        registrations.addGuest(cong.id, "2027", UpsertGuestRequest("Aunt Vol", ShirtSize.AM, birthdate = null, gender = Gender.FEMALE))

        val findCount = QueryCountInterceptor.measure { registrations.find(cong.id, "2027") }
        val candidateCount = QueryCountInterceptor.measure { registrations.returningContestants(cong.id, "2027") }
        // Fixed bounds: find() is ~7 statements (one combined members/unassigned/away query),
        // returningContestants() ~6 — anything that scales with the 12 candidates / 8 roster
        // entries above blows well past these. Every statement is a round trip to a possibly
        // remote database, so keep these tight.
        assertTrue(findCount in 1..9, "find() ran $findCount statements — did a per-row query creep back in?")
        assertTrue(candidateCount in 1..8,
            "returningContestants() ran $candidateCount statements — did a per-candidate query creep back in?")
    }

    @Test
    fun claimingPersistsAcrossSeasons() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("pcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val parent = users.create("pparent@tbb.org", "Parent", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Persist Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        val t2027 = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val m2027 = assertIs<AddMemberResult.Added>(registrations.addMember(
            t2027.id, UpsertRosterEntryRequest("Timothy", birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry
        val contestantId = registrations.contestantIdForMember(m2027.id)!!

        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(m2027.claimCode, parent.id))
        assertEquals(setOf(m2027.id), registrations.entryIdsOwnedBy(parent.id))

        // Enrolling him next season carries the claim forward — no re-claim needed.
        val t2028 = assertNotNull(registrations.addTeam(cong.id, "2028", "Team A"))
        assertIs<EnrollResult.Enrolled>(registrations.enrollContestant(cong.id, "2028", contestantId, ShirtSize.YL, t2028.id))
        val m2028 = registrations.find(cong.id, "2028")!!.teams.single().members.single()
        assertTrue(m2028.id in registrations.entryIdsOwnedBy(parent.id), "the new season's entry inherits the durable owner")
        assertEquals(setOf(m2027.id, m2028.id), registrations.entryIdsOwnedBy(parent.id))
    }

    @Test
    fun claimingAnAdultPersistsAcrossSeasons() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("acoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val pat = users.create("apat@tbb.org", "Pat", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Adult Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        val a2027 = registrations.addIndividual(cong.id, "2027", UpsertIndividualRequest("Pat Adult", ShirtSize.AL, Gender.FEMALE))
        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(a2027.claimCode, pat.id))
        assertEquals(setOf(a2027.id), registrations.entryIdsOwnedBy(pat.id))

        // The same adult re-added next season inherits the durable owner (claim persists).
        val a2028 = registrations.addIndividual(cong.id, "2028", UpsertIndividualRequest("Pat Adult", ShirtSize.AL, Gender.FEMALE))
        assertTrue(a2028.id in registrations.entryIdsOwnedBy(pat.id), "the new season's adult entry inherits the durable owner")
        assertEquals(setOf(a2027.id, a2028.id), registrations.entryIdsOwnedBy(pat.id))
    }

    @Test
    fun housingCabinsAssignmentsAndDutiesRoundTrip() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val housing = PostgresHousingRepository(db)

        val coach = users.create("hcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Housing Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        // Cabins: add, duplicate-name rejection (same season + site), rename, and season scoping.
        val cabin = assertIs<CabinResult.Ok>(housing.addCabin("2027", UpsertCabinRequest("Bluebonnet", capacity = 12))).cabin
        assertIs<CabinResult.NameTaken>(housing.addCabin("2027", UpsertCabinRequest("bluebonnet")))
        assertIs<CabinResult.Ok>(housing.addCabin("2028", UpsertCabinRequest("Bluebonnet"))) // other season is fine
        val renamed = assertIs<CabinResult.Ok>(housing.updateCabin(cabin.id, UpsertCabinRequest("Bluebonnet Lodge", capacity = 10))).cabin
        assertEquals(10, renamed.capacity)
        assertEquals(listOf("Bluebonnet Lodge"), housing.listCabins("2027").map { it.name })

        // Assignments: a congregation × gender group and an ad-hoc label row, ordered by creation.
        val group = assertNotNull(housing.addAssignment(cabin.id, AddCabinAssignmentRequest(congregationId = cong.id, gender = Gender.MALE)))
        assertNotNull(housing.addAssignment(cabin.id, AddCabinAssignmentRequest(label = "Smith family — RV 3")))
        val rows = housing.listCabins("2027").single().assignments
        assertEquals(listOf(cong.id, null), rows.map { it.congregationId })
        assertEquals(listOf(Gender.MALE, null), rows.map { it.gender })
        assertTrue(housing.deleteAssignment(group.id))

        // Deleting the cabin cascades its remaining assignment rows.
        assertTrue(housing.deleteCabin(cabin.id))
        assertTrue(housing.listCabins("2027").isEmpty())

        // Check-out duty: upsert replaces, blank clears, seasons are independent.
        housing.setDuty("2027", cong.id, "Jane Smith")
        housing.setDuty("2027", cong.id, "John Doe")
        assertEquals(listOf("John Doe"), housing.listDuties("2027").map { it.adultName })
        assertTrue(housing.listDuties("2028").isEmpty())
        housing.setDuty("2027", cong.id, "  ")
        assertTrue(housing.listDuties("2027").isEmpty())
    }

    @Test
    fun workbookSeedRoundTripsGradesAndPendingCoaches() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val admin = users.create("seedadmin@tbb.org", "Admin", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.ADMIN)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Seed Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            admin.id,
        )).congregation

        // Seed a grade-only youth twice — one contestant, one enrollment, grade 4 => class of 2034.
        val team = registrations.addTeam(cong.id, "2026", "Torch Bearers")!!
        val seeded = registrations.seedMember(cong.id, "2026", team.id,
            SeedMemberDto("Grace Grade", Gender.FEMALE, ShirtSize.YM, grade = 4, inexperienced = true))
        assertNotNull(seeded)
        registrations.seedMember(cong.id, "2026", team.id,
            SeedMemberDto("Grace Grade", Gender.FEMALE, ShirtSize.YL, grade = 4, inexperienced = true))
        val reg2026 = registrations.find(cong.id, "2026")!!
        assertEquals(listOf("Grace Grade"), reg2026.teams.single().members.map { it.name })
        assertEquals(ShirtSize.YL, reg2026.teams.single().members.single().shirtSize) // re-run updated in place

        // She's a 2027 returning candidate carrying the graduation year, not a birthdate…
        val candidate = registrations.returningContestants(cong.id, "2027").single { it.name == "Grace Grade" }
        assertNull(candidate.birthdate)
        assertEquals(2034, candidate.graduationYear)
        assertEquals("2026", candidate.firstSeasonYear)

        // …enrolling without a birthdate is refused, with one it lands and sticks.
        assertIs<EnrollResult.BirthdateRequired>(
            registrations.enrollContestant(cong.id, "2027", candidate.contestantId, ShirtSize.YM, null))
        assertIs<EnrollResult.Enrolled>(
            registrations.enrollContestant(cong.id, "2027", candidate.contestantId, ShirtSize.YM, null, "2015-05-01"))
        assertEquals("2015-05-01",
            registrations.find(cong.id, "2027")!!.unassigned.single { it.name == "Grace Grade" }.birthdate)

        // Pending coach grants are people/participants-backed now: add is idempotent (one isCoach
        // participation), pendingCoachGrants lists the unlinked email, consume yields the congs.
        users.addPendingCoachGrant("Coach@Seed.org", cong.id, "2026")
        users.addPendingCoachGrant("coach@seed.org", cong.id, "2026")
        assertEquals(mapOf("coach@seed.org" to listOf(cong.id)), users.pendingCoachGrants())
        assertEquals(listOf(cong.id), users.consumePendingCoachGrants("COACH@seed.org"))
        assertTrue(users.consumePendingCoachGrants("nobody@seed.org").isEmpty())

        // Once an account with that email signs up, the person links and it's no longer pending.
        users.create("coach@seed.org", "Seed Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        assertTrue(users.pendingCoachGrants().isEmpty(), "linked coach no longer pending")
    }

    @Test
    fun claimPersonAndManagedPeopleRoundTrip() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)

        val coach = users.create("pcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("People Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        val team = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val child = assertIs<AddMemberResult.Added>(registrations.addMember(
            team.id, UpsertRosterEntryRequest("Kid", birthdate = "2013-05-01", shirtSize = ShirtSize.YL, gender = Gender.FEMALE),
        )).entry
        // An adult volunteer person carries an email — the field that drives a SELF claim.
        registrations.addGuest(cong.id, "2027", UpsertGuestRequest(
            "Val Volunteer", ShirtSize.AM, gender = Gender.FEMALE,
            contact = ContactInfoDto(email = "val@x.org"),
        ))

        val parent = users.create("pparent@tbb.org", "Parent", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))

        // Claiming the youth is MANAGED-shaped (not an adult, no email → route would not self-claim).
        val childClaim = assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(child.claimCode, parent.id)).person
        assertEquals("Kid", childClaim.name)
        assertTrue(!childClaim.isAdult)

        // The volunteer person is adult + carries the matching email → the route self-claims them.
        val valCode = transaction(db) {
            PeopleTable.selectAll().where { PeopleTable.name eq "Val Volunteer" }.single()[PeopleTable.claimCode]
        }
        val valClaim = assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(valCode, parent.id)).person
        assertTrue(valClaim.isAdult)
        assertEquals("val@x.org", valClaim.email)

        // Re-claiming by the same account is idempotent; a different account is refused.
        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(child.claimCode, parent.id))
        val other = users.create("pother@tbb.org", "Other", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        assertIs<PersonClaimResult.AlreadyClaimed>(registrations.claimPerson(child.claimCode, other.id))
        assertIs<PersonClaimResult.NotFound>(registrations.claimPerson("ZZZZ9999", parent.id))

        // peopleManagedBy lists the account's own person (created at signup) plus both claimed
        // people; the child carries her team.
        val managed = registrations.peopleManagedBy(parent.id)
        assertEquals(setOf("Parent", "Kid", "Val Volunteer"), managed.map { it.person.name }.toSet())
        val kid = managed.single { it.person.name == "Kid" }
        assertEquals(listOf("2027"), kid.participations.map { it.seasonYear })
        assertEquals("Team A", kid.participations.single().teamName)
        assertTrue(kid.participations.single().isContestant)

        // linkPerson records the self identity, and it reads back on the user record.
        users.linkPerson(parent.id, valClaim.id)
        assertEquals(valClaim.id, users.findById(parent.id)?.personId)
    }

    @Test
    fun deletingAnAccountScrubsItAndReleasesItsPeople() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val questions = PostgresQuestionRepository(db)

        val coach = users.create("dcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Delete Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        val team = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val child = assertIs<AddMemberResult.Added>(registrations.addMember(
            team.id, UpsertRosterEntryRequest("Kid", birthdate = "2013-05-01", shirtSize = ShirtSize.YL, gender = Gender.FEMALE),
        )).entry
        registrations.addGuest(cong.id, "2027", UpsertGuestRequest(
            "Val Volunteer", ShirtSize.AM, gender = Gender.FEMALE,
            contact = ContactInfoDto(email = "val@x.org", phone = "555-0100"),
        ))
        fun person(name: String) = transaction(db) {
            PeopleTable.selectAll().where { PeopleTable.name eq name }.singleOrNull()
        }

        // The account: manages a rostered child, IS a rostered volunteer, and still has the
        // unregistered person its signup created.
        val parent = users.create("dparent@tbb.org", "Parent", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        assertIs<PersonClaimResult.Claimed>(registrations.claimPerson(child.claimCode, parent.id))
        val valId = assertNotNull(person("Val Volunteer"))[PeopleTable.id]
        assertIs<PersonClaimResult.Claimed>(
            registrations.claimPerson(assertNotNull(person("Val Volunteer"))[PeopleTable.claimCode], parent.id),
        )
        val signupPersonId = assertNotNull(users.findById(parent.id)?.personId)
        users.linkPerson(parent.id, valId)
        val question = questions.submit(
            parent.id, "Parent",
            SubmitQuestionRequest(
                roundType = Round.FIND_THE_VERSE, prompt = "\"Repent and be baptized\"", answer = "Acts 2:38",
                references = listOf("ACT2:38"), chapter = 2,
            ),
            Book.ACT,
        )

        registrations.releaseAccount(parent.id)
        assertTrue(users.deleteAccount(parent.id))

        // The account no longer resolves anywhere, and deleting it twice is a no-op.
        assertNull(users.findById(parent.id))
        assertNull(users.findByEmail("dparent@tbb.org"))
        assertTrue(users.search("dparent").isEmpty() && users.search("Deleted").isEmpty())
        assertTrue(!users.deleteAccount(parent.id))
        val tombstone = transaction(db) { UsersTable.selectAll().where { UsersTable.id eq parent.id }.single() }
        assertNotNull(tombstone[UsersTable.deletedAtEpochMs])
        assertNull(tombstone[UsersTable.personId])
        assertEquals("", tombstone[UsersTable.passwordHash])
        assertTrue(transaction(db) { RoleGrantsTable.selectAll().where { RoleGrantsTable.userId eq parent.id }.none() })

        // The never-registered signup person is gone; rostered people stay as event records,
        // unmanaged — and the one who WAS the account loses the account's contact details.
        assertTrue(transaction(db) { PeopleTable.selectAll().where { PeopleTable.id eq signupPersonId }.none() })
        assertNull(assertNotNull(person("Kid"))[PeopleTable.managedByUserId])
        val volunteer = assertNotNull(person("Val Volunteer"))
        assertNull(volunteer[PeopleTable.managedByUserId])
        assertNull(volunteer[PeopleTable.email])
        assertEquals("", volunteer[PeopleTable.contactPhone])
        assertTrue(registrations.peopleManagedBy(parent.id).isEmpty())

        // Their question survives under an anonymous author, and the email can sign up afresh.
        assertEquals(DELETED_USER_NAME, questions.list(null).single { it.id == question.id }.authorName)
        val again = users.create("dparent@tbb.org", "Parent Again", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.CONTESTANT)))
        assertTrue(again.id != parent.id)
    }

    @Test
    fun mergePeopleFoldsDuplicatesAndRefusesSeasonOverlap() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val scores = PostgresScoreRepository(db)
        val testerIds = PostgresTesterIdRepository(db)

        val coach = users.create("mcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Merge Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation

        // Two rows the global dedupe treated as different people (different spelling), in
        // different seasons: "Sam" (2026) and "Samuel" (2027, with a score + tester id).
        val t26 = assertNotNull(registrations.addTeam(cong.id, "2026", "Team A"))
        val sam = assertIs<AddMemberResult.Added>(registrations.addMember(
            t26.id, UpsertRosterEntryRequest("Sam", birthdate = "2013-05-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry
        val keepId = assertNotNull(registrations.contestantIdForMember(sam.id))
        val t27 = assertNotNull(registrations.addTeam(cong.id, "2027", "Team A"))
        val samuel = assertIs<AddMemberResult.Added>(registrations.addMember(
            t27.id, UpsertRosterEntryRequest("Samuel", birthdate = "2013-05-02", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry
        val mergeId = assertNotNull(registrations.contestantIdForMember(samuel.id))
        assertTrue(keepId != mergeId)
        scores.set(samuel.id, Round.FIND_THE_VERSE, 33, coach.id)
        testerIds.assign("2027", samuel.id, 7)

        // Merge Samuel into Sam: no season overlap, so it folds. The 2027 participation (and its
        // score + tester id, which FK the participant) follow the survivor.
        val merged = assertIs<MergeResult.Merged>(registrations.mergePeople(keepId, mergeId))
        assertEquals(setOf("2026", "2027"), merged.person.participations.map { it.seasonYear }.toSet())
        assertEquals(keepId, registrations.contestantIdForMember(samuel.id))
        assertEquals(mapOf(Round.FIND_THE_VERSE to 33), scores.forEntries(listOf(samuel.id))[samuel.id])
        assertEquals(7, testerIds.forSeason("2027")[samuel.id])
        assertNull(registrations.personWithParticipations(mergeId), "loser is deleted")

        // A same-season overlap is refused (they'd double-participate that season).
        val other26 = assertIs<AddMemberResult.Added>(registrations.addMember(
            t26.id, UpsertRosterEntryRequest("Dan", birthdate = "2013-06-01", shirtSize = ShirtSize.YM, gender = Gender.MALE),
        )).entry
        val danId = assertNotNull(registrations.contestantIdForMember(other26.id))
        val conflict = assertIs<MergeResult.SeasonConflict>(registrations.mergePeople(keepId, danId))
        assertEquals(listOf("2026"), conflict.seasons)
        assertIs<MergeResult.NotFound>(registrations.mergePeople(keepId, keepId))
        assertIs<MergeResult.NotFound>(registrations.mergePeople(keepId, "nope"))
    }

    @Test
    fun tribesAndLeadersRoundTrip() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val congregations = PostgresCongregationRepository(db)
        val registrations = PostgresRegistrationRepository(db)
        val tribes = PostgresTribeRepository(db)

        // Leaders must be registered attendees now, so set up two 2027 adult participations.
        val coach = users.create("tlcoach@tbb.org", "Coach", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.COACH)))
        val cong = assertIs<CreateCongregationResult.Created>(congregations.create(
            CreateCongregationRequest("Tribe Church", "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"),
            coach.id,
        )).congregation
        registrations.addGuest(cong.id, "2027", UpsertGuestRequest("Kisha Dearlove", ShirtSize.AM, gender = Gender.FEMALE))
        registrations.addGuest(cong.id, "2027", UpsertGuestRequest("Taylor Jones", ShirtSize.AM, gender = Gender.FEMALE))

        // Tribes: add, duplicate-name rejection (same season + site), rename, and season scoping.
        val red = assertIs<TribeResult.Ok>(tribes.addTribe("2027", UpsertTribeRequest("Red"))).tribe
        assertIs<TribeResult.NameTaken>(tribes.addTribe("2027", UpsertTribeRequest("red")))
        assertIs<TribeResult.Ok>(tribes.addTribe("2028", UpsertTribeRequest("Red"))) // other season is fine
        assertIs<TribeResult.Ok>(tribes.updateTribe(red.id, UpsertTribeRequest("Red and Yellow Swirl")))
        assertEquals(listOf("Red and Yellow Swirl"), tribes.listTribes("2027").map { it.name })

        // An unregistered name can't lead; registered attendees keep assignment order.
        assertIs<AddLeaderResult.LeaderNotRegistered>(tribes.addLeader(red.id, "Nobody Here"))
        val kisha = assertIs<AddLeaderResult.Added>(tribes.addLeader(red.id, "Kisha Dearlove")).leader
        assertIs<AddLeaderResult.Added>(tribes.addLeader(red.id, "Taylor Jones"))
        assertEquals(
            listOf("Kisha Dearlove", "Taylor Jones"),
            tribes.listTribes("2027").single().leaders.map { it.name },
        )
        assertTrue(tribes.deleteLeader(kisha.id))
        assertEquals(listOf("Taylor Jones"), tribes.listTribes("2027").single().leaders.map { it.name })
        assertTrue(tribes.deleteTribe(red.id))
        assertTrue(tribes.listTribes("2027").isEmpty())
    }

    @Test
    fun studyMaterialsRoundTripWithSingleStatementListing() {
        if (!available) { println("Postgres not reachable — skipping"); return }
        val users = PostgresUserRepository(db)
        val materials = PostgresStudyMaterialRepository(db)
        val admin = users.create("materials@tbb.org", "Admin", null, adult = true,
            passwordHash = Passwords.hash("password123"), roles = listOf(RoleGrant(Role.ADMIN)))
        fun upsert(title: String, type: StudyMaterialType, url: String? = null) = UpsertStudyMaterialRequest(
            studySet = "acts", section = StudySection.PRACTICE_TESTS, type = type, title = title, url = url,
        )

        val link = materials.createLink(upsert("Quizlet", StudyMaterialType.LINK, "https://quizlet.com/x"), admin.id)
        val bytes = ByteArray(2048) { (it % 251).toByte() }
        val doc = materials.createDocument(
            upsert("2026 Round 1", StudyMaterialType.DOCUMENT),
            StudyMaterialFile("round-1.pdf", "application/pdf", bytes),
            admin.id,
        )

        // Creates append in order, and the listing is ONE statement that never reads the bytes
        // (fileSize comes from octet_length in the same select).
        var listed: List<net.markdrew.biblebowl.api.StudyMaterialDto> = emptyList()
        val statements = QueryCountInterceptor.measure { listed = materials.list("acts") }
        assertEquals(1, statements)
        assertEquals(listOf(link.id, doc.id), listed.map { it.id })
        assertEquals(bytes.size.toLong(), listed.last().fileSize)

        // The stored file round-trips byte-exact; LINK rows have no file.
        val file = assertNotNull(materials.file(doc.id))
        assertEquals("round-1.pdf", file.fileName)
        assertEquals("application/pdf", file.contentType)
        assertTrue(bytes.contentEquals(file.bytes))
        assertNull(materials.file(link.id))

        // Manual reorder rewrites positions; unknown ids are refused whole.
        assertTrue(materials.reorder(listOf(doc.id, link.id)))
        assertEquals(listOf(doc.id, link.id), materials.list("acts").map { it.id })
        assertTrue(!materials.reorder(listOf(doc.id, "nope")))

        // Metadata edits stick (section move shows up under the new section filter).
        val updated = assertNotNull(materials.update(
            link.id,
            UpsertStudyMaterialRequest("acts", StudySection.GENERAL, StudyMaterialType.LINK,
                "Quizlet (moved)", url = "https://quizlet.com/y"),
        ))
        assertEquals(StudySection.GENERAL, updated.section)
        assertEquals(listOf(link.id), materials.list("acts", StudySection.GENERAL).map { it.id })

        assertTrue(materials.delete(doc.id))
        assertEquals(listOf(link.id), materials.list("acts").map { it.id })
    }
}
