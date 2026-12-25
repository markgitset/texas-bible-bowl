package net.markdrew.biblebowl.server

import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.DailyState
import net.markdrew.biblebowl.api.FindVerseQuestionDto
import net.markdrew.biblebowl.api.FindVerseRunRequest
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import net.markdrew.biblebowl.api.PracticeHomeDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeProgressDto
import net.markdrew.biblebowl.api.PracticeSessionDto
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.api.SubmitQuestionRequest
import net.markdrew.biblebowl.api.VerseAnswerDto
import net.markdrew.biblebowl.api.VerseRunDto
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.Round
import net.markdrew.biblebowl.server.data.VerseRun
import net.markdrew.biblebowl.server.esv.EsvPassageService
import net.markdrew.biblebowl.server.esv.InMemoryEsvCache
import net.markdrew.biblebowl.server.study.StudyDataService
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import net.markdrew.biblebowl.server.data.PracticeSession
import kotlin.test.assertNotNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The daily review, chapter practice and Progress. Invented text; "today" is whatever the test's clock says. */
class PracticeRoutesTest {

    private val study = inventedStudyService(
        "acts",
        InventedChapter("The Long Road" to listOf("A baker walked from Joppa to Lydda before winter.")),
        InventedChapter("The Storm" to listOf("The wind reached Antioch and shattered the windows.")),
        InventedChapter("The Harvest" to listOf("The farmers of Damascus sang loudly.")),
    )

    private val monday = LocalDate.of(2027, 1, 4)

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(LocalTime.of(hour, minute)).atZone(TBB_ZONE).toInstant()

    /** A signed-in adult who practices as themselves, at noon on [monday]. */
    private class Practicing(val world: PracticeWorld, val token: String, val id: String) {
        suspend fun get(path: String = "") = world.send(HttpMethod.Get, "/practice/people/$id$path", token)
        suspend inline fun <reified T : Any> put(path: String, body: T) = world.send(HttpMethod.Put, "/practice/people/$id$path", token, body)
        suspend fun post(path: String) = world.send(HttpMethod.Post, "/practice/people/$id$path", token)
        suspend inline fun <reified T : Any> post(path: String, body: T) = world.send(HttpMethod.Post, "/practice/people/$id$path", token, body)

        suspend fun home(): PracticeHomeDto = with(world) { get().ok() }
        suspend fun progress(): PracticeProgressDto = with(world) { get("/progress").ok() }
        suspend fun through(chapter: Int, book: String = "ACT") = put("/through", ChapterDto(book, chapter))
        suspend fun daily(): PracticeSessionDto = with(world) { post("/daily").ok() }
        suspend fun chapter(chapter: Int): PracticeSessionDto = with(world) { post("/chapter", ChapterDto("ACT", chapter)).ok() }
        suspend fun answer(session: PracticeSessionDto, index: Int, attempt: Int = 0, correct: Boolean = true, elapsedMs: Long = 1000) =
            post("/sessions/${session.id}/answers", PracticeAnswerRequest(index, attempt, correct, elapsedMs))
        /** Answers everything not answered yet, and returns the last response. */
        suspend fun finish(session: PracticeSessionDto): PracticeAnswerResponse = with(world) {
            session.questions.indices.filter { it !in session.answers }.map { answer(session, it).ok<PracticeAnswerResponse>() }.last()
        }
    }

    private fun practicing(
        studySet: String = "acts",
        service: StudyDataService = study,
        test: suspend Practicing.() -> Unit,
    ) = practiceTest(PracticeWorld(studySet = studySet, clock = MovingClock(at(monday, 12))), service) {
        val adult = token(account("a@tbb.org", "Alex Adult"))
        Practicing(this, adult, list(adult).people.single().id).test()
    }

    private suspend fun Practicing.refused(response: io.ktor.client.statement.HttpResponse) = with(world) { response.refused() }

