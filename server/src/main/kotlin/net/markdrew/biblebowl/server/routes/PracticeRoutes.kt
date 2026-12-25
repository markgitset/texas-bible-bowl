package net.markdrew.biblebowl.server.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.ChapterProgressDto
import net.markdrew.biblebowl.api.DailyState
import net.markdrew.biblebowl.api.FindVerseRunRequest
import net.markdrew.biblebowl.api.KindProgressDto
import net.markdrew.biblebowl.api.MAX_PRACTICE_ATTEMPTS
import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import net.markdrew.biblebowl.api.PracticeHomeDto
import net.markdrew.biblebowl.api.PracticeProgressDto
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.PracticeSessionDto
import net.markdrew.biblebowl.api.VerseRunDto
import net.markdrew.biblebowl.api.division
import net.markdrew.biblebowl.generation.review.ChapterProgress
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.generation.review.ReviewItem
import net.markdrew.biblebowl.generation.review.chapterProgress
import net.markdrew.biblebowl.generation.review.chooseChapterPractice
import net.markdrew.biblebowl.generation.review.chooseReview
import net.markdrew.biblebowl.generation.review.practiceStreak
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.StudySet
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.server.data.AnswerOutcome
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.PracticeSession
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.data.VerseRun
import net.markdrew.biblebowl.server.esv.EsvUpstreamException
import net.markdrew.biblebowl.server.security.PRACTICE_AUTH
import net.markdrew.biblebowl.server.security.practiceCaller
import net.markdrew.biblebowl.server.security.practicePerson
import net.markdrew.biblebowl.server.study.StudyDataRegistry
import net.markdrew.biblebowl.server.study.practice.PracticeCatalog
import net.markdrew.biblebowl.server.study.practice.PracticeCatalogs
import net.markdrew.biblebowl.server.texasToday
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

/** Longer than this on one question means they walked away, so it isn't counted as thinking time. */
private const val MAX_ELAPSED_MS = 120_000L

/** The same for a quotation, which has to be found in a paper Bible. */
private const val MAX_FINDING_MS = 600_000L

private const val QUOTATIONS_PER_RUN = 10

/**
 * One person's practice: the daily review, extra practice on a chapter, Find the Verse, and Progress. Each takes the account's token
 * or that person's own device token. Days run on Texas time, by [clock].
 */
