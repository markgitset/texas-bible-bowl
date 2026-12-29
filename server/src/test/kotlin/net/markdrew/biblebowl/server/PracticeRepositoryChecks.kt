package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.data.PracticeDevice
import net.markdrew.biblebowl.api.CreateCongregationRequest
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.Gender
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.ShirtSize
import net.markdrew.biblebowl.api.UpsertRosterEntryRequest
import net.markdrew.biblebowl.api.VerseAnswerDto
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.generation.review.ReviewItem
import net.markdrew.biblebowl.generation.review.chooseReview
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.server.data.AddMemberResult
import net.markdrew.biblebowl.server.data.AnswerOutcome.ALREADY_RECORDED
import net.markdrew.biblebowl.server.data.AnswerOutcome.EXPIRED
import net.markdrew.biblebowl.server.data.AnswerOutcome.NO_QUESTION
import net.markdrew.biblebowl.server.data.AnswerOutcome.NO_SESSION
import net.markdrew.biblebowl.server.data.AnswerOutcome.OUT_OF_ORDER
import net.markdrew.biblebowl.server.data.AnswerOutcome.RECORDED
import net.markdrew.biblebowl.server.data.CongregationRepository
import net.markdrew.biblebowl.server.data.CreateCongregationResult
import net.markdrew.biblebowl.server.data.GameResultLine
import net.markdrew.biblebowl.server.data.MergeResult
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.PersonClaimResult
import net.markdrew.biblebowl.server.data.PracticePins
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.PracticeSession
import net.markdrew.biblebowl.server.data.QuestionTotals
import net.markdrew.biblebowl.server.data.RegistrationRepository
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.data.VerseRun
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What practice storage promises, checked against both the in-memory and the Postgres versions. */
abstract class PracticeRepositoryChecks {

    class Stores(
        val practice: PracticeRepository,
        val pins: PracticePins,
        val users: UserRepository,
        val congregations: CongregationRepository,
        val registrations: RegistrationRepository,
        val people: PeopleRepository,
    )

    /** A clean set of stores, or null to skip (no database to test against). */
    protected abstract fun practiceStores(): Stores?

    private fun check(body: Stores.() -> Unit) {
        val stores = practiceStores() ?: run { println("Postgres not reachable — skipping"); return }
        stores.body()
    }

    private val acts = "acts"
    private val today = 500

    private fun ch(n: Int) = ChapterRef(Book.ACT, n)

    private fun Stores.parent(email: String = "parent@tbb.org"): String =
        users.create(email, "Parent", null, adult = true, passwordHash = "x", roles = emptyList()).id

    private fun Stores.child(name: String = "Sam", parentId: String = parent()): String =
        assertNotNull(people.addPerson(name, "2015-05-01", parentId)).id

    /** Everyone the parent manages besides themselves (Postgres gives each account a person of its own). */
    private fun Stores.childrenOf(parentId: String): List<String> =
        people.peopleManagedBy(parentId).map { it.person.id } - setOfNotNull(users.findById(parentId)?.personId)

    private fun question(n: Int) = PracticeQuestionDto(
        itemKey = "item$n", kind = PracticeKind.DETAIL, questionKey = "question$n", prompt = "Prompt $n?",
        choices = listOf("a", "b"), correctChoice = 1, answer = "b", references = listOf("Acts $n:1"),
    )

    private fun newSession(personId: String, day: Int = today, chapter: Int? = null, questions: Int = 2) = PracticeSession(
        id = UUID.randomUUID().toString(), personId = personId, studySet = acts, day = day,
        chapter = chapter?.let(::ch), questions = (1..questions).map(::question), answers = emptyMap(), completed = false,
    )

    private fun Stores.answer(
        session: PracticeSession, index: Int, correct: Boolean = true, attempt: Int = 0, ms: Long = 1000, on: Int = session.day,
    ) = practice.recordAnswer(session.personId, session.id, index, attempt, correct, ms, Division.JUNIOR, on).outcome

    /** A finished one-question daily review, the least that counts as having practiced. */
    private fun Stores.practiceOn(personId: String, day: Int = today) {
        answer(practice.createSession(newSession(personId, day, questions = 1)), 0)
    }