    private fun Practicing.addDetail(prompt: String, chapter: Int = 1): String {
        val request = SubmitQuestionRequest(Round.FACT_FINDER, prompt, "a", listOf("Acts $chapter:1"), listOf("a", "b", "c"), "ACT", chapter)
        return world.questions.submit("author", null, request, Book.ACT).id.also { world.questions.setStatus(it, QuestionStatus.APPROVED) }
    }

    private fun Practicing.today() = LocalDate.ofInstant(world.clock.now, TBB_ZONE).toEpochDay().toInt()

    // --- what they've studied -------------------------------------------------------------

    @Test
    fun aReviewNeedsAStudiedChapterFirst() = practicing {
        assertNull(home().through)
        assertEquals(DailyState.NOT_STARTED, home().daily)
        assertEquals(HttpStatusCode.Conflict to "through_needed", refused(post("/daily")))
        with(world) { assertEquals(ChapterDto("ACT", 2), through(2).ok<PracticeHomeDto>().through) }
        assertEquals(ChapterDto("ACT", 2), home().through)
        assertTrue(daily().questions.isNotEmpty())
    }

    @Test
    fun aChapterOutsideTheSeasonIsRefused() = practicing {
        for ((book, chapter) in listOf("ACT" to 0, "ACT" to 29, "GEN" to 1, "nonsense" to 1)) {
            assertEquals(HttpStatusCode.BadRequest to "invalid_chapter", refused(through(chapter, book)), "$book $chapter")
            assertEquals(HttpStatusCode.BadRequest to "invalid_chapter", refused(post("/chapter", ChapterDto(book, chapter))))
        }
        assertNull(home().through)
    }

    @Test
    fun theReviewAsksOnlyAboutStudiedChapters() = practicing {
        through(1)
        assertTrue(daily().questions.flatMap { it.references }.none { it.startsWith("Acts 2") || it.startsWith("Acts 3") })
        world.clock.now += Duration.ofDays(1)
        through(3)
        assertTrue(daily().questions.flatMap { it.references }.any { it.startsWith("Acts 3") })
    }

    @Test
    fun correctingTheChapterReplacesAReviewNobodyHasStarted() = practicing {
        through(3) // a slip: they've only studied one
        val mistaken = daily()
        through(1)
        assertEquals(DailyState.NOT_STARTED, home().daily)
        val review = daily()
        assertNotEquals(mistaken.id, review.id)
        assertTrue(review.questions.flatMap { it.references }.none { it.startsWith("Acts 2") || it.startsWith("Acts 3") })
        through(1)
        assertEquals(review.id, daily().id, "nothing changed")
        answer(review, 0)
        through(3)
        assertEquals(review.id, daily().id, "work already done is kept")
    }

    @Test
    fun aDayAlreadyCountedStaysCountedWhenTheChapterMoves() = practicing {
        through(1)
        val empty = PracticeSession("empty", id, "acts", today(), null, emptyList(), emptyMap(), completed = true)
        world.practice.createSession(empty)
        through(2)
        assertEquals(DailyState.DONE to 1, home().let { it.daily to it.streak })
    }

    // --- the daily review -------------------------------------------------------------------

    @Test
    fun theSameDaysReviewComesBackAsItWasLeft() = practicing {
        through(3)
        val first = daily()
        answer(first, 0, correct = false)
        answer(first, 0, attempt = 1, correct = true)
        val again = daily()
        assertEquals(first.questions, again.questions)
        assertEquals(first.id to mapOf(0 to listOf(false, true)), again.id to again.answers)
        assertEquals(Triple(DailyState.IN_PROGRESS, 1, first.questions.size), home().let { Triple(it.daily, it.answered, it.total) })
        assertEquals(PracticeAnswerResponse(completed = true, streak = 1), finish(again))
        assertEquals(first.id to true, daily().let { it.id to it.completed })
        assertEquals(DailyState.DONE to 1, home().let { it.daily to it.streak })
    }