fun Route.practiceRoutes(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
    practice: PracticeRepository,
    study: StudyDataRegistry?,
    catalogs: PracticeCatalogs,
    clock: Clock,
    /** Called with today's epoch day before each request is answered. */
    onRequest: (today: Int) -> Unit = {},
) {
    fun today(): Int = clock.texasToday().toEpochDay().toInt()

    fun streak(personId: String, set: StudySet): Int =
        practiceStreak(practice.completedDays(personId, set.simpleName), today())

    fun home(person: PersonWithParticipationsDto): PracticeHomeDto {
        val set = seasons.currentStudySet()
        val id = person.person.id
        val daily = practice.dailySession(id, set.simpleName, today())
        return PracticeHomeDto(
            person = person.toPracticePerson(seasons.current()),
            through = practice.studiedThrough(id, set.simpleName)?.toDto(),
            streak = streak(id, set),
            daily = when {
                daily == null -> DailyState.NOT_STARTED
                daily.completed -> DailyState.DONE
                else -> DailyState.IN_PROGRESS
            },
            answered = daily?.answers?.size ?: 0,
            total = daily?.questions?.size ?: 0,
        )
    }

    suspend fun RoutingContext.person(): PersonWithParticipationsDto? {
        val caller = practiceCaller(users, seasons, people, practice) ?: return null
        onRequest(today())
        return practicePerson(caller, people)
    }

    /** How far they have studied; responds 409 and returns null when nobody has said. */
    suspend fun RoutingContext.studiedThrough(personId: String, set: StudySet): ChapterRef? {
        val through = practice.studiedThrough(personId, set.simpleName)
        if (through == null) {
            call.respond(
                HttpStatusCode.Conflict,
                ApiError("through_needed", "Choose the last chapter studied first"),
            )
        }
        return through
    }

    /** Chooses questions with [choose], and saves them as a new session. */
    fun start(
        personId: String,
        set: StudySet,
        catalog: PracticeCatalog,
        chapter: ChapterRef?,
        choose: (List<ReviewItem>, Map<String, MemoryState>, today: Int, Random) -> List<ReviewItem>,
    ): PracticeSession {
        val memory = practice.memory(personId, set.simpleName)
        val questions: List<PracticeQuestionDto> = choose(catalog.items, memory, today(), Random)
            .mapNotNull { catalog.question(it.key, memory[it.key]?.level ?: 0, Random) }
        return practice.createSession(
            PracticeSession(
                id = UUID.randomUUID().toString(),
                personId = personId,
                studySet = set.simpleName,
                day = today(),
                chapter = chapter,
                questions = questions,
                answers = emptyMap(),
                completed = questions.isEmpty(), // nobody loses a streak because there was nothing to ask
            ),
        )
    }

    authenticate(null, PRACTICE_AUTH) {
        route("/practice/people/{id}") {
            get {
                val person = person() ?: return@get
                call.respond(home(person))
            }

            put("/through") {
                val person = person() ?: return@put
                val set = seasons.currentStudySet()
                val through = receiveChapter(set) ?: return@put
                practice.setStudiedThrough(person.person.id, set.simpleName, through)
                call.respond(home(person))
            }

            /** Today's review: the one already started, if there is one. */
            post("/daily") {
                val id = person()?.person?.id ?: return@post
                val set = seasons.currentStudySet()
                practice.dailySession(id, set.simpleName, today())?.let { return@post call.respond(it.toDto()) }
                val through = studiedThrough(id, set) ?: return@post
                val catalog = practiceCatalog(study, catalogs, set) ?: return@post
                val review = start(id, set, catalog, chapter = null) { items, memory, today, random ->
                    chooseReview(items, memory, through, today, random)
                }
                call.respond(review.toDto())
            }

            /** Extra practice on one chapter, as often as they like. */
            post("/chapter") {
                val id = person()?.person?.id ?: return@post
                val set = seasons.currentStudySet()
                val chapter = receiveChapter(set) ?: return@post
                val catalog = practiceCatalog(study, catalogs, set) ?: return@post
                val session = start(id, set, catalog, chapter) { items, memory, today, random ->
                    chooseChapterPractice(items, memory, chapter, today, random)
                }
                call.respond(session.toDto())
            }

            post("/sessions/{sessionId}/answers") {
                val person = person()?.person ?: return@post
                val req = call.receive<PracticeAnswerRequest>()
                val session = practice.session(person.id, call.parameters["sessionId"].orEmpty())
                    ?: return@post call.respond(
                        HttpStatusCode.NotFound,
                        ApiError("session_not_found", "That practice isn't there any more"),
                    )
                // A review started before midnight may be finished after it.
                if (session.day < today() - 1) {
                    return@post call.respond(
                        HttpStatusCode.Conflict,
                        ApiError("session_expired", "That practice was from an earlier day. Start today's instead."),
                    )
                }
                if (req.index !in session.questions.indices || req.attempt !in 0 until MAX_PRACTICE_ATTEMPTS) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError("invalid_answer", "There's no such question or try"),
                    )
                }
                val outcome = practice.recordAnswer(
                    person.id, session.id, req.index, req.attempt, req.correct,
                    req.elapsedMs.coerceIn(0, MAX_ELAPSED_MS), person.division(seasons.current()), today(),
                )
                if (outcome == AnswerOutcome.OUT_OF_ORDER) {
                    return@post call.respond(
                        HttpStatusCode.Conflict,
                        ApiError("out_of_order", "An earlier try at that question hasn't arrived"),
                    )
                }
                val completed = practice.session(person.id, session.id)?.completed == true
                call.respond(PracticeAnswerResponse(completed, streak(person.id, seasons.currentStudySet())))
            }

            post("/find-the-verse") {
                val id = person()?.person?.id ?: return@post
                val set = seasons.currentStudySet()
                val through = studiedThrough(id, set) ?: return@post
                val catalog = practiceCatalog(study, catalogs, set) ?: return@post
                call.respond(catalog.findTheVerse(through, Random, QUOTATIONS_PER_RUN))
            }

            /** Saves a finished run. It touches neither what they remember nor the streak. */
            post("/find-the-verse/runs") {
                val person = person()?.person ?: return@post
                val req = call.receive<FindVerseRunRequest>()
                val set = seasons.currentStudySet()
                val catalog = practiceCatalog(study, catalogs, set) ?: return@post
                val keys = req.answers.map { it.questionKey }
                val valid = isUuid(req.runId) && keys.size in 1..QUOTATIONS_PER_RUN &&
                    keys.distinct().size == keys.size && keys.all(catalog::hasQuotation)
                if (!valid) {
                    return@post call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError("invalid_run", "A run holds 1 to $QUOTATIONS_PER_RUN different quotations"),
                    )
                }
                val answers = req.answers.map { it.copy(elapsedMs = it.elapsedMs.coerceIn(0, MAX_FINDING_MS)) }
                val run = VerseRun(
                    id = req.runId,
                    day = today(),
                    total = answers.size,
                    right = answers.count { it.correct },
                    elapsedMs = answers.sumOf { it.elapsedMs },
                )
                practice.addVerseRun(person.id, set.simpleName, run, person.division(seasons.current()), answers)
                call.respond(run.toDto())
            }

            get("/progress") {
                val id = person()?.person?.id ?: return@get
                val set = seasons.currentStudySet()
                val catalog = practiceCatalog(study, catalogs, set) ?: return@get
                val memory = practice.memory(id, set.simpleName)
                call.respond(
                    PracticeProgressDto(
                        chapters = set.chapterRefs.map { chapterProgress(it, catalog.items, memory).toDto() },
                        verseRuns = practice.verseRuns(id, set.simpleName).map { it.toDto() },
                    ),
                )
            }
        }
    }
}

