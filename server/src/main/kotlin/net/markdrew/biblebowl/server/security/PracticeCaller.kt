package net.markdrew.biblebowl.server.security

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
class PracticeCaller(val user: UserRecord, val devicePersonId: String?)

/** True when [personId] is this account's own person or one it manages. */
fun UserRecord.mayPracticeAs(personId: String, people: PeopleRepository): Boolean =
    personId == this.personId || people.peopleManagedBy(id).any { it.person.id == personId }

/**
 * The caller of a practice endpoint, from either kind of token. Responds itself and returns null when refused: 401
 * without a good token (a device's stops working once its person leaves the account), or 403 while the season's
 * practice setting is off.
 */
suspend fun RoutingContext.practiceCaller(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
): PracticeCaller? {
    val device = call.principal<JWTPrincipal>(PRACTICE_AUTH)
    val caller = if (device == null) {
        PracticeCaller(currentUser(users) ?: return null, devicePersonId = null)
    } else {
        val user = device.getClaim(PRACTICE_ACCOUNT_CLAIM, String::class)?.let(users::findById)
        val personId = device.subject
        if (user == null || personId == null || !user.mayPracticeAs(personId, people)) {
            call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized", "Not authenticated"))
            return null
        }
        PracticeCaller(user, personId)
    }
    val open = seasons.current().practiceAccess != PracticeAccess.OFF
    return caller.takeIf { requireFeatureEnabled(it.user, open, "Practice") }
}

/**
 * The person in the path's {id}, with their relation to the account, if [caller] may practice as them. Otherwise
 * responds 404 and returns null.
 */
suspend fun RoutingContext.practicePerson(caller: PracticeCaller, people: PeopleRepository): PersonWithParticipationsDto? {
    val id = call.parameters["id"].orEmpty()
    val allowed = caller.devicePersonId?.let { it == id } ?: caller.user.mayPracticeAs(id, people)
    val person = if (allowed) people.personWithParticipations(id) else null
    if (person == null) call.respond(HttpStatusCode.NotFound, personNotFound())
    return person?.relatedAs(if (id == caller.user.personId) PersonRelation.SELF else PersonRelation.MANAGED)
}

fun PersonWithParticipationsDto.relatedAs(relation: PersonRelation) = copy(person = person.copy(relation = relation))

fun personNotFound() = ApiError("person_not_found", "That person isn't on this account")
