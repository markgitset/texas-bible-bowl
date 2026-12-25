package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.api.ClaimPersonResponse
import net.markdrew.biblebowl.api.ParticipantDto
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.api.PracticeHomeDto
import net.markdrew.biblebowl.api.ChapterDto
import kotlin.test.assertNotNull
import io.ktor.client.request.request
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import net.markdrew.biblebowl.api.ClaimPersonRequest
import net.markdrew.biblebowl.api.DeleteAccountRequest
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.MergePeopleRequest
import net.markdrew.biblebowl.api.PracticeAccess
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.api.Role
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Who is practicing: the account's people, the switching PIN, and a child's own device token. */
class PracticePeopleRoutesTest {

    private fun world(access: PracticeAccess = PracticeAccess.ON, test: suspend PracticeWorld.() -> Unit) =
        practiceTest(PracticeWorld(access), test = test)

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

    @Test
    fun aParentCanSignOutEveryChildsDevice() = world {
        val family = family()
        val sister = add(family.parentToken, "Ann Parent")
        val sisterToken = device(family.parentToken, sister.id).ok<PracticeDeviceResponse>().token
        val others = family("other@tbb.org")
        assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Delete, "/practice/devices", family.childToken).status)
        send(HttpMethod.Get, "/practice/people/me", family.childToken).ok<PracticeHomeDto>()

        assertEquals(HttpStatusCode.NoContent, send(HttpMethod.Delete, "/practice/devices", family.parentToken).status)
        for (token in listOf(family.childToken, sisterToken)) {
            assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/practice/people/me", token).status)
            assertEquals(HttpStatusCode.Unauthorized, switchPeople(token, SwitchRequest(pin = PIN)).status)
        }
        send(HttpMethod.Get, "/practice/people/me", others.childToken).ok<PracticeHomeDto>()
        list(family.parentToken)
        device(family.parentToken, sister.id).ok<PracticeDeviceResponse>()
    }

    @Test
    fun meIsOnlyForAChildsDevice() = world {
        assertEquals(
            HttpStatusCode.NotFound to "person_not_found",
            send(HttpMethod.Get, "/practice/people/me", family().parentToken).refused(),
        )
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
        assertEquals(
            HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/practice/people/me", family.childToken).status,
            "the token it had before is finished with",
        )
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
    fun aChildsDeviceKeepsWorkingWhenTheirRegistrationIsClaimed() = world {
        val family = family()
        practiced(family.child.id)
        send(HttpMethod.Post, "/people/claim", family.parentToken, ClaimPersonRequest(roster("Sam Parent", "2015-05-01").claimCode))
        val home = send(HttpMethod.Get, "/practice/people/me", family.childToken).ok<PracticeHomeDto>()
        assertEquals(ChapterDto("ACT", 9), home.through)
        assertTrue(home.person.registered)
        assertEquals(
            HttpStatusCode.NotFound to "person_not_found",
            send(HttpMethod.Get, "/practice/people/${family.child.id}", family.childToken).refused(), "the person they were is gone",
        )
        switchPeople(family.childToken, SwitchRequest(pin = PIN)).ok<PracticePeopleResponse>()
    }

    @Test
    fun aRegistrarsMergeIntoAnotherFamilyStopsTheDevice() = world {
        val family = family()
        val theirs = add(token(account("b@tbb.org")), "Sam Parent")
        val registrar = token(account("registrar@tbb.org", role = Role.ADMIN))
        send(HttpMethod.Post, "/admin/people/merge", registrar, MergePeopleRequest(keepId = theirs.id, mergeId = family.child.id))
        assertEquals(HttpStatusCode.Unauthorized, send(HttpMethod.Get, "/practice/people/me", family.childToken).status)
    }

    @Test
    fun aTeenWhoClaimsTheirOwnRegistrationStaysOnePerson() = world {
        val teen = account("teen@tbb.org", "Terry Teen", adult = false)
        val token = token(teen)
        practiced(list(token).people.single().id)
        val entry = roster("Terry Teen", assertNotNull(teen.birthdate))
        val claim = send(HttpMethod.Post, "/people/claim", token, ClaimPersonRequest(entry.claimCode)).ok<ClaimPersonResponse>()
        assertEquals(PersonRelation.SELF, claim.relation)
        val me = list(token).people.single()
        assertEquals(true to true, me.isSelf to me.registered)
        assertEquals(ChapterRef(Book.ACT, 9), studied(me.id))
    }

    @Test
    fun aTeenRegisteredASecondYearKeepsTheirPractice() = world {
        val teen = account("teen@tbb.org", "Terry Teen", adult = false)
        val token = token(teen)
        list(token) // they have an account before anyone registers them
        suspend fun claim(entry: ParticipantDto) =
            send(HttpMethod.Post, "/people/claim", token, ClaimPersonRequest(entry.claimCode)).ok<ClaimPersonResponse>()
        claim(roster("Terry Teen", assertNotNull(teen.birthdate), season.eventYear - 1))
        practiced(list(token).people.single().id)
        assertEquals(PersonRelation.SELF, claim(roster("Terry Teen", assertNotNull(teen.birthdate))).relation)
        assertEquals(ChapterRef(Book.ACT, 9), studied(list(token).people.single().id))
    }

    // They changed congregations, and both coaches registered them. The two can't be merged, but practice moves.
    @Test
    fun aTeenRegisteredTwiceInOneYearKeepsTheirPractice() = world {
        val teen = account("teen@tbb.org", "Terry Teen", adult = false)
        val token = token(teen)
        list(token)
        for ((name, congregation) in listOf("Terry Teen" to "First Church", "terry teen" to "Second Church")) {
            val entry = roster(name, assertNotNull(teen.birthdate), congregation = congregation)
            send(HttpMethod.Post, "/people/claim", token, ClaimPersonRequest(entry.claimCode)).ok<ClaimPersonResponse>()
            if (name == "Terry Teen") practiced(list(token).people.single().id)
        }
        val (self, other) = list(token).people.sortedByDescending { it.isSelf }
        assertEquals("terry teen", self.name)
        assertEquals(ChapterRef(Book.ACT, 9) to null, studied(self.id) to studied(other.id))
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
        val keep = assertNotNull(people.addPerson("Alex Adult", null, adult.id)).id
        val registrar = token(account("registrar@tbb.org", role = Role.ADMIN))
        send(HttpMethod.Post, "/admin/people/merge", registrar, MergePeopleRequest(keepId = keep, mergeId = old))
        val me = list(token).people.single()
        assertEquals(keep to true, me.id to me.isSelf)
        assertEquals(ChapterRef(Book.ACT, 9), studied(keep))
    }
}