    private fun Stores.team(): Pair<String, String> {
        val coach = parent("coach-${UUID.randomUUID()}@tbb.org")
        val name = "Church ${UUID.randomUUID()}"
        val church = assertIs<CreateCongregationResult.Created>(
            congregations.create(CreateCongregationRequest(name, "Waco", state = "TX", mailingAddress = "1 Main St", zip = "76701"), coach),
        ).congregation
        return church.id to assertNotNull(registrations.addTeam(church.id, "2027", "Team A")).id
    }

    private fun Stores.addToTeam(teamId: String, name: String) = assertIs<AddMemberResult.Added>(
        registrations.addMember(teamId, UpsertRosterEntryRequest(name, "2015-05-01", ShirtSize.YM, Gender.MALE)),
    ).entry

    // --- what one person has done ---------------------------------------------

    @Test
    fun practiceReadsBackAsWritten() = check {
        val sam = child()
        assertNull(practice.studiedThrough(sam, acts))
        practice.setStudiedThrough(sam, acts, ch(9))
        practice.setStudiedThrough(sam, acts, ch(10))
        assertEquals(ch(10), practice.studiedThrough(sam, acts))
        assertNull(practice.studiedThrough(sam, "luke"))

        val daily = practice.createSession(newSession(sam))
        assertEquals(daily, practice.dailySession(sam, acts, today))
        assertEquals(daily, practice.session(sam, daily.id))
        assertNull(practice.dailySession(sam, acts, today + 1))
        val fromChapter = practice.createSession(newSession(sam, chapter = 3))
        assertEquals(ch(3), practice.session(sam, fromChapter.id)?.chapter)
        assertEquals(daily, practice.dailySession(sam, acts, today), "a chapter's practice isn't the daily review")

        assertEquals(emptyMap(), practice.memory(sam, acts))
        answer(daily, 0, correct = true)
        answer(daily, 1, correct = false)
        assertEquals(mapOf("item1" to MemoryState(1, today + 1), "item2" to MemoryState(0, today + 1)), practice.memory(sam, acts))
        assertEquals(mapOf(0 to listOf(true), 1 to listOf(false)), practice.session(sam, daily.id)?.answers)

        val older = VerseRun(UUID.randomUUID().toString(), today, 10, 7, 300_000)
        val newer = VerseRun(UUID.randomUUID().toString(), today + 1, 10, 9, 250_000)
        assertTrue(practice.addVerseRun(sam, acts, older, null, emptyList()))
        assertTrue(practice.addVerseRun(sam, acts, newer, null, emptyList()))
        val sameDay = VerseRun(UUID.randomUUID().toString(), today + 1, 10, 4, 200_000)
        assertTrue(practice.addVerseRun(sam, acts, sameDay, null, emptyList()))
        assertEquals(listOf(sameDay, newer, older), practice.verseRuns(sam, acts), "newest first, within a day too")
    }

    @Test
    fun oneChildNeverSeesAnothersPractice() = check {
        val parentId = parent()
        val sam = child("Sam", parentId)
        val ruth = child("Ruth", parentId)
        val session = practice.createSession(newSession(sam))
        answer(session, 0)
        assertNull(practice.session(ruth, session.id))
        assertNull(practice.dailySession(ruth, acts, today))
        assertEquals(NO_SESSION, practice.recordAnswer(ruth, session.id, 1, 0, true, 1000, null, today).outcome)
        assertEquals(emptyMap(), practice.memory(ruth, acts))
    }

    @Test
    fun aSecondDailyReviewForTheSameDayReturnsTheFirst() = check {
        val sam = child()
        val first = practice.createSession(newSession(sam))
        assertEquals(first, practice.createSession(newSession(sam, questions = 5)))
        val chapterOnce = practice.createSession(newSession(sam, chapter = 3))
        val chapterAgain = practice.createSession(newSession(sam, chapter = 3))
        assertTrue(chapterOnce.id != chapterAgain.id, "a chapter can be practiced as often as they like")
    }