    @Test
    fun aReviewIsAtMostTwentyQuestions() = practicing {
        repeat(40) { addDetail("Question $it?") }
        through(3)
        assertEquals(20, daily().questions.size)
        assertEquals(20, chapter(1).questions.size)
    }

    @Test
    fun aQuestionTakesThreeTriesAtMost() = practicing {
        through(3)
        val review = daily()
        assertEquals(HttpStatusCode.Conflict to "out_of_order", refused(answer(review, 0, attempt = 1)))
        for (attempt in 0..2) assertEquals(HttpStatusCode.OK, answer(review, 0, attempt, correct = false).status)
        assertEquals(HttpStatusCode.BadRequest to "invalid_answer", refused(answer(review, 0, attempt = 3)))
        assertEquals(HttpStatusCode.BadRequest to "invalid_answer", refused(answer(review, 0, attempt = -1)))
        assertEquals(HttpStatusCode.BadRequest to "invalid_answer", refused(answer(review, review.questions.size)))
        assertEquals(HttpStatusCode.BadRequest to "invalid_answer", refused(answer(review, -1)))
    }

    @Test
    fun theSameAnswerSentTwiceCountsOnce() = practicing {
        through(3)
        val review = daily()
        val replies = List(2) { with(world) { answer(review, 0).ok<PracticeAnswerResponse>() } }
        assertEquals(replies[0], replies[1])
        val totals = world.practice.questionTotals("acts").single { it.questionKey == review.questions[0].questionKey }
        assertEquals(1 to 1, totals.asked to totals.right)
    }

    @Test
    fun timesAreKeptWithinReason() = practicing {
        through(3)
        val review = daily()
        answer(review, 0, elapsedMs = -5)
        answer(review, 1, elapsedMs = 3_600_000)
        val ms = world.practice.questionTotals("acts").associate { it.questionKey to it.totalMs }
        assertEquals(listOf(0L, 120_000L), review.questions.take(2).map { ms[it.questionKey] })
    }

    @Test
    fun answersUpdateWhatIsRemembered() = practicing {
        through(3)
        val review = daily()
        answer(review, 0, correct = true)
        answer(review, 1, correct = false)
        answer(review, 1, attempt = 1, correct = true)
        val memory = world.practice.memory(id, "acts")
        assertEquals(MemoryState(1, today() + 1), memory[review.questions[0].itemKey])
        assertEquals(MemoryState(0, today() + 1), memory[review.questions[1].itemKey], "only the first try counts")
    }

    @Test
    fun aHeadingIsTypedAfterTwoRight() = practicing {
        fun PracticeSessionDto.heading() = questions.single { it.kind == PracticeKind.HEADING }
        through(1)
        for (wait in listOf(0L, 1L)) {
            world.clock.now += Duration.ofDays(wait)
            val review = daily()
            assertTrue(review.heading().choices.isNotEmpty())
            finish(review)
        }
        world.clock.now += Duration.ofDays(2)
        val typed = daily().heading()
        assertEquals(emptyList<String>() to listOf(ChapterDto("ACT", 1)), typed.choices to typed.acceptedChapters)
    }

    @Test
    fun aReviewStartedBeforeMidnightCanBeFinishedAfter() = practicing {
        through(3)
        world.clock.now = at(monday, 23, 50)
        val late = daily()
        answer(late, 0)
        world.clock.now = at(monday.plusDays(1), 0, 10)
        assertEquals(PracticeAnswerResponse(completed = true, streak = 1), finish(late.copy(answers = mapOf(0 to listOf(true)))))
        assertEquals(DailyState.NOT_STARTED, home().daily)
        val next = daily()
        assertNotEquals(late.id, next.id)
        world.clock.now = at(monday.plusDays(3), 0, 10)
        assertEquals(HttpStatusCode.Conflict to "session_expired", refused(answer(next, 0)))
    }

