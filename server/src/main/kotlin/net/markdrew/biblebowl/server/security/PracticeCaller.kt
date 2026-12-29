package net.markdrew.biblebowl.server.security

import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.api.PRACTICE_DEVICE_PERSON
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingContext
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.PersonDto
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.SeasonDto
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository

/**
 * Who is asking for practice, in the current [season]: the account [user] itself, or, when [devicePerson] is set, a
 * device that may open only that person's practice.
 *
 * The season and the person come along because every answer a child gives goes through here, and the database is far
 * enough away that reading them twice can be felt.
 */
class PracticeCaller(
    val user: UserRecord,
    val season: SeasonDto,
    val deviceId: String? = null,
    val devicePerson: PersonDto? = null,
)

/** The person [personId], with their relation to this account, if it may practice as them: its own person, or one it manages. */
private fun UserRecord.practicingAs(personId: String, people: PeopleRepository): PersonDto? =
    if (personId == this.personId) people.person(personId)?.copy(relation = PersonRelation.SELF)
    else people.managedPerson(id, personId)?.copy(relation = PersonRelation.MANAGED)

/** The account or child's device that sent this request, whatever the season allows; null without a good token. */
fun RoutingContext.findPracticeCaller(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
    practice: PracticeRepository,
): PracticeCaller? {
    val token = call.principal<JWTPrincipal>(PRACTICE_AUTH)
    if (token == null) {
        val user = call.principal<JWTPrincipal>()?.subject?.let(users::findById) ?: return null
        return PracticeCaller(user, seasons.current())
    }
    val deviceId = token.subject
    val device = deviceId?.let(practice::device) ?: return null
    val user = users.findById(device.userId) ?: return null
    return PracticeCaller(user, seasons.current(), deviceId, user.practicingAs(device.personId, people) ?: return null)
}

private val PracticeCaller.isPracticeOpen: Boolean get() = season.practiceAccess != FeatureAccess.OFF

/** Practice is open to this account; administrators have it even while it's off. */
val PracticeCaller.mayPractice: Boolean get() = isPracticeOpen || user.isAdmin

/** The person with the id [asked], or [PRACTICE_DEVICE_PERSON] on a child's device, if the caller may practice as them. */
fun PracticeCaller.person(asked: String, people: PeopleRepository): PersonDto? =
    if (devicePerson != null) devicePerson.takeIf { asked == PRACTICE_DEVICE_PERSON || asked == it.id }
    else user.practicingAs(asked, people)

/**
 * The caller of a practice endpoint, from either kind of token. Responds itself and returns null when refused: 401
 * without a good token (a device's stops working once it's signed out or its person leaves the account), or 403 while
 * the season's practice setting is off.
 */
suspend fun RoutingContext.practiceCaller(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
    practice: PracticeRepository,
): PracticeCaller? {
    val caller = findPracticeCaller(users, seasons, people, practice)
    if (caller == null) call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized", "Not authenticated"))
    return caller?.takeIf { requireFeatureEnabled(it.user, it.isPracticeOpen, "Practice") }
}

/**
 * The person in the path's {id}, with their relation to the account, if [caller] may practice as them. Otherwise
 * responds 404 and returns null. A child's device may say [PRACTICE_DEVICE_PERSON] for whoever it belongs to, and
 * should: the id changes when two records of the same person are merged.
 */
suspend fun RoutingContext.practicePerson(caller: PracticeCaller, people: PeopleRepository): PersonDto? {
    val person = caller.person(call.parameters["id"].orEmpty(), people)
    if (person == null) call.respond(HttpStatusCode.NotFound, personNotFound())
    return person
}

fun PersonWithParticipationsDto.relatedAs(relation: PersonRelation) = copy(person = person.copy(relation = relation))

fun personNotFound() = ApiError("person_not_found", "That person isn't on this account")
