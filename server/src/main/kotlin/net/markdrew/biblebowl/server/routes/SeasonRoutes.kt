package net.markdrew.biblebowl.server.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.Permission
import net.markdrew.biblebowl.api.SeasonDto
import net.markdrew.biblebowl.api.siteSlug
import net.markdrew.biblebowl.model.StandardStudySet
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.parseIsoDateOrNull
import net.markdrew.biblebowl.server.security.currentUser
import net.markdrew.biblebowl.server.security.requirePermission

/**
 * Season parameters (docs/gui-redesign.md §3): the static site and the app both render from
 * `GET /seasons/current`, so an admin edit is live on both halves immediately (the site's baked
 * values only linger for visitors who beat the params.js fetch).
 */
fun Route.seasonRoutes(users: UserRepository, seasons: SeasonRepository) {
    val json = Json { ignoreUnknownKeys = true }

    // Public: the same values the site prints (dates, fees, book) — nothing sensitive.
    get("/seasons/current") {
        call.respond(seasons.current())
    }

    authenticate {
        // Admin edit; same-year payload updates in place, a new year becomes the current season
        // (the prior year's row remains as history).
        put("/seasons/current") {
            val user = currentUser(users) ?: return@put
            if (!requirePermission(user, Permission.SEASON_MANAGE)) return@put
            val sent = call.receive<JsonObject>()
            val season = json.decodeFromJsonElement<SeasonDto>(sent).let {
                // Apps from before one of these existed don't send its setting, and mustn't turn it off by saving a fee.
                val before = seasons.current()
                it.copy(
                    practiceAccess = if ("practiceAccess" in sent) it.practiceAccess else before.practiceAccess,
                    liveGameAccess = if ("liveGameAccess" in sent) it.liveGameAccess else before.liveGameAccess,
                )
            }
            if (season.eventYear < 2000 || season.chapterCount < 1) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_season", "eventYear must be a valid year and chapterCount must be positive"),
                )
            }
            if (StandardStudySet.parseOrNull(season.studySet) == null) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_study_set", "Unknown study set '${season.studySet}' — use a StandardStudySet slug"),
                )
            }
            val fees = listOf(
                season.priceContestantCents, season.priceVolunteerCents,
                season.priceChildCents, season.priceTshirtCents,
            )
            if (fees.any { it != null && it < 0 }) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_fees", "Fees must be non-negative cents (or null for TBD)"),
                )
            }
            val opens = season.registrationOpensOn?.let { parseIsoDateOrNull(it) }
            val closes = season.registrationClosesOn?.let { parseIsoDateOrNull(it) }
            if (season.registrationOpensOn != null && opens == null ||
                season.registrationClosesOn != null && closes == null
            ) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_dates", "Registration dates must be ISO-8601 (yyyy-MM-dd) or null"),
                )
            }
            if (opens != null && closes != null && closes < opens) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_dates", "registrationClosesOn must not be before registrationOpensOn"),
                )
            }
            // New sites arrive from the editors with a blank id and get the slug of their name
            // ("White River Youth Camp" → "white-river-youth-camp", deduped with a numeric
            // suffix), so admin-created sites line up with the workbook seed's name-slug siteIds.
            // Existing sites keep their id — a rename never unpins registrations.
            val taken = season.sites.filterNot { it.id.isBlank() }.mapTo(mutableSetOf()) { it.id }
            val normalized = season.copy(
                sites = season.sites.map { site ->
                    val base = siteSlug(site.name)
                    if (site.id.isNotBlank() || base.isEmpty()) return@map site
                    var id = base
                    var n = 2
                    while (id in taken) id = "$base-${n++}"
                    taken += id
                    site.copy(id = id)
                },
            )
            // Event sites: registrations pin to a site by its id, so every site needs a stable
            // non-blank id, and names must be distinct for the pickers to make sense.
            if (normalized.sites.any { it.id.isBlank() || it.name.isBlank() } ||
                normalized.sites.distinctBy { it.id }.size != normalized.sites.size ||
                normalized.sites.distinctBy { it.name.trim().lowercase() }.size != normalized.sites.size
            ) {
                return@put call.respond(
                    HttpStatusCode.BadRequest,
                    ApiError("invalid_sites", "Every event site needs an id and a name, and both must be unique"),
                )
            }
            call.respond(seasons.update(normalized))
        }
    }
}