    @Test
    fun daysRunOnTexasTime() = practicing {
        through(3)
        val review = daily()
        world.clock.now = at(monday, 23, 30) // already Tuesday in UTC
        assertEquals(review.id, daily().id)
        world.clock.now = at(monday.plusDays(1), 0, 1)
        assertNotEquals(review.id, daily().id)
    }

    @Test
    fun aDayWithNothingToAskStillCounts() = practicing {
        through(1)
        finish(daily())
        chapter(1).questions // everything there is has been seen, and none of it is due again today
        world.practice.memory(id, "acts").keys.also { assertTrue(it.isNotEmpty()) }
        // Get everything right until it all waits several days, then ask on a day when nothing is due.
        repeat(2) {
            world.clock.now += Duration.ofDays(it + 1L)
            finish(daily())
        }
        world.clock.now += Duration.ofDays(1)
        val streakBefore = home().streak
        val empty = daily()
        assertEquals(emptyList<Any>() to true, empty.questions to empty.completed)
        assertEquals(DailyState.DONE to streakBefore + 1, home().let { it.daily to it.streak })
    }

    @Test
    fun finishingAfterTheBookChangesStillCountsForThatBook() = practicing {
        through(3)
        val review = daily()
        world.seasons.update(world.season.copy(studySet = "moses"))
        assertEquals(PracticeAnswerResponse(completed = true, streak = 1), finish(review))
    }

    @Test
    fun theStreakIsWorkedOutOnlyWhenEverythingIsAnswered() = practicing {
        through(3)
        val review = daily()
        assertEquals(PracticeAnswerResponse(completed = false, streak = null), with(world) { answer(review, 0, correct = false).ok() })
        finish(review.copy(answers = mapOf(0 to listOf(false))))
        assertEquals(PracticeAnswerResponse(completed = true, streak = 1), with(world) { answer(review, 0, attempt = 1).ok() })
    }

    // --- chapter practice ----------------------------------------------------------------------

    @Test
    fun openingAChapterAgainAndAgainLeavesOnlyTheLast() = practicing {
        val ids = List(3) { chapter(2).id }
        assertEquals(listOf(false, false, true), ids.map { world.practice.session(id, it) != null })
        val used = chapter(1)
        answer(used, 0)
        chapter(1)
        assertNotNull(world.practice.session(id, used.id))
    }

    @Test
    fun chapterPracticeStaysInTheChapterAndOutOfTheStreak() = practicing {
        val practice = chapter(2)
        assertTrue(practice.questions.isNotEmpty())
        assertTrue(practice.questions.flatMap { it.references }.all { it.startsWith("Acts 2") })
        assertEquals(PracticeAnswerResponse(completed = true, streak = 0), finish(practice))
        assertEquals(DailyState.NOT_STARTED, home().daily)
        assertEquals(practice.questions.map { it.itemKey }.toSet(), world.practice.memory(id, "acts").keys)
    }

    // --- progress --------------------------------------------------------------------------------

    @Test
    fun progressShowsEveryChapterAndWhatIsStarted() = practicing {
        assertEquals((1..28).map { ChapterDto("ACT", it) }, progress().chapters.map { it.chapter })
        assertEquals(setOf(0), progress().chapters.map { it.percent }.toSet())
        finish(chapter(1))
        val heading = progress().chapters[0].kinds.first()
        assertEquals(listOf(PracticeKind.HEADING, 0, 1, 1), listOf(heading.kind, heading.strong, heading.started, heading.needed))
        for (day in listOf(1L, 2L)) { world.clock.now += Duration.ofDays(day); finish(chapter(1)) }
        assertEquals(100, progress().chapters[0].percent)
        assertEquals(0, progress().chapters[1].percent)
    }

    @Test
    fun progressCoversASetWithSeveralBooks() = practicing(studySet = "moses") {
        val chapters = progress().chapters.map { it.chapter }
        assertEquals(ChapterDto("EXO", 1) to ChapterDto("DEU", 34), chapters.first() to chapters.last())
        assertEquals(chapters.distinct(), chapters)
    }