    @Test
    fun anUntouchedChapterSessionGivesWayToTheNext() = check {
        val sam = child()
        val (daily, untouched, elsewhere) = listOf(null, 3, 4).map { practice.createSession(newSession(sam, chapter = it)) }
        val used = practice.createSession(newSession(sam, chapter = 3))
        answer(used, 0)
        val last = practice.createSession(newSession(sam, chapter = 3))
        assertNull(practice.session(sam, untouched.id))
        for (kept in listOf(daily, elsewhere, used, last)) assertNotNull(practice.session(sam, kept.id))
    }

    @Test
    fun aReviewIsDroppedOnlyBeforeItsFirstAnswer() = check {
        val sam = child()
        practice.dropUnstartedReview(sam, acts, today) // there is none
        val daily = practice.createSession(newSession(sam))
        practice.dropUnstartedReview(sam, acts, today + 1)
        assertEquals(daily, practice.dailySession(sam, acts, today))
        practice.dropUnstartedReview(sam, acts, today)
        assertNull(practice.dailySession(sam, acts, today))
        val started = practice.createSession(newSession(sam))
        answer(started, 0)
        practice.dropUnstartedReview(sam, acts, today)
        assertEquals(started.id, practice.dailySession(sam, acts, today)?.id)
    }

    @Test
    fun answeringTheLastQuestionReportsTheDaysPracticed() = check {
        val sam = child()
        practiceOn(sam, today - 1)
        val daily = practice.createSession(newSession(sam))
        fun answered(index: Int) = practice.recordAnswer(sam, daily.id, index, 0, true, 1000, null, today).completedDays
        assertNull(answered(0))
        assertEquals(setOf(today - 1, today), answered(1))
        assertEquals(setOf(today - 1, today), answered(1), "a resend gets the same reply")
    }

    @Test
    fun practiceCanMoveBetweenPeopleWhoStaySeparate() = check {
        val parentId = parent()
        val (from, to) = child("Sam", parentId) to child("Samuel", parentId)
        practiceOn(from)
        val device = practice.addDevice(parentId, from)
        people.movePractice(from, to)
        assertEquals(setOf(today), practice.completedDays(to, acts))
        assertFalse(practice.hasHistory(from))
        assertEquals(to, practice.device(device)?.personId)
        assertEquals(setOf(from, to), childrenOf(parentId).toSet())
    }

    @Test
    fun onlyTheFirstAnswerCountsTowardMemory() = check {
        val sam = child()
        val session = practice.createSession(newSession(sam))
        assertEquals(RECORDED, answer(session, 0, correct = false))
        assertEquals(RECORDED, answer(session, 0, correct = true, attempt = 1))
        assertEquals(MemoryState(0, today + 1), practice.memory(sam, acts)["item1"])
        assertEquals(listOf(false, true), practice.session(sam, session.id)?.answers?.get(0))
    }

    @Test
    fun theSameAnswerSentTwiceCountsOnce() = check {
        val sam = child()
        val session = practice.createSession(newSession(sam))
        assertEquals(RECORDED, answer(session, 0, correct = true))
        val (memory, totals) = practice.memory(sam, acts) to practice.questionTotals(acts)
        assertEquals(ALREADY_RECORDED, answer(session, 0, correct = false))
        assertEquals(memory, practice.memory(sam, acts))
        assertEquals(totals, practice.questionTotals(acts))
        assertEquals(mapOf(0 to listOf(true)), practice.session(sam, session.id)?.answers)
    }

    @Test
    fun answersMustComeInOrder() = check {
        val sam = child()
        val session = practice.createSession(newSession(sam))
        assertEquals(OUT_OF_ORDER, answer(session, 0, attempt = 1))
        assertEquals(RECORDED, answer(session, 0, correct = false))
        assertEquals(OUT_OF_ORDER, answer(session, 0, attempt = 2))
        assertEquals(NO_QUESTION, answer(session, 9))
        assertEquals(RECORDED, answer(session, 0, attempt = 1, correct = false, on = today + 1))
        assertEquals(RECORDED, answer(session, 0, attempt = 2, correct = false))
        assertEquals(NO_QUESTION, answer(session, 0, attempt = 3), "three tries at most")
        assertEquals(EXPIRED, answer(session, 1, on = today + 2))
        assertEquals(NO_SESSION, practice.recordAnswer(sam, "no such session", 0, 0, true, 1, null, today).outcome)
    }

