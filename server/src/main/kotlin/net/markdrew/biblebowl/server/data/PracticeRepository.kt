package net.markdrew.biblebowl.server.data

import java.util.UUID
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.MAX_PRACTICE_ATTEMPTS
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.VerseAnswerDto
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.generation.review.afterAnswer
import net.markdrew.biblebowl.model.ChapterRef

/** How long a person's practice is kept once the app has moved on to another book. */
const val RETIRED_PRACTICE_DAYS = 60

/**
 * What the people store must know about practice, since it is the one that joins and removes people.
 * Called inside that store's own transaction or lock.
 */
interface PersonHistory {
    fun hasHistory(personId: String): Boolean
    /** Moves everything [mergeId] has done to [keepId], keeping the better of the two where they overlap. */
    fun merge(keepId: String, mergeId: String)
    fun erase(personId: String)

    object None : PersonHistory {
        override fun hasHistory(personId: String) = false
        override fun merge(keepId: String, mergeId: String) {}
        override fun erase(personId: String) {}
    }
}

/** A child's own device: it practices as [personId], for as long as they belong to the account [userId]. */
data class PracticeDevice(val userId: String, val personId: String)

/**
 * A set of questions one person was given on [day]. A null [chapter] is the daily review; otherwise it's extra
 * practice on that chapter. [answers] holds right or wrong for each try at a question, by its index.
 */
data class PracticeSession(
    val id: String,
    val personId: String,
    val studySet: String,
    val day: Int,
    val chapter: ChapterRef?,
    val questions: List<PracticeQuestionDto>,
    val answers: Map<Int, List<Boolean>>,
    val completed: Boolean,
)

/** What stands in the way of recording try number [attempt] at question [index] on [today], or null if nothing does. */
internal fun PracticeSession.refusal(index: Int, attempt: Int, today: Int): AnswerOutcome? {
    val tries = answers[index].orEmpty().size
    return when {
        // A review started before midnight may be finished after it.
        day < today - 1 -> AnswerOutcome.EXPIRED
        index !in questions.indices || attempt !in 0 until MAX_PRACTICE_ATTEMPTS -> AnswerOutcome.NO_QUESTION
        attempt < tries -> AnswerOutcome.ALREADY_RECORDED
        attempt > tries -> AnswerOutcome.OUT_OF_ORDER
        else -> null
    }
}

/** One question's totals for one division (null = unknown). The first* totals count only people's first tries. */
data class QuestionTotals(
    val questionKey: String,
    val division: Division?,
    val asked: Int,
    val right: Int,
    val totalMs: Long,
    val firstAsked: Int,
    val firstRight: Int,
    val firstTotalMs: Long,
)

/** A finished Find the Verse run. */
data class VerseRun(val id: String, val day: Int, val total: Int, val right: Int, val elapsedMs: Long)

enum class AnswerOutcome {
    RECORDED,
    /** That try was already saved: a resend after a lost connection. Nothing changed. */
    ALREADY_RECORDED,
    /** An earlier try at that question hasn't arrived. Nothing changed. */
    OUT_OF_ORDER,
    /** The person has no such session. */
    NO_SESSION,
    /** The session is from too many days ago. */
    EXPIRED,
    /** The session has no such question, or nobody gets that many tries. */
    NO_QUESTION,
}

/** One answer in a live game. */
class GameResultLine(val itemKey: String, val questionKey: String, val correct: Boolean, val elapsedMs: Long)

/** [completedDays] is every day the person has finished a review for that book, once this session is finished. */
class AnswerResult(val outcome: AnswerOutcome, val completedDays: Set<Int>? = null)

/** What each person has practiced, by study set. Days are epoch days, always passed in. */
interface PracticeRepository : PersonHistory {
    /** Signs a new device in as [personId], for the account [userId], and returns the device's id. */
    fun addDevice(userId: String, personId: String): String
    /** Null when there's no such device, or it has been signed out. After a merge it names the person who was kept. */
    fun device(id: String): PracticeDevice?
    fun removeDevice(id: String)
    fun removeDevicesOf(userId: String)

    fun studiedThrough(personId: String, studySet: String): ChapterRef?
    fun setStudiedThrough(personId: String, studySet: String, through: ChapterRef)