    @Test
    fun progressListsFindTheVerseRunsNewestFirst() = practicing {
        for ((run, day) in listOf("one" to today() - 1, "two" to today())) {
            world.practice.addVerseRun(id, "acts", VerseRun(run, day, total = 10, right = 7, elapsedMs = 90_000), null, emptyList())
        }
        assertEquals(listOf("2027-01-04", "2027-01-03"), progress().verseRuns.map { it.date })
    }

    @Test
    fun aRejectedQuestionDisappearsFromReviewsAndProgress() = practicing {
        val detail = addDetail("Who walked?")
        suspend fun details() = progress().chapters[0].kinds.filter { it.kind == PracticeKind.DETAIL }
        assertEquals(1, details().single().needed)
        assertTrue(chapter(1).questions.any { it.itemKey == "D:$detail" })
        world.questions.setStatus(detail, QuestionStatus.REJECTED)
        assertEquals(emptyList(), details())
        assertTrue(chapter(1).questions.none { it.itemKey == "D:$detail" })
    }

    // --- Find the Verse ----------------------------------------------------------------------------

    /** Twelve verses in chapter 1 and one in chapter 2, all worded differently. */
    private val manyVerses = inventedStudyService(
        "acts",
        InventedChapter("The Long Road" to (1..12).map { "Baker number $it walked from Joppa carrying $it loaves of fresh bread." }),
        InventedChapter("The Storm" to listOf("The wind reached Antioch and shattered all of the windows.")),
    )

    private suspend fun Practicing.findTheVerse(): List<FindVerseQuestionDto> = with(world) { post("/find-the-verse").ok() }

    private suspend fun Practicing.saveRun(answers: List<VerseAnswerDto>, runId: String = UUID.randomUUID().toString()) =
        post("/find-the-verse/runs", FindVerseRunRequest(runId, answers))

    @Test
    fun findTheVerseAsksTenQuotationsFromStudiedChapters() = practicing(service = manyVerses) {
        assertEquals(HttpStatusCode.Conflict to "through_needed", refused(post("/find-the-verse")))
        through(1)
        val quotations = findTheVerse()
        assertEquals(10, quotations.map { it.verse }.toSet().size)
        assertEquals(setOf("ACT" to 1), quotations.map { it.bookCode to it.chapter }.toSet())
    }

    @Test
    fun aRunIsTotaledSavedOnceAndKeptApartFromTheReview() = practicing(service = manyVerses) {
        through(1)
        val answers = findTheVerse().mapIndexed { i, it -> VerseAnswerDto(it.questionKey, correct = i < 7, elapsedMs = 30_000) }
        val runId = UUID.randomUUID().toString()
        val replies = List(2) { with(world) { saveRun(answers, runId).ok<VerseRunDto>() } }
        assertEquals(List(2) { VerseRunDto("2027-01-04", total = 10, right = 7, elapsedMs = 300_000) }, replies)
        assertEquals(replies.take(1), progress().verseRuns)

        val totals = world.practice.questionTotals("acts")
        assertEquals(10, totals.size)
        assertEquals(setOf(1 to 0), totals.map { it.asked to it.firstAsked }.toSet(), "counted once, and never as a first try")
        assertTrue(world.practice.memory(id, "acts").isEmpty())
        assertEquals(DailyState.NOT_STARTED to 0, home().let { it.daily to it.streak })
    }

