package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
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
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.ClaimPersonRequest
import net.markdrew.biblebowl.api.CreateCongregationRequest
import net.markdrew.biblebowl.api.DeleteAccountRequest
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.Gender
import net.markdrew.biblebowl.api.MergePeopleRequest
import net.markdrew.biblebowl.api.ParticipantDto
import net.markdrew.biblebowl.api.PracticeAccess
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
import net.markdrew.biblebowl.server.data.InMemoryPracticePins
import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import net.markdrew.biblebowl.server.data.InMemoryRegistrationRepository
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.data.InMemoryUserRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.security.Passwords
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "password123"
private const val PIN = "4821"

/** Who is practicing: the account's people, the switching PIN, and a child's own device token. */
class PracticePeopleRoutesTest {

    private class World(access: PracticeAccess) {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val season = DEFAULT_SEASON.copy(
            registrationOpensOn = "2000-01-01", registrationClosesOn = "2999-12-31", registrationEnabled = true,
            practiceAccess = access,
        )
        val users = InMemoryUserRepository()
        val seasons = InMemorySeasonRepository(season)
        val congregations = InMemoryCongregationRepository()
        val practice = InMemoryPracticeRepository()
        val pins = InMemoryPracticePins()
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
        fun roster(name: String, birthdate: String, year: Int = season.eventYear): ParticipantDto {
            val coach = account("coach-$name-$year@tbb.org", "Coach", Role.COACH)
            val request = CreateCongregationRequest("Church of $name $year", "Waco", "TX", mailingAddress = "1 Main St", zip = "76701")
            val congregation = (congregations.create(request, coach.id) as CreateCongregationResult.Created).congregation
            val team = assertNotNull(people.addTeam(congregation.id, year.toString(), "Team A"))
            val entry = UpsertRosterEntryRequest(name, birthdate = birthdate, shirtSize = ShirtSize.YL, gender = Gender.MALE)
            return (people.addMember(team.id, entry) as AddMemberResult.Added).entry
        }

        fun practiced(personId: String) = practice.setStudiedThrough(personId, "acts", ChapterRef(Book.ACT, 9))
        fun studied(personId: String) = practice.studiedThrough(personId, "acts")
    }

    private fun world(access: PracticeAccess = PracticeAccess.ON, test: suspend World.() -> Unit) = testApplication {
        val world = World(access)
        application {
            module(
                world.users, jwt = world.jwt, seasons = world.seasons, congregations = world.congregations,
                practice = world.practice, pins = world.pins, registrations = world.people,
            )
        }
        world.http = createClient {
            install(ContentNegotiation) { json(world.json) }
            defaultRequest { contentType(ContentType.Application.Json) }
        }
        world.test()
    }

    // --- who may open practice -----------------------------------------------------

    @Test
    fun practiceIsOnlyForAdministratorsWhileItIsOff() = world(PracticeAccess.OFF) {
        val ordinary = token(account("a@tbb.org"))
        assertEquals(HttpStatusCode.Forbidden to "feature_disabled", send(HttpMethod.Get, "/practice/people", ordinary).refused())
        assertEquals(1, list(token(account("admin@tbb.org", role = Role.ADMIN))).people.size)
    }

    @Test
    fun anyAccountMayOpenItByLinkOrWhenOn() {
        for (access in listOf(PracticeAccess.BY_LINK, PracticeAccess.ON)) {
            world(access) { assertEquals(1, list(token(account("a@tbb.org"))).people.size) }
        }
    }

    @Test
    fun turningPracticeOffStopsADeviceToo() = world {
        val family = family()
        seasons.update(season.copy(practiceAccess = PracticeAccess.OFF))
        assertEquals(
            HttpStatusCode.Forbidden to "feature_disabled",
            switchPeople(family.childToken, SwitchRequest(pin = PIN)).refused(),
        )
    }

    @Test
    fun nobodyPracticesWithoutSigningIn() = world {
        assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/practice/people", null).status)
        assertEquals(HttpStatusCode.Unauthorized, switch("nonsense", SwitchRequest(pin = PIN, personId = "x")).status)
    }

    // --- the account's people --------------------------------------------------------

    @Test
    fun anAdultWhoAddedNobodySeesThemselvesOnce() = world {
        val token = token(account("a@tbb.org", "Alex Adult"))
        val me = list(token).people.single()
        assertEquals("Alex Adult" to "Alex", me.name to me.firstName)
        assertEquals(Division.ADULT, me.division)
        assertTrue(me.isSelf)
        assertEquals(me, list(token).people.single(), "the same person each time")
    }

