package net.markdrew.biblebowl.server.routes

import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.server.data.withSingleSpaces
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.ClaimPersonRequest
import net.markdrew.biblebowl.api.ClaimPersonResponse
import net.markdrew.biblebowl.api.MergePeopleRequest
import net.markdrew.biblebowl.api.MergePeopleResponse
import net.markdrew.biblebowl.api.MyPeopleResponse
import net.markdrew.biblebowl.api.PeopleSearchResponse
import net.markdrew.biblebowl.api.Permission
import net.markdrew.biblebowl.api.PersonDto
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.server.data.ClaimCodes
import net.markdrew.biblebowl.server.data.MergeResult
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.PersonClaimResult
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.data.hasFullName
import net.markdrew.biblebowl.server.data.isNamed
import net.markdrew.biblebowl.server.security.currentUser
import net.markdrew.biblebowl.server.security.requireEventWidePermission

/**
 * Person-centric registration API (schema redesign phase 4) — additive alongside the roster-entry
 * endpoints, which stay until the clients migrate.
 *
 * - `POST /people/claim` redeems a person's coach-shared code. The SELF-vs-MANAGED decision is
 *   automatic: an adult person whose email matches the account becomes the account's own identity
 *   (`users.person_id`); anyone else (a child, or an adult with a different email) is managed. Both
 *   set `people.managed_by_user_id`, so `GET /people/mine` returns them either way.
 * - Claiming also joins whoever the account had already added to practice as the same person, so
 *   their practice history carries over to the registered person.
 * - `GET /people/mine` lists every person the account is or manages, with their participations.
 *
 * Gated by the registration feature toggle like the rest of the registration area; no window
 * gating (claiming happens any time, including after registration closes).
 */
fun Route.peopleRoutes(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
) {
    authenticate {
        post("/people/claim") {
            val user = currentUser(users) ?: return@post
            if (!requireRegistrationFeature(user, seasons)) return@post
            val req = call.receive<ClaimPersonRequest>()
            val code = req.code.uppercase().filter { it.isLetterOrDigit() }
            if (code.length != ClaimCodes.LENGTH) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_claim_code", "Claim codes look like ABCD-2345 — check yours with your coach"),
                )
            }
            when (val result = people.claimPerson(code, user.id)) {
                is PersonClaimResult.Claimed -> {
                    val person = result.person
                    val own = user.personId?.let(people::personWithParticipations)
                    val isSelf = isAccountHolder(person, user, own?.person)
                    val relation = if (isSelf) PersonRelation.SELF else PersonRelation.MANAGED
                    joinAlreadyAdded(user, person, own.takeIf { isSelf }, users, people)
                    if (isSelf) users.linkPerson(user.id, person.id)
                    call.respond(ClaimPersonResponse(person.copy(relation = relation), relation))
                }
                PersonClaimResult.NotFound -> call.respond(
                    HttpStatusCode.NotFound,
                    ApiError("claim_code_not_found", "No one matches that code — check it with your coach"),
                )
                PersonClaimResult.AlreadyClaimed -> call.respond(
                    HttpStatusCode.Conflict,
                    ApiError("already_claimed", "That person was already claimed by another account — contact us"),
                )
            }
        }

        get("/people/mine") {
            val user = currentUser(users) ?: return@get
            if (!requireRegistrationFeature(user, seasons)) return@get
            val withRelation = people.peopleManagedBy(user.id).map { pw ->
                val relation = if (pw.person.id == user.personId) PersonRelation.SELF else PersonRelation.MANAGED
                pw.copy(person = pw.person.copy(relation = relation))
            }
            call.respond(MyPeopleResponse(withRelation))
        }

        // Registrar tool: search people by name (blank lists all) to find merge candidates. The
        // merge endpoint takes person ids, and nothing else exposes them, so this is the lookup.
        get("/admin/people") {
            val user = currentUser(users) ?: return@get
            if (!requireRegistrationFeature(user, seasons)) return@get
            if (!requireEventWidePermission(user, Permission.REGISTRATION_MANAGE)) return@get
            val query = call.request.queryParameters["query"].orEmpty()
            call.respond(PeopleSearchResponse(people.searchPeople(query)))
        }

        // Registrar tool (schema redesign phase 6): merge two duplicate people. Global person
        // matching makes duplicates likelier, and FK-everywhere makes the merge clean — every
        // score, tester id, claim, and self-link follows the surviving person automatically.
        post("/admin/people/merge") {
            val user = currentUser(users) ?: return@post
            if (!requireRegistrationFeature(user, seasons)) return@post
            if (!requireEventWidePermission(user, Permission.REGISTRATION_MANAGE)) return@post
            val req = call.receive<MergePeopleRequest>()
            if (req.keepId.isBlank() || req.mergeId.isBlank()) {
                return@post call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_merge", "Both keepId and mergeId are required"),
                )
            }
            when (val result = people.mergePeople(req.keepId, req.mergeId)) {
                is MergeResult.Merged -> {
                    users.personMerged(req.mergeId, req.keepId)
                    call.respond(MergePeopleResponse(result.person))
                }
                MergeResult.NotFound -> call.respond(
                    HttpStatusCode.NotFound,
                    ApiError("person_not_found", "One of those people doesn't exist (or they're the same person)"),
                )
                is MergeResult.SeasonConflict -> call.respond(
                    HttpStatusCode.Conflict,
                    ApiError(
                        "season_conflict",
                        "Both people are registered in ${result.seasons.joinToString(", ")} — resolve the " +
                            "duplicate registration in those seasons before merging",
                    ),
                )
            }
        }
    }
}