    /** Every item the person has ever answered, by item key. */
    fun memory(personId: String, studySet: String): Map<String, MemoryState>

    fun dailySession(personId: String, studySet: String, day: Int): PracticeSession?
    /** Forgets [day]'s review if it has questions and none has been answered. */
    fun dropUnstartedReview(personId: String, studySet: String, day: Int)
    /** Null when there's no such session, or it's someone else's. */
    fun session(personId: String, sessionId: String): PracticeSession?
    /**
     * Saves [session] and returns it, unless that day already has a daily review: then that one is returned.
     * Practice on a chapter replaces any earlier one on that chapter that nobody answered.
     */
    fun createSession(session: PracticeSession): PracticeSession
    /**
     * Records try number [attempt] (from 0) at question [index]. The first try updates the person's memory as of
     * [today]; every try adds to the question's totals.
     */
    fun recordAnswer(
        personId: String,
        sessionId: String,
        index: Int,
        attempt: Int,
        correct: Boolean,
        elapsedMs: Long,
        division: Division?,
        today: Int,
    ): AnswerResult
    /**
     * Records an answer from a live game: the person's memory moves as it would in a review as of [today], and with
     * [countInTotals] the question's totals do too. False, changing nothing, when no account has that person any more.
     */
    fun recordGameAnswer(
        personId: String,
        studySet: String,
        line: GameResultLine,
        division: Division?,
        today: Int,
        countInTotals: Boolean,
    ): Boolean

    /** The percentage of a live game's questions this person is expected to get right; null before their first. */
    fun expectedShare(personId: String): Int?
    /**
     * Moves it, and keeps it from one season to the next. False, changing nothing, when it is no longer [from], since it
     * may have been erased during the game, or when no account has that person any more.
     */
    fun moveExpectedShare(personId: String, from: Int?, to: Int): Boolean

    /** The days with a finished daily review. */
    fun completedDays(personId: String, studySet: String): Set<Int>

    /** False when that run was already saved. */
    fun addVerseRun(
        personId: String,
        studySet: String,
        run: VerseRun,
        division: Division?,
        answers: List<VerseAnswerDto>,
    ): Boolean
    /** Newest first. */
    fun verseRuns(personId: String, studySet: String): List<VerseRun>

    fun questionTotals(studySet: String): List<QuestionTotals>

    /**
     * Notes on [today] which people's practice is for a book other than [currentStudySet], and erases what has been
     * that way for [RETIRED_PRACTICE_DAYS]. Question totals stay. Returns how many people had something erased.
     */
    fun eraseRetired(currentStudySet: String, today: Int): Int
}

/** The better known of two memories of the same item; on a tie, the one that can wait longer. */
internal fun strongerOf(a: MemoryState, b: MemoryState): MemoryState = maxOf(a, b, compareBy({ it.level }, { it.dueDay }))

internal fun laterOf(a: ChapterRef?, b: ChapterRef?): ChapterRef? = listOfNotNull(a, b).maxOrNull()

/** Merged practice is retired only if both halves were, and then from the later day. */
internal fun mergedRetiredDay(a: Int?, b: Int?): Int? = if (a == null || b == null) null else maxOf(a, b)

/** In-memory storage for tests and local development without a database. */
class InMemoryPracticeRepository : PracticeRepository {

    private data class Owner(val personId: String, val studySet: String)
    private data class Settings(val through: ChapterRef? = null, val retiredDay: Int? = null)
    private data class StatsKey(val studySet: String, val questionKey: String, val division: Division?)

    private val lock = Any()
    private val settings = mutableMapOf<Owner, Settings>()
    private val memories = mutableMapOf<Owner, MutableMap<String, MemoryState>>()
    private val sessions = linkedMapOf<String, PracticeSession>()
    private val runs = linkedMapOf<String, Pair<Owner, VerseRun>>()
    private val stats = mutableMapOf<StatsKey, QuestionTotals>()
    private val devices = mutableMapOf<String, PracticeDevice>()
    private val shares = mutableMapOf<String, Int>()

    override fun addDevice(userId: String, personId: String): String = synchronized(lock) {
        UUID.randomUUID().toString().also { devices[it] = PracticeDevice(userId, personId) }
    }

    override fun device(id: String): PracticeDevice? = synchronized(lock) { devices[id] }