    @Test
    fun aTeenPracticesAsThemselvesButAddsNobody() = world {
        val token = token(account("teen@tbb.org", "Terry Teen", adult = false))
        assertTrue(list(token).people.single().isSelf)
        assertNotEquals(Division.ADULT, list(token).people.single().division)
        assertEquals(HttpStatusCode.Forbidden to "adults_only", tryAdd(token, "Sam", "2015-05-01").refused())
    }

    @Test
    fun themselvesFirstThenTheirChildrenByName() = world {
        val token = token(account("a@tbb.org", "Zoe Adult"))
        add(token, "Ben Adult")
        add(token, "Amy Adult")
        assertEquals(listOf("Zoe", "Amy", "Ben"), list(token).people.map { it.firstName })
        assertEquals(listOf(true, false, false), list(token).people.map { it.isSelf })
    }

    @Test
    fun addingTheSameChildAgainReturnsTheFirst() = world {
        val token = token(account("a@tbb.org"))
        val sam = add(token, "  Sam   Adult ")
        assertEquals("Sam Adult", sam.name)
        assertEquals(sam.id, add(token, "sam adult").id)
        assertNotEquals(sam.id, add(token, "Sam Adult", "2016-05-01").id, "a different birthday is someone else")
        assertNotEquals(sam.id, add(token(account("b@tbb.org")), "Sam Adult").id, "another family's child")
    }

    @Test
    fun aChildNeedsANameAndARealBirthday() = world {
        val token = token(account("a@tbb.org"))
        val tomorrow = LocalDate.now(TBB_ZONE).plusDays(1).toString()
        assertEquals(HttpStatusCode.BadRequest to "invalid_name", tryAdd(token, "   ", "2015-05-01").refused())
        assertEquals(HttpStatusCode.BadRequest to "invalid_name", tryAdd(token, "x".repeat(121), "2015-05-01").refused())
        for (birthday in listOf("", "2015-02-30", "1899-12-31", tomorrow, "5/1/2015")) {
            assertEquals(HttpStatusCode.BadRequest to "invalid_birthdate", tryAdd(token, "Sam", birthday).refused(), birthday)
        }
        add(token, "x".repeat(120))
        assertNull(add(token, "Little One", LocalDate.now(TBB_ZONE).minusYears(5).toString()).division, "too young for a division")
    }

    // --- a child's device -------------------------------------------------------------

    @Test
    fun aDeviceNeedsAPinFirst() = world {
        val token = token(account("a@tbb.org"))
        val child = add(token, "Sam")
        assertEquals(false, list(token).hasPin)
        assertEquals(HttpStatusCode.Conflict to "pin_needed", device(token, child.id).refused())
        for (bad in listOf("", "123", "12345", "12a4", "١٢٣٤")) {
            assertEquals(HttpStatusCode.BadRequest to "invalid_pin", setPin(token, bad).refused(), bad)
        }
        setPin(token)
        assertEquals(true, list(token).hasPin)
        assertEquals(child, device(token, child.id).ok<PracticeDeviceResponse>().person)
    }

    @Test
    fun aChildsTokenOpensNothingOfTheAccounts() = world {
        val family = family()
        val sister = add(family.parentToken, "Ann Parent")
        val refused = listOf(
            HttpMethod.Get to "/auth/me",
            HttpMethod.Put to "/auth/me",
            HttpMethod.Post to "/auth/change-password",
            HttpMethod.Post to "/auth/delete-account",
            HttpMethod.Get to "/people/mine",
            HttpMethod.Post to "/people/claim",
            HttpMethod.Get to "/practice/people",
            HttpMethod.Post to "/practice/people",
            HttpMethod.Put to "/practice/pin",
            HttpMethod.Post to "/practice/people/${sister.id}/device",
            HttpMethod.Post to "/practice/people/${family.child.id}/device",
            HttpMethod.Delete to "/practice/people/${sister.id}",
            HttpMethod.Delete to "/practice/people/${sister.id}/history",
        )
        for ((method, path) in refused) {
            assertEquals(HttpStatusCode.Unauthorized, send(method, path, family.childToken).status, "$method $path")
        }
    }

    @Test
    fun switchingIsOnlyForAChildsDevice() = world {
        val family = family()
        assertEquals(HttpStatusCode.Unauthorized, switchPeople(family.parentToken, SwitchRequest(pin = PIN)).status)
        assertEquals(HttpStatusCode.Unauthorized, switch(family.parentToken, SwitchRequest(pin = PIN, personId = family.child.id)).status)
    }