    @Test
    fun aRunHoldsOneToTenRealQuotations() = practicing(service = manyVerses) {
        through(1)
        val answers = findTheVerse().map { VerseAnswerDto(it.questionKey, true, 1000) }
        val bad = listOf(
            emptyList(),
            answers + VerseAnswerDto("V:44002001:0", true, 1000),
            listOf(answers[0], answers[0]),
            listOf(VerseAnswerDto("made up", true, 1000)),
        )
        for (run in bad) assertEquals(HttpStatusCode.BadRequest to "invalid_run", refused(saveRun(run)), "$run")
        assertEquals(HttpStatusCode.BadRequest to "invalid_run", refused(saveRun(answers, runId = "not-a-uuid")))
        assertEquals(emptyList(), progress().verseRuns)
        assertEquals(HttpStatusCode.OK, saveRun(answers.take(1)).status, "a study set may have fewer than ten")
    }

    @Test
    fun aRunsTimesAreKeptWithinReason() = practicing(service = manyVerses) {
        through(1)
        val (first, second) = findTheVerse()
        saveRun(listOf(VerseAnswerDto(first.questionKey, true, -9), VerseAnswerDto(second.questionKey, true, Long.MAX_VALUE)))
        assertEquals(600_000, progress().verseRuns.single().elapsedMs)
    }

    // --- who may see what ----------------------------------------------------------------------------

    @Test
    fun aChildsDeviceOpensOnlyTheirOwnPractice() = practiceTest(PracticeWorld(clock = MovingClock(at(monday, 12))), study) {
        val family = family()
        val sister = add(family.parentToken, "Ann Parent")
        val sam = Practicing(this, family.childToken, family.child.id)
        sam.through(3)
        val review = sam.daily()
        assertEquals("Sam", sam.home().person.firstName)
        assertEquals(1, Practicing(this, family.parentToken, family.child.id).home().total.coerceAtMost(1), "the parent sees it too")

        val ann = Practicing(this, family.childToken, sister.id)
        val notHers = HttpStatusCode.NotFound to "person_not_found"
        assertEquals(notHers, ann.get().refused())
        assertEquals(notHers, ann.get("/progress").refused())
        assertEquals(notHers, ann.through(1).refused())
        assertEquals(notHers, ann.post("/daily").refused())
        assertEquals(notHers, ann.post("/chapter", ChapterDto("ACT", 1)).refused())
        assertEquals(notHers, ann.answer(review, 0).refused())
        assertEquals(notHers, ann.post("/find-the-verse").refused())
        assertEquals(notHers, ann.post("/find-the-verse/runs", FindVerseRunRequest("x", emptyList())).refused())
        val parentAsAnn = Practicing(this, family.parentToken, sister.id)
        assertEquals(HttpStatusCode.NotFound to "session_not_found", parentAsAnn.answer(review, 0).refused(), "Sam's review isn't Ann's")
    }

    @Test
    fun withoutTheEsvPracticeIsUnavailable() {
        val service = StudyDataService(EsvPassageService(io.ktor.client.HttpClient(), InMemoryEsvCache(), token = null))
        practicing(service = service) {
            through(1)
            for (response in listOf(post("/daily"), post("/chapter", ChapterDto("ACT", 1)), get("/progress"), post("/find-the-verse"))) {
                assertEquals(HttpStatusCode.ServiceUnavailable to "esv_unconfigured", refused(response))
            }
            assertEquals(HttpStatusCode.OK, get().status, "the home page needs no text")
        }
    }

    // --- the next book ----------------------------------------------------------------------------------

    @Test
    fun sixtyDaysAfterTheBookChangesHistoryIsErased() = practicing {
        through(3)
        finish(daily())
        world.seasons.update(world.season.copy(studySet = "gen"))
        world.clock.now += Duration.ofDays(1)
        home() // the first request of a day looks for old practice; this one notices the change of book
        world.clock.now += Duration.ofDays(59)
        home()
        assertTrue(world.practice.memory(id, "acts").isNotEmpty())
        world.clock.now += Duration.ofDays(1)
        home()
        assertTrue(world.practice.memory(id, "acts").isEmpty())
        assertTrue(world.practice.questionTotals("acts").isNotEmpty(), "question totals have no names, and stay")
    }
}