    override fun removeDevice(id: String): Unit = synchronized(lock) { devices.remove(id) }

    override fun removeDevicesOf(userId: String): Unit =
        synchronized(lock) { devices.values.removeIf { it.userId == userId } }

    private val PracticeSession.owner get() = Owner(personId, studySet)

    override fun studiedThrough(personId: String, studySet: String): ChapterRef? =
        synchronized(lock) { settings[Owner(personId, studySet)]?.through }

    override fun setStudiedThrough(personId: String, studySet: String, through: ChapterRef): Unit = synchronized(lock) {
        val owner = Owner(personId, studySet)
        settings[owner] = (settings[owner] ?: Settings()).copy(through = through)
    }

    override fun memory(personId: String, studySet: String): Map<String, MemoryState> =
        synchronized(lock) { memories[Owner(personId, studySet)]?.toMap().orEmpty() }

    override fun dailySession(personId: String, studySet: String, day: Int): PracticeSession? = synchronized(lock) {
        sessions.values.firstOrNull { it.owner == Owner(personId, studySet) && it.day == day && it.chapter == null }
    }

    override fun dropUnstartedReview(personId: String, studySet: String, day: Int): Unit = synchronized(lock) {
        val review = dailySession(personId, studySet, day) ?: return
        if (review.answers.isEmpty() && !review.completed) sessions.remove(review.id)
    }

    override fun session(personId: String, sessionId: String): PracticeSession? =
        synchronized(lock) { sessions[sessionId]?.takeIf { it.personId == personId } }

    override fun createSession(session: PracticeSession): PracticeSession = synchronized(lock) {
        if (session.chapter == null) dailySession(session.personId, session.studySet, session.day)?.let { return it }
        settings.getOrPut(session.owner) { Settings() }
        if (session.chapter != null) {
            sessions.values.removeIf { it.owner == session.owner && it.chapter == session.chapter && it.answers.isEmpty() }
        }
        sessions[session.id] = session
        session
    }

    override fun recordAnswer(
        personId: String,
        sessionId: String,
        index: Int,
        attempt: Int,
        correct: Boolean,
        elapsedMs: Long,
        division: Division?,
        today: Int,
    ): AnswerResult = synchronized(lock) {
        val session = session(personId, sessionId) ?: return AnswerResult(AnswerOutcome.NO_SESSION)
        fun daysOnceDone(done: Boolean) = if (done) completedDays(personId, session.studySet) else null
        session.refusal(index, attempt, today)?.let { return AnswerResult(it, daysOnceDone(session.completed)) }

        val question = session.questions[index]
        val answers = session.answers + (index to session.answers[index].orEmpty() + correct)
        val completed = answers.size == session.questions.size
        sessions[sessionId] = session.copy(answers = answers, completed = completed)
        val firstEver = attempt == 0 && remember(session.owner, question.itemKey, correct, today)
        addToTotals(session.studySet, question.questionKey, division, correct, elapsedMs, firstEver)
        AnswerResult(AnswerOutcome.RECORDED, daysOnceDone(completed))
    }

    override fun recordGameAnswer(
        personId: String,
        studySet: String,
        line: GameResultLine,
        division: Division?,
        today: Int,
        countInTotals: Boolean,
    ): Boolean = synchronized(lock) {
        val owner = Owner(personId, studySet)
        settings.getOrPut(owner) { Settings() }
        val firstEver = remember(owner, line.itemKey, line.correct, today)
        if (countInTotals) addToTotals(studySet, line.questionKey, division, line.correct, line.elapsedMs, firstEver)
        true
    }

    override fun expectedShare(personId: String): Int? = synchronized(lock) { shares[personId] }

    override fun moveExpectedShare(personId: String, from: Int?, to: Int): Boolean = synchronized(lock) {
        if (shares[personId] != from) return false
        shares[personId] = to
        true
    }

    /** Updates what the person knows of [key]. True when they had never answered it before. */
    private fun remember(owner: Owner, key: String, correct: Boolean, today: Int): Boolean {
        val memory = memories.getOrPut(owner) { mutableMapOf() }
        val before = memory[key]
        memory[key] = before.afterAnswer(correct, today)
        return before == null
    }