    @Test
    fun aReviewIsCompleteWhenEveryQuestionHasAFirstAnswer() = check {
        val sam = child()
        val daily = practice.createSession(newSession(sam))
        answer(daily, 0, correct = false)
        answer(daily, 0, correct = true, attempt = 1)
        assertEquals(false, practice.session(sam, daily.id)?.completed)
        assertEquals(emptySet(), practice.completedDays(sam, acts))
        answer(daily, 1, correct = false)
        assertEquals(true, practice.session(sam, daily.id)?.completed)

        val fromChapter = practice.createSession(newSession(sam, day = today + 1, chapter = 3, questions = 1))
        answer(fromChapter, 0)
        assertEquals(true, practice.session(sam, fromChapter.id)?.completed)
        assertEquals(setOf(today), practice.completedDays(sam, acts), "only the daily review counts for the streak")
    }

    @Test
    fun requestsAtTheSameMomentCountOnce() = check {
        val sam = child()
        val created = atOnce { practice.createSession(newSession(sam)) }
        assertEquals(1, created.map { it.id }.distinct().size, "one daily review")
        val outcomes = atOnce { answer(created.first(), 0) }
        assertEquals(1, outcomes.count { it == RECORDED })
        assertEquals(MemoryState(1, today + 1), practice.memory(sam, acts)["item1"])
        assertEquals(1, practice.questionTotals(acts).single().asked)

        val run = VerseRun(UUID.randomUUID().toString(), today, 1, 1, 1000)
        val saved = atOnce { practice.addVerseRun(sam, acts, run, null, listOf(VerseAnswerDto("verse1", true, 1000))) }
        assertEquals(1, saved.count { it })

        val parentId = parent("pins@tbb.org")
        pins.set(parentId, "hash")
        assertEquals(5, atOnce(20) { pins.takeTry(parentId) }.count { it != null }, "a burst of guesses gets no extra tries")
    }

    private fun <T> atOnce(times: Int = 8, body: () -> T): List<T> {
        val threads = Executors.newFixedThreadPool(times)
        try {
            return threads.invokeAll(List(times) { Callable { body() } }).map { it.get() }
        } finally {
            threads.shutdown()
        }
    }

    // --- question totals --------------------------------------------------------

    @Test
    fun totalsKeepFirstTriesSeparate() = check {
        val parentId = parent()
        val sam = child("Sam", parentId)
        val ruth = child("Ruth", parentId)
        val first = practice.createSession(newSession(sam, questions = 1))
        answer(first, 0, correct = false, ms = 4000)
        answer(first, 0, correct = true, attempt = 1, ms = 2000)
        answer(practice.createSession(newSession(sam, day = today + 1, questions = 1)), 0, correct = true, ms = 1000)
        val ruths = practice.createSession(newSession(ruth, questions = 1))
        practice.recordAnswer(ruth, ruths.id, 0, 0, true, 3000, null, today)
        assertEquals(
            setOf(
                QuestionTotals("question1", Division.JUNIOR, asked = 3, right = 2, totalMs = 7000, firstAsked = 1, firstRight = 0, firstTotalMs = 4000),
                QuestionTotals("question1", null, asked = 1, right = 1, totalMs = 3000, firstAsked = 1, firstRight = 1, firstTotalMs = 3000),
            ),
            practice.questionTotals(acts).toSet(),
        )
    }

    @Test
    fun aVerseRunSentTwiceCountsOnce() = check {
        val sam = child()
        val run = VerseRun(UUID.randomUUID().toString(), today, 2, 1, 60_000)
        val answers = listOf(VerseAnswerDto("verse1", true, 20_000), VerseAnswerDto("verse2", false, 40_000))
        assertTrue(practice.addVerseRun(sam, acts, run, Division.ELEMENTARY, answers))
        assertFalse(practice.addVerseRun(sam, acts, run, Division.ELEMENTARY, answers))
        assertEquals(listOf(run), practice.verseRuns(sam, acts))
        assertEquals(mapOf("verse1" to 1, "verse2" to 1), practice.questionTotals(acts).associate { it.questionKey to it.asked })
        assertEquals(emptyMap(), practice.memory(sam, acts), "looking something up isn't remembering it")
        assertTrue(practice.hasHistory(sam))
    }