    @Test
    fun anotherFamilysChildIsNotFound() = world {
        val family = family()
        val stranger = token(account("b@tbb.org"))
        setPin(stranger)
        for ((method, path) in listOf(
            HttpMethod.Post to "/practice/people/${family.child.id}/device",
            HttpMethod.Delete to "/practice/people/${family.child.id}",
            HttpMethod.Delete to "/practice/people/${family.child.id}/history",
        )) assertEquals(HttpStatusCode.NotFound to "person_not_found", send(method, path, stranger).refused())
        assertEquals(2, list(family.parentToken).people.size)
    }

    @Test
    fun aRemovedChildsDeviceStopsWorking() = world {
        val family = family()
        assertEquals(HttpStatusCode.NoContent, send(HttpMethod.Delete, "/practice/people/${family.child.id}", family.parentToken).status)
        assertEquals(HttpStatusCode.Unauthorized, switchPeople(family.childToken, SwitchRequest(pin = PIN)).status)
    }

    @Test
    fun aDeletedAccountsDevicesStopWorking() = world {
        val family = family()
        send(HttpMethod.Post, "/auth/delete-account", family.parentToken, DeleteAccountRequest(PASSWORD)).ok<Map<String, String>>()
        assertEquals(HttpStatusCode.Unauthorized, switchPeople(family.childToken, SwitchRequest(pin = PIN)).status)
    }

    // --- switching ----------------------------------------------------------------------

    @Test
    fun theRightPinListsEveryoneAndSwitches() = world {
        val family = family()
        val sister = add(family.parentToken, "Ann Parent")
        val listed = switchPeople(family.childToken, SwitchRequest(pin = PIN)).ok<PracticePeopleResponse>()
        assertEquals(listOf("Pat", "Ann", "Sam"), listed.people.map { it.firstName })
        val switched = switch(family.childToken, SwitchRequest(pin = PIN, personId = sister.id)).ok<PracticeDeviceResponse>()
        assertEquals(sister, switched.person)
        assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/auth/me", switched.token).status)
        val parent = switch(switched.token, SwitchRequest(pin = PIN, personId = listed.people[0].id)).ok<PracticeDeviceResponse>()
        assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/auth/me", parent.token).status, "the PIN never opens the account")
    }

    @Test
    fun switchingToAnotherFamilysChildIsNotFound() = world {
        val family = family()
        val other = family("other@tbb.org")
        assertEquals(
            HttpStatusCode.NotFound to "person_not_found",
            switch(family.childToken, SwitchRequest(pin = PIN, personId = other.child.id)).refused(),
        )
    }

    @Test
    fun switchingTakesExactlyOneSecretAndAPerson() = world {
        val family = family()
        val bad = listOf(
            SwitchRequest(personId = family.child.id),
            SwitchRequest(pin = PIN, password = PASSWORD, personId = family.child.id),
            SwitchRequest(pin = PIN, newPin = "9999", personId = family.child.id),
            SwitchRequest(pin = PIN),
        )
        for (request in bad) {
            assertEquals(HttpStatusCode.BadRequest to "invalid_switch", switch(family.childToken, request).refused(), "$request")
        }
        assertEquals(
            HttpStatusCode.BadRequest to "invalid_pin",
            switch(family.childToken, SwitchRequest(password = PASSWORD, newPin = "99", personId = family.child.id)).refused(),
        )
    }

    @Test
    fun fiveWrongPinsLockItUntilThePassword() = world {
        val family = family()
        suspend fun attempt(request: SwitchRequest) = switchPeople(family.childToken, request)
        repeat(5) { assertEquals(HttpStatusCode.Forbidden to "wrong_secret", attempt(SwitchRequest(pin = "0000")).refused()) }
        assertEquals(HttpStatusCode.Forbidden to "pin_locked", attempt(SwitchRequest(pin = PIN)).refused())
        assertEquals(HttpStatusCode.Forbidden to "wrong_secret", attempt(SwitchRequest(password = "wrong-password")).refused())
        assertEquals(HttpStatusCode.Forbidden to "pin_locked", attempt(SwitchRequest(pin = PIN)).refused(), "still locked")
        attempt(SwitchRequest(password = PASSWORD)).ok<PracticePeopleResponse>()
        attempt(SwitchRequest(pin = PIN)).ok<PracticePeopleResponse>()
    }

    @Test
    fun aRightPinForgetsEarlierMistakes() = world {
        val family = family()
        repeat(2) {
            repeat(4) { switchPeople(family.childToken, SwitchRequest(pin = "0000")) }
            switchPeople(family.childToken, SwitchRequest(pin = PIN)).ok<PracticePeopleResponse>()
        }
    }

