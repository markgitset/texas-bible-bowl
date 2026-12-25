package net.markdrew.biblebowl.server.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.SeasonDto
import net.markdrew.biblebowl.api.SetPinRequest
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.api.division
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.PracticePins
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.data.isNamed
import net.markdrew.biblebowl.server.data.withSingleSpaces
import net.markdrew.biblebowl.server.parseIsoDateOrNull
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.security.PRACTICE_AUTH
import net.markdrew.biblebowl.server.security.Passwords
import net.markdrew.biblebowl.server.security.personNotFound
import net.markdrew.biblebowl.server.security.practiceCaller
import net.markdrew.biblebowl.server.security.practicePerson
import net.markdrew.biblebowl.server.security.relatedAs
import net.markdrew.biblebowl.server.texasToday
import java.time.Clock
import java.time.LocalDate

/** The [RateLimitName] on switching who is practicing, where someone could otherwise try many passwords. */
val PRACTICE_SWITCH_RATE_LIMIT = RateLimitName("practice-switch")

private const val MAX_PERSON_NAME = 120
private val EARLIEST_BIRTHDATE: LocalDate = LocalDate.of(1900, 1, 1)
private val PIN_FORMAT = Regex("[0-9]{4}")

/**
 * Who is practicing. An adult signs in, adds children and picks one, and the device then holds a token for that
 * child alone. Changing to someone else on such a device takes the PIN the adult chose, or the account password.
 */
fun Route.practicePeopleRoutes(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
    practice: PracticeRepository,
    pins: PracticePins,
    jwt: JwtService,
    clock: Clock,
) {
    val roster = PracticeRoster(users, people)

    fun response(user: UserRecord) =
        PracticePeopleResponse(roster.of(user).map { it.toPracticePerson(seasons.current()) }, pins.hasPin(user.id))

    /** The person [personId] with a token for a device that may practice only as them; null if not the account's. */
    fun deviceFor(user: UserRecord, personId: String): PracticeDeviceResponse? {
        val person = roster.of(user).find { it.person.id == personId } ?: return null
        return PracticeDeviceResponse(jwt.issuePractice(practice.addDevice(user.id, personId)), person.toPracticePerson(seasons.current()))
    }

    authenticate {
        get("/practice/people") {
            val user = practiceCaller(users, seasons, people, practice)?.user ?: return@get
            call.respond(response(user))
        }

        post("/practice/people") {
            val user = practiceCaller(users, seasons, people, practice)?.user ?: return@post
            if (!user.adult) {
                return@post call.respond(
                    HttpStatusCode.Forbidden,
                    ApiError("adults_only", "Only an adult's account can add people"),
                )
            }
            val req = call.receive<AddPracticePersonRequest>()
            val name = req.name.withSingleSpaces()
            if (name.isEmpty() || name.length > MAX_PERSON_NAME) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_name", "Enter a name of at most $MAX_PERSON_NAME characters"),
                )
            }
            val birthdate = parseIsoDateOrNull(req.birthdate)
            if (birthdate == null || birthdate < EARLIEST_BIRTHDATE || birthdate > clock.texasToday()) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_birthdate", "Enter a real birthday"),
                )
            }
            call.respond(roster.add(user, name, birthdate.toString()).toPracticePerson(seasons.current()))
        }

        post("/practice/people/{id}/device") {
            val caller = practiceCaller(users, seasons, people, practice) ?: return@post
            val person = practicePerson(caller, people)?.person ?: return@post
            if (!pins.hasPin(caller.user.id)) {
                return@post call.respond(
                    HttpStatusCode.Conflict,
                    ApiError("pin_needed", "Choose a PIN first, so that only you can change who is practicing"),
                )
            }
            deviceFor(caller.user, person.id)?.let { call.respond(it) }
                ?: call.respond(HttpStatusCode.NotFound, personNotFound())
        }

        /** Signs out every child's device, for when one is lost or given away. */
        delete("/practice/devices") {
            val user = practiceCaller(users, seasons, people, practice)?.user ?: return@delete
            practice.removeDevicesOf(user.id)
            call.respond(HttpStatusCode.NoContent)
        }

        delete("/practice/people/{id}/history") {
            val caller = practiceCaller(users, seasons, people, practice) ?: return@delete
            val person = practicePerson(caller, people)?.person ?: return@delete
            practice.erase(person.id)
            call.respond(HttpStatusCode.NoContent)
        }

        delete("/practice/people/{id}") {
            val caller = practiceCaller(users, seasons, people, practice) ?: return@delete
            val person = practicePerson(caller, people)?.person ?: return@delete
            if (person.id == caller.user.personId || !people.removePerson(person.id)) {
                return@delete call.respond(
                    HttpStatusCode.Conflict,
                    ApiError("registered_person", "They have a registration or an account, so they can't be removed here"),
                )
            }
            call.respond(HttpStatusCode.NoContent)
        }

        put("/practice/pin") {
            val user = practiceCaller(users, seasons, people, practice)?.user ?: return@put
            val pin = call.receive<SetPinRequest>().pin
            if (!PIN_FORMAT.matches(pin)) return@put call.respond(HttpStatusCode.BadRequest, invalidPin())
            pins.set(user.id, Passwords.hash(pin))
            call.respond(HttpStatusCode.NoContent)
        }
    }

    rateLimit(PRACTICE_SWITCH_RATE_LIMIT) {
        authenticate(PRACTICE_AUTH) {
            /** Who the device could change to, once an adult has proved who they are. */
            post("/practice/switch/people") {
                val user = practiceCaller(users, seasons, people, practice)?.user ?: return@post
                if (!provedBy(call.receive(), user, pins)) return@post
                call.respond(response(user))
            }

            post("/practice/switch") {
                val caller = practiceCaller(users, seasons, people, practice) ?: return@post
                val user = caller.user
                val req = call.receive<SwitchRequest>()
                val personId = req.personId
                    ?: return@post call.respond(HttpStatusCode.BadRequest, invalidSwitch("Choose who is practicing"))
                if (!provedBy(req, user, pins)) return@post
                val switched = deviceFor(user, personId)
                    ?: return@post call.respond(HttpStatusCode.NotFound, personNotFound())
                caller.deviceId?.let(practice::removeDevice) // the token it had is finished with
                call.respond(switched)
            }
        }
    }
}