    // --- joining two records of the same person ---------------------------------

    @Test
    fun mergingKeepsTheBestOfBoth() = check {
        val parentId = parent()
        val keep = child("Sam", parentId)
        val merge = child("Samuel", parentId)
        // item1: keep reaches level 2, merge level 1. item2: both level 1, merge due a day later.
        practiceOn(keep, today)
        practiceOn(keep, today + 1)
        answer(practice.createSession(newSession(merge, today + 1)), 0)
        answer(practice.createSession(newSession(keep, today + 2, chapter = 1)), 1)
        answer(practice.createSession(newSession(merge, today + 3, chapter = 1)), 1)
        practice.setStudiedThrough(keep, acts, ch(5))
        practice.setStudiedThrough(merge, acts, ch(9))
        practice.addVerseRun(keep, acts, VerseRun("run-keep", today, 10, 5, 1), null, emptyList())
        practice.addVerseRun(merge, acts, VerseRun("run-merge", today + 1, 10, 6, 1), null, emptyList())

        practice.merge(keep, merge)

        assertEquals(mapOf("item1" to MemoryState(2, today + 3), "item2" to MemoryState(1, today + 4)), practice.memory(keep, acts))
        assertEquals(ch(9), practice.studiedThrough(keep, acts))
        assertEquals(listOf("run-merge", "run-keep"), practice.verseRuns(keep, acts).map { it.id })
        assertFalse(practice.hasHistory(merge))
    }

    @Test
    fun mergingKeepsTheFinishedReviewWhenBothHaveOne() = check {
        val parentId = parent()
        val keep = child("Sam", parentId)
        val merge = child("Samuel", parentId)
        practice.createSession(newSession(keep, today))
        practiceOn(merge, today)
        practiceOn(keep, today + 1)
        practice.createSession(newSession(merge, today + 1))
        practiceOn(merge, today + 2)
        practice.merge(keep, merge)
        assertEquals(setOf(today, today + 1, today + 2), practice.completedDays(keep, acts))
        assertNull(practice.dailySession(merge, acts, today))
    }

    // --- erasing after the season -----------------------------------------------

    @Test
    fun practiceIsErasedSixtyDaysAfterTheBookChanges() = check {
        val sam = child()
        practiceOn(sam)
        practice.setStudiedThrough(sam, acts, ch(5))
        practice.addVerseRun(sam, acts, VerseRun("run", today, 1, 1, 1), null, emptyList())
        val totals = practice.questionTotals(acts)

        assertEquals(0, practice.eraseRetired(currentStudySet = "luke", today = 600), "the change only starts the clock")
        assertEquals(0, practice.eraseRetired("luke", 659))
        assertTrue(practice.memory(sam, acts).isNotEmpty())
        assertEquals(1, practice.eraseRetired("luke", 660))
        assertFalse(practice.hasHistory(sam))
        assertEquals(emptyMap(), practice.memory(sam, acts))
        assertEquals(emptySet(), practice.completedDays(sam, acts))
        assertEquals(emptyList(), practice.verseRuns(sam, acts))
        assertNull(practice.studiedThrough(sam, acts))
        assertEquals(totals, practice.questionTotals(acts), "totals name nobody, so they stay")
    }

    @Test
    fun changingTheBookBackInTimeKeepsPractice() = check {
        val sam = child()
        practiceOn(sam)
        practice.eraseRetired("luke", 600)
        practice.eraseRetired(acts, 630)
        assertEquals(0, practice.eraseRetired(acts, 700))
        assertEquals(0, practice.eraseRetired("luke", 701), "the clock starts over")
        assertTrue(practice.hasHistory(sam))
    }