/**
 * Whether the just-[claimed] person is the holder of the account themselves; anyone else is managed, as a parent
 * manages a child. [own] is the person the account is already linked to.
 *
 * An adult under the account's email address is not enough, because a coach may enter a child or a spouse under a
 * parent's email and leave the birthday blank, which means "adult". The first name has to match too. A person with a
 * birthday, such as a teen with their own account, needs the same full name and birthday.
 */
private fun isAccountHolder(claimed: PersonDto, user: UserRecord, own: PersonDto?): Boolean {
    if (own?.id == claimed.id) return true
    if (own != null && claimed.isNamed(own.name, own.birthdate)) return true
    val sameFirstName = firstName(claimed.name).equals(firstName(own?.name ?: user.displayName), ignoreCase = true)
    return claimed.isAdult && claimed.email?.equals(user.email, ignoreCase = true) == true && sameFirstName
}

private fun firstName(name: String) = name.withSingleSpaces().substringBefore(' ')

/**
 * Joins the just-[claimed] person with whoever [user] already had for them: [own], the account's own person, when
 * they are the account holder, otherwise the children with the same name and birthday.
 *
 * Two records that each have a registration are left for a registrar to judge, except the account holder's own when
 * the full name matches too: an adult is registered as a new person every season. Whatever happens to the records,
 * the account holder's practice always follows them.
 */
private fun joinAlreadyAdded(
    user: UserRecord,
    claimed: PersonDto,
    own: PersonWithParticipationsDto?,
    users: UserRepository,
    people: PeopleRepository,
) {
    fun merge(person: PersonDto): Boolean {
        val merged = people.mergePeople(keepId = claimed.id, mergeId = person.id) is MergeResult.Merged
        if (merged) users.personMerged(person.id, claimed.id)
        return merged
    }
    if (own != null && own.person.id != claimed.id) {
        val mayMerge = own.participations.isEmpty() || own.person.hasFullName(claimed.name)
        if (!mayMerge || !merge(own.person)) people.movePractice(own.person.id, claimed.id)
    }
    people.peopleManagedBy(user.id)
        .filter { it.person.id != user.personId && it.person.id != claimed.id && it.participations.isEmpty() }
        .filter { it.person.isNamed(claimed.name, claimed.birthdate) }
        .forEach { merge(it.person) }
}