/** The chapter in the request, if [set] has it; otherwise responds 400 and returns null. */
private suspend fun RoutingContext.receiveChapter(set: StudySet): ChapterRef? {
    val req = call.receive<ChapterDto>()
    val chapter = bookByCode(req.bookCode)?.let { book -> set.chapterRefs.find { it.book == book && it.chapter == req.chapter } }
    if (chapter == null) {
        call.respond(HttpStatusCode.BadRequest, ApiError("invalid_chapter", "That chapter isn't part of this season"))
    }
    return chapter
}

/** What can be asked about [set]; responds 503 or 502 and returns null when its text can't be had. */
private suspend fun RoutingContext.practiceCatalog(
    study: StudyDataRegistry?,
    catalogs: PracticeCatalogs,
    set: StudySet,
): PracticeCatalog? {
    val service = study?.forSet(set)?.takeIf { it.isConfigured }
    if (service == null) {
        call.respond(
            HttpStatusCode.ServiceUnavailable,
            ApiError("esv_unconfigured", "ESV service is not configured (set ESV_API_TOKEN)"),
        )
        return null
    }
    return try {
        catalogs.forService(service)
    } catch (e: EsvUpstreamException) {
        call.respond(HttpStatusCode.BadGateway, ApiError("esv_upstream", e.message ?: "ESV API error"))
        null
    }
}

private fun isUuid(text: String): Boolean = runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)

private fun ChapterRef.toDto() = ChapterDto(book.name, chapter)

private fun PracticeSession.toDto() = PracticeSessionDto(id, questions, answers, completed)

private fun ChapterProgress.toDto() = ChapterProgressDto(
    chapter.toDto(), percent, kinds.map { KindProgressDto(it.kind, it.strong, it.started, it.needed) },
)

private fun VerseRun.toDto() = VerseRunDto(LocalDate.ofEpochDay(day.toLong()).toString(), total, right, elapsedMs)