    // --- live games ---------------------------------------------------------------

    private fun Stores.inAGame(
        personId: String, n: Int, correct: Boolean, on: Int = today, solo: Boolean = true, division: Division? = Division.JUNIOR,
    ) = assertTrue(practice.recordGameAnswer(personId, acts, GameResultLine("item$n", "question$n", correct, 1000), division, on, solo))

    @Test
    fun aMissInAGameIsDueTomorrow() = check {
        val sam = child()
        practiceOn(sam)
        inAGame(sam, 1, correct = false)
        inAGame(sam, 2, correct = false)
        val dueTomorrow = MemoryState(0, today + 1)
        assertEquals(mapOf("item1" to dueTomorrow, "item2" to dueTomorrow), practice.memory(sam, acts))
    }

    @Test
    fun aRightAnswerInAGameMovesUpOnlyWhatIsDue() = check {
        val sam = child()
        inAGame(sam, 1, correct = true)
        assertEquals(MemoryState(1, today + 1), practice.memory(sam, acts)["item1"])
        inAGame(sam, 1, correct = true)
        assertEquals(MemoryState(1, today + 1), practice.memory(sam, acts)["item1"], "the same day proves little")
        inAGame(sam, 1, correct = true, on = today + 1)
        assertEquals(MemoryState(2, today + 3), practice.memory(sam, acts)["item1"])
    }

    @Test
    fun aMissFromAChapterNotOpenedYetWaits() = check {
        val sam = child()
        inAGame(sam, 5, correct = false)
        val items = listOf(ReviewItem("item1", PracticeKind.DETAIL, listOf(ch(1))), ReviewItem("item5", PracticeKind.DETAIL, listOf(ch(5))))
        fun reviewThrough(n: Int) =
            chooseReview(items, practice.memory(sam, acts), ch(n), today + 1, Random(0)).map { it.key }.toSet()
        assertEquals(setOf("item1"), reviewThrough(4))
        assertEquals(setOf("item1", "item5"), reviewThrough(5))
    }

    @Test
    fun onlySoloGameAnswersReachTheTotals() = check {
        val sam = child()
        inAGame(sam, 1, correct = false, solo = false)
        assertEquals(emptyList(), practice.questionTotals(acts))
        inAGame(sam, 1, correct = true)
        inAGame(sam, 2, correct = true)
        assertEquals(
            setOf(
                QuestionTotals("question1", Division.JUNIOR, 1, 1, 1000, 0, 0, 0), // Sam had met it on a team
                QuestionTotals("question2", Division.JUNIOR, 1, 1, 1000, 1, 1, 1000),
            ),
            practice.questionTotals(acts).toSet(),
        )
    }

    @Test
    fun aGameNeverTouchesTheStreak() = check {
        val sam = child()
        val review = practice.createSession(newSession(sam))
        inAGame(sam, 1, correct = true)
        inAGame(sam, 2, correct = true)
        assertEquals(emptySet(), practice.completedDays(sam, acts))
        assertEquals(review, practice.dailySession(sam, acts, today))
    }

    @Test
    fun aShareOutlivesARetiredBookButNotAnErasure() = check {
        val sam = child()
        assertNull(practice.expectedShare(sam))
        practiceOn(sam)
        assertTrue(practice.moveExpectedShare(sam, from = null, to = 60))
        assertTrue(practice.moveExpectedShare(sam, from = 60, to = 65))
        assertFalse(practice.moveExpectedShare(sam, from = 60, to = 70), "it has moved since")
        assertFalse(practice.moveExpectedShare(sam, from = null, to = 70), "it isn't their first")
        practice.eraseRetired("luke", 600)
        assertEquals(1, practice.eraseRetired("luke", 660))
        assertEquals(65, practice.expectedShare(sam))
        assertTrue(practice.hasHistory(sam))
        practice.erase(sam)
        assertFalse(practice.moveExpectedShare(sam, from = 65, to = 70), "it was erased")
        assertNull(practice.expectedShare(sam))
        assertFalse(practice.hasHistory(sam))
    }