/**
 * True if [req] has [user]'s PIN or password, after changing the PIN if it asks to. Otherwise responds and returns
 * false: always 400 or 403 and never 401, which would tell the app that the device itself is signed out.
 */
private suspend fun RoutingContext.provedBy(req: SwitchRequest, user: UserRecord, pins: PracticePins): Boolean {
    val pin = req.pin
    val password = req.password
    val newPin = req.newPin
    if ((pin == null) == (password == null)) {
        call.respond(HttpStatusCode.BadRequest, invalidSwitch("Enter either the PIN or the account password"))
        return false
    }
    if (newPin != null && password == null) {
        call.respond(HttpStatusCode.BadRequest, invalidSwitch("Changing the PIN takes the account password"))
        return false
    }
    if (newPin != null && !PIN_FORMAT.matches(newPin)) {
        call.respond(HttpStatusCode.BadRequest, invalidPin())
        return false
    }
    val right = if (pin != null) {
        val hash = pins.takeTry(user.id) ?: run {
            call.respond(
                HttpStatusCode.Forbidden,
                ApiError("pin_locked", "Too many wrong PINs. Enter the account password instead."),
            )
            return false
        }
        Passwords.verify(pin, hash)
    } else {
        Passwords.verify(password.orEmpty(), user.passwordHash)
    }
    if (!right) {
        val which = if (pin != null) "PIN" else "password"
        call.respond(HttpStatusCode.Forbidden, ApiError("wrong_secret", "That $which isn't right"))
        return false
    }
    if (newPin != null) pins.set(user.id, Passwords.hash(newPin)) else pins.clearFailures(user.id)
    return true
}

private fun invalidPin() = ApiError("invalid_pin", "A PIN is exactly 4 digits")

private fun invalidSwitch(message: String) = ApiError("invalid_switch", message)

/** The people each account may practice as. */
private class PracticeRoster(private val users: UserRepository, private val people: PeopleRepository) {

    /** Held while looking for someone and adding them if they aren't there, so that two requests don't add two. */
    private val adding = Any()

    /** [user]'s people with their [PersonRelation] to the account: themselves first, then by name. */
    fun of(user: UserRecord): List<PersonWithParticipationsDto> {
        val own = ownPerson(user)
        val others = people.peopleManagedBy(user.id).filter { it.person.id != own.person.id }
        return listOf(own.relatedAs(PersonRelation.SELF)) + others.map { it.relatedAs(PersonRelation.MANAGED) }
    }

    /** The account's own person. Accounts nearly always have one already. */
    private fun ownPerson(user: UserRecord): PersonWithParticipationsDto {
        find(user.personId)?.let { return it }
        return synchronized(adding) {
            find(users.findById(user.id)?.personId) ?: run {
                val id = checkNotNull(people.addPerson(user.displayName, user.birthdate.takeUnless { user.adult }, user.id)).id
                users.linkPerson(user.id, id)
                checkNotNull(find(id))
            }
        }
    }

    private fun find(personId: String?) = personId?.let(people::personWithParticipations)

    /** Adds a child, or returns the one [user] already has with that name and birthday. */
    fun add(user: UserRecord, name: String, birthdate: String): PersonWithParticipationsDto = synchronized(adding) {
        people.peopleManagedBy(user.id).find { it.person.isNamed(name, birthdate) }
            ?: PersonWithParticipationsDto(checkNotNull(people.addPerson(name, birthdate, user.id)), emptyList())
    }
}

/** Someone from [practicePerson] or the account's list, as the practice pages show them. */
fun PersonWithParticipationsDto.toPracticePerson(season: SeasonDto) = PracticePersonDto(
    id = person.id,
    name = person.name,
    firstName = person.name.trim().substringBefore(' '),
    division = person.division(season),
    isSelf = person.relation == PersonRelation.SELF,
    registered = participations.isNotEmpty(),
)