    @Test
    fun thePasswordCanReplaceAForgottenPin() = world {
        val family = family()
        switchPeople(family.childToken, SwitchRequest(password = PASSWORD, newPin = "7777")).ok<PracticePeopleResponse>()
        assertEquals(HttpStatusCode.Forbidden to "wrong_secret", switchPeople(family.childToken, SwitchRequest(pin = PIN)).refused())
        switchPeople(family.childToken, SwitchRequest(pin = "7777")).ok<PracticePeopleResponse>()
    }

    @Test
    fun aWrongPasswordCannotChangeThePin() = world {
        val family = family()
        switchPeople(family.childToken, SwitchRequest(password = "wrong-password", newPin = "7777"))
        switchPeople(family.childToken, SwitchRequest(pin = PIN)).ok<PracticePeopleResponse>()
    }

    @Test
    fun switchingIsLimitedToTwentyTriesAMinute() = world {
        val family = family()
        val statuses = (1..21).map { switchPeople(family.childToken, SwitchRequest(personId = "x")).status }
        assertEquals(List(20) { HttpStatusCode.BadRequest } + HttpStatusCode.TooManyRequests, statuses)
    }

    // --- erasing and removing --------------------------------------------------------------

    @Test
    fun erasingPracticeKeepsThePerson() = world {
        val family = family()
        practiced(family.child.id)
        assertEquals(HttpStatusCode.NoContent, send(HttpMethod.Delete, "/practice/people/${family.child.id}/history", family.parentToken).status)
        assertNull(studied(family.child.id))
        assertEquals(2, list(family.parentToken).people.size)
    }

    @Test
    fun oneselfAndRegisteredChildrenCannotBeRemoved() = world {
        val token = token(account("a@tbb.org"))
        val child = roster("Timmy Adult", "2013-05-01")
        send(HttpMethod.Post, "/people/claim", token, ClaimPersonRequest(child.claimCode)).ok<Map<String, kotlinx.serialization.json.JsonElement>>()
        val people = list(token).people
        assertEquals(listOf(false, true), people.map { it.registered })
        for (person in people) {
            assertEquals(
                HttpStatusCode.Conflict to "registered_person",
                send(HttpMethod.Delete, "/practice/people/${person.id}", token).refused(), person.name,
            )
        }
    }

    // --- joining with registration -----------------------------------------------------------

    @Test
    fun claimingAChildAlreadyAddedJoinsTheTwo() = world {
        val family = family()
        practiced(family.child.id)
        val entry = roster("sam parent", "2015-05-01")
        send(HttpMethod.Post, "/people/claim", family.parentToken, ClaimPersonRequest(entry.claimCode))
        val child = list(family.parentToken).people.single { !it.isSelf }
        assertTrue(child.registered)
        assertEquals(ChapterRef(Book.ACT, 9), studied(child.id))
    }

    @Test
    fun aDifferentBirthdayLeavesTwo() = world {
        val family = family()
        val entry = roster("Sam Parent", "2015-05-02")
        send(HttpMethod.Post, "/people/claim", family.parentToken, ClaimPersonRequest(entry.claimCode))
        assertEquals(2, list(family.parentToken).people.count { !it.isSelf })
    }

    @Test
    fun twoRegisteredChildrenAreLeftForARegistrarToJudge() = world {
        val token = token(account("a@tbb.org"))
        for (year in listOf(season.eventYear - 1, season.eventYear)) {
            send(HttpMethod.Post, "/people/claim", token, ClaimPersonRequest(roster("Sam Adult", "2015-05-01", year).claimCode))
        }
        assertEquals(2, list(token).people.count { it.registered })
    }

    @Test
    fun aRegistrarsMergeKeepsAnAccountsOwnPracticeAndLink() = world {
        val adult = account("a@tbb.org", "Alex Adult")
        val token = token(adult)
        val old = list(token).people.single().id
        practiced(old)
        val keep = people.addPerson("Alex Adult", null, adult.id).id
        val registrar = token(account("registrar@tbb.org", role = Role.ADMIN))
        send(HttpMethod.Post, "/admin/people/merge", registrar, MergePeopleRequest(keepId = keep, mergeId = old))
        val me = list(token).people.single()
        assertEquals(keep to true, me.id to me.isSelf)
        assertEquals(ChapterRef(Book.ACT, 9), studied(keep))
    }

    private companion object {
        val passwordHash = Passwords.hash(PASSWORD) // slow on purpose, so once is enough
    }
}