    @Test
    fun mergingKeepsTheKeptPersonsShare() = check {
        val parentId = parent()
        val (keep, merge, third) = listOf("Sam", "Samuel", "Sammy").map { child(it, parentId) }
        practice.moveExpectedShare(merge, from = null, to = 80)
        practice.merge(keep, merge)
        assertEquals(80, practice.expectedShare(keep))
        assertNull(practice.expectedShare(merge))
        practice.moveExpectedShare(third, from = null, to = 50)
        practice.merge(keep, third)
        assertEquals(80, practice.expectedShare(keep))
        assertFalse(practice.hasHistory(third))
    }

    @Test
    fun rosterRemovalKeepsAChildWhoHasPlayed() = check {
        val (_, teamId) = team()
        val entry = addToTeam(teamId, "Sam")
        val samId = assertNotNull(registrations.contestantIdForMember(entry.id))
        val played = child()
        practice.moveExpectedShare(played, from = null, to = 70)
        practice.merge(samId, played)
        assertTrue(registrations.deleteMember(entry.id))
        assertNotNull(people.personWithParticipations(samId))
        assertEquals(70, practice.expectedShare(samId))
    }

    // --- people -----------------------------------------------------------------

    @Test
    fun anAddedChildBelongsToTheirParent() = check {
        val parentId = parent()
        val sam = assertNotNull(people.addPerson("  Sam  ", "2015-05-01", parentId))
        assertEquals("Sam", sam.name)
        assertEquals("2015-05-01", sam.birthdate)
        assertFalse(sam.isAdult)
        assertEquals(listOf(sam.id), childrenOf(parentId))
    }

    @Test
    fun rosterRemovalKeepsAPracticingChild() = check {
        val (_, teamId) = team()
        val parentId = parent()
        val practicing = addToTeam(teamId, "Sam")
        val notPracticing = addToTeam(teamId, "Ruth")
        val samId = assertIs<PersonClaimResult.Claimed>(people.claimPerson(practicing.claimCode, parentId)).person.id
        val ruthId = assertNotNull(registrations.contestantIdForMember(notPracticing.id))
        practiceOn(samId)

        assertTrue(registrations.deleteMember(practicing.id))
        assertTrue(registrations.deleteMember(notPracticing.id))

        assertEquals(listOf(samId), childrenOf(parentId))
        assertEquals(setOf(today), practice.completedDays(samId, acts))
        assertNull(people.personWithParticipations(ruthId), "someone who never practiced is still cleaned up")
    }

    @Test
    fun rosterRemovalKeepsAChildTheirParentManages() = check {
        val (_, teamId) = team()
        val parentId = parent()
        val rostered = addToTeam(teamId, "Sam")
        val samId = assertIs<PersonClaimResult.Claimed>(people.claimPerson(rostered.claimCode, parentId)).person.id
        assertTrue(registrations.deleteMember(rostered.id))
        assertEquals(listOf(samId), childrenOf(parentId), "a coach can't take a child off their parent's account")
    }

    @Test
    fun aCoachRenamingAChildLeavesTheirPracticeWithTheParent() = check {
        val (_, teamId) = team()
        val parentId = parent()
        val rostered = addToTeam(teamId, "Jon")
        val jonId = assertIs<PersonClaimResult.Claimed>(people.claimPerson(rostered.claimCode, parentId)).person.id
        practiceOn(jonId)
        registrations.updateMember(rostered.id, UpsertRosterEntryRequest("John", "2015-05-01", ShirtSize.YM, Gender.MALE))
        assertEquals(listOf(jonId), childrenOf(parentId))
        assertEquals(setOf(today), practice.completedDays(jonId, acts))
    }

    @Test
    fun releasingAnAccountErasesPracticeForEveryoneOnIt() = check {
        val (_, teamId) = team()
        val parentId = parent()
        val rostered = addToTeam(teamId, "Sam")
        val samId = assertIs<PersonClaimResult.Claimed>(people.claimPerson(rostered.claimCode, parentId)).person.id
        val ruthId = child("Ruth", parentId)
        practiceOn(samId)
        practiceOn(ruthId)

        people.releaseAccount(parentId)

        assertNotNull(people.personWithParticipations(samId), "the event keeps its record")
        assertNull(people.personWithParticipations(ruthId))
        assertFalse(practice.hasHistory(samId))
        assertFalse(practice.hasHistory(ruthId))
    }