    private fun addToTotals(studySet: String, key: String, division: Division?, correct: Boolean, ms: Long, first: Boolean) {
        val right = if (correct) 1 else 0
        stats.compute(StatsKey(studySet, key, division)) { _, old ->
            val was = old ?: QuestionTotals(key, division, 0, 0, 0, 0, 0, 0)
            val asked = was.copy(asked = was.asked + 1, right = was.right + right, totalMs = was.totalMs + ms)
            if (!first) asked
            else asked.copy(firstAsked = was.firstAsked + 1, firstRight = was.firstRight + right, firstTotalMs = was.firstTotalMs + ms)
        }
    }

    override fun completedDays(personId: String, studySet: String): Set<Int> = synchronized(lock) {
        sessions.values.filter { it.owner == Owner(personId, studySet) && it.chapter == null && it.completed }
            .map { it.day }.toSet()
    }

    override fun addVerseRun(
        personId: String,
        studySet: String,
        run: VerseRun,
        division: Division?,
        answers: List<VerseAnswerDto>,
    ): Boolean = synchronized(lock) {
        if (run.id in runs) return false
        val owner = Owner(personId, studySet)
        settings.getOrPut(owner) { Settings() }
        runs[run.id] = owner to run
        answers.forEach { addToTotals(studySet, it.questionKey, division, it.correct, it.elapsedMs, first = false) }
        true
    }

    override fun verseRuns(personId: String, studySet: String): List<VerseRun> = synchronized(lock) {
        runs.values.filter { it.first == Owner(personId, studySet) }.map { it.second }.reversed().sortedByDescending { it.day }
    }

    override fun questionTotals(studySet: String): List<QuestionTotals> =
        synchronized(lock) { stats.filterKeys { it.studySet == studySet }.values.toList() }

    override fun eraseRetired(currentStudySet: String, today: Int): Int = synchronized(lock) {
        settings.replaceAll { owner, was ->
            if (owner.studySet == currentStudySet) was.copy(retiredDay = null) else was.copy(retiredDay = was.retiredDay ?: today)
        }
        val expired = settings.filterValues { it.retiredDay != null && it.retiredDay <= today - RETIRED_PRACTICE_DAYS }.keys.toSet()
        eraseWhere { it in expired }
        expired.map { it.personId }.distinct().size
    }

    override fun hasHistory(personId: String): Boolean = synchronized(lock) {
        personId in shares || settings.keys.any { it.personId == personId }
    }

    override fun erase(personId: String): Unit = synchronized(lock) {
        shares.remove(personId)
        eraseWhere { it.personId == personId }
    }

    private fun eraseWhere(gone: (Owner) -> Boolean) {
        settings.keys.removeAll(gone)
        memories.keys.removeAll(gone)
        sessions.values.removeAll { gone(it.owner) }
        runs.values.removeAll { gone(it.first) }
    }

    override fun merge(keepId: String, mergeId: String): Unit = synchronized(lock) {
        fun Owner.kept() = copy(personId = keepId)
        settings.filterKeys { it.personId == mergeId }.forEach { (owner, theirs) ->
            settings.merge(owner.kept(), theirs) { a, b ->
                Settings(laterOf(a.through, b.through), mergedRetiredDay(a.retiredDay, b.retiredDay))
            }
        }
        memories.filterKeys { it.personId == mergeId }.forEach { (owner, theirs) ->
            val kept = memories.getOrPut(owner.kept()) { mutableMapOf() }
            theirs.forEach { (key, state) -> kept.merge(key, state, ::strongerOf) }
        }
        sessions.values.filter { it.personId == mergeId }.forEach { theirs ->
            val ours = if (theirs.chapter == null) dailySession(keepId, theirs.studySet, theirs.day) else null
            if (ours == null || (theirs.completed && !ours.completed)) {
                ours?.let { sessions.remove(it.id) }
                sessions[theirs.id] = theirs.copy(personId = keepId)
            }
        }
        runs.replaceAll { _, (owner, run) -> (if (owner.personId == mergeId) owner.kept() else owner) to run }
        devices.replaceAll { _, device -> if (device.personId == mergeId) device.copy(personId = keepId) else device }
        shares.remove(mergeId)?.let { shares.putIfAbsent(keepId, it) }
        eraseWhere { it.personId == mergeId }
    }
}
