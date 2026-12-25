package net.markdrew.biblebowl.server.security

import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.api.PRACTICE_DEVICE_PERSON
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.RoutingContext
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.api.PracticeAccess
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository

/**
 * Who is asking for practice: the account [user] itself, or, when [devicePersonId] is set, a device that may open
 * only that person's practice.
 */
class PracticeCaller(val user: UserRecord, val deviceId: String? = null, val devicePersonId: String? = null)

/** True when [personId] is this account's own person or one it manages. */
fun UserRecord.mayPracticeAs(personId: String, people: PeopleRepository): Boolean =
    personId == this.personId || people.manages(id, personId)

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
    val token = call.principal<JWTPrincipal>(PRACTICE_AUTH)
    val caller = if (token == null) {
        PracticeCaller(currentUser(users) ?: return null)
    } else {
        val deviceId = token.subject
        val device = deviceId?.let(practice::device)
        val user = device?.let { users.findById(it.userId) }
        if (user == null || !user.mayPracticeAs(device.personId, people)) {
            call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized", "Not authenticated"))
            return null
        }
        PracticeCaller(user, deviceId, device.personId)
    }
    val open = seasons.current().practiceAccess != PracticeAccess.OFF
    return caller.takeIf { requireFeatureEnabled(it.user, open, "Practice") }
}

/**
 * The person in the path's {id}, with their relation to the account, if [caller] may practice as them. Otherwise
 * responds 404 and returns null. A child's device may say [PRACTICE_DEVICE_PERSON] for whoever it belongs to, and
 * should: the id changes when two records of the same person are merged.
 */
suspend fun RoutingContext.practicePerson(caller: PracticeCaller, people: PeopleRepository): PersonWithParticipationsDto? {
    val asked = call.parameters["id"].orEmpty()
    val own = caller.devicePersonId
    val id = if (own != null && asked == PRACTICE_DEVICE_PERSON) own else asked
    val allowed = if (own != null) id == own else caller.user.mayPracticeAs(id, people)
    val person = if (allowed) people.personWithParticipations(id) else null
    if (person == null) call.respond(HttpStatusCode.NotFound, personNotFound())
    return person?.relatedAs(if (id == caller.user.personId) PersonRelation.SELF else PersonRelation.MANAGED)
}

fun PersonWithParticipationsDto.relatedAs(relation: PersonRelation) = copy(person = person.copy(relation = relation))

fun personNotFound() = ApiError("person_not_found", "That person isn't on this account")