    @Test
    fun mergingPeopleMovesPracticeAndARefusedMergeMovesNothing() = check {
        val (_, teamId) = team()
        val parentId = parent()
        val rosteredId = assertNotNull(registrations.contestantIdForMember(addToTeam(teamId, "Sam").id))
        val homeId = child("Samuel", parentId)
        practiceOn(homeId)
        assertIs<MergeResult.Merged>(people.mergePeople(rosteredId, homeId))
        assertEquals(setOf(today), practice.completedDays(rosteredId, acts))
        assertEquals(listOf(rosteredId), childrenOf(parentId))

        val otherId = assertNotNull(registrations.contestantIdForMember(addToTeam(teamId, "Dan").id))
        practiceOn(otherId, today + 1)
        assertIs<MergeResult.SeasonConflict>(people.mergePeople(rosteredId, otherId))
        assertEquals(setOf(today), practice.completedDays(rosteredId, acts))
        assertEquals(setOf(today + 1), practice.completedDays(otherId, acts))
    }

    @Test
    fun aDeviceFollowsItsPersonAndIsSignedOutWithTheAccount() = check {
        val parentId = parent()
        val otherId = parent("other@tbb.org")
        val (sam, samuel) = child("Sam", parentId) to child("Samuel", parentId)
        val device = practice.addDevice(parentId, samuel)
        val others = practice.addDevice(otherId, child("Ann", otherId))
        assertEquals(PracticeDevice(parentId, samuel), practice.device(device))
        people.mergePeople(sam, samuel)
        assertEquals(PracticeDevice(parentId, sam), practice.device(device))
        practice.erase(sam)
        assertEquals(PracticeDevice(parentId, sam), practice.device(device), "erasing practice signs nobody out")

        val second = practice.addDevice(parentId, sam)
        practice.removeDevice(device)
        assertEquals(null to PracticeDevice(parentId, sam), practice.device(device) to practice.device(second))
        practice.removeDevicesOf(parentId)
        assertNull(practice.device(second))
        assertNotNull(practice.device(others))
    }

    @Test
    fun anAccountManagesOnlyItsOwnPeople() = check {
        val parentId = parent()
        val sam = child("Sam", parentId)
        assertTrue(people.manages(parentId, sam))
        assertFalse(people.manages(parent("other@tbb.org"), sam))
        assertFalse(people.manages(parentId, "nobody"))
    }

    @Test
    fun onlySomeoneOnNoRegistrationCanBeRemoved() = check {
        val (_, teamId) = team()
        val rosteredId = assertNotNull(registrations.contestantIdForMember(addToTeam(teamId, "Sam").id))
        practiceOn(rosteredId)
        assertFalse(people.removePerson(rosteredId))
        assertTrue(practice.hasHistory(rosteredId))

        val homeId = child("Ruth")
        practiceOn(homeId)
        assertTrue(people.removePerson(homeId))
        assertNull(people.personWithParticipations(homeId))
        assertFalse(practice.hasHistory(homeId))
        assertFalse(people.removePerson(homeId), "already gone")
    }

    // --- the switching PIN --------------------------------------------------------

    @Test
    fun fiveWrongPinsLockItUntilThePasswordIsUsed() = check {
        val parentId = parent()
        assertFalse(pins.hasPin(parentId))
        assertNull(pins.takeTry(parentId), "no PIN set")
        pins.set(parentId, "hash")
        assertTrue(pins.hasPin(parentId))
        repeat(5) { assertEquals("hash", pins.takeTry(parentId)) }
        assertNull(pins.takeTry(parentId), "the sixth try is refused")
        pins.clearFailures(parentId)
        assertEquals("hash", pins.takeTry(parentId))

        repeat(5) { pins.takeTry(parentId) }
        pins.set(parentId, "new hash")
        assertEquals("new hash", pins.takeTry(parentId), "choosing a new PIN starts over")
    }
}
