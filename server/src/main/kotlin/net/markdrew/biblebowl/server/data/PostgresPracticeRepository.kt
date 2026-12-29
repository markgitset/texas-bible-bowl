package net.markdrew.biblebowl.server.data

import java.util.UUID
import org.jetbrains.exposed.v1.jdbc.insert
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.VerseAnswerDto
import net.markdrew.biblebowl.generation.review.MemoryState
import net.markdrew.biblebowl.generation.review.afterAnswer
import net.markdrew.biblebowl.model.ChapterRef
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.eq
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.inList
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.isNotNull
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.lessEq
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.neq
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

/** How [PracticeSessionsTable.answers] looks before the first one. */
private const val NO_ANSWERS = "{}"

/**
 * Practice in Postgres. Calls made inside another repository's transaction on the same database join it.
 *
 * Everything that changes a person's practice locks their `people` row first ([lockPeople]), and so does everything
 * that merges or removes people. Otherwise an answer being saved at that moment could be missed by a merge, or
 * outlive the person's erasure.
 */
class PostgresPracticeRepository(private val db: Database) : PracticeRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override fun studiedThrough(personId: String, studySet: String): ChapterRef? = transaction(db) {
        settingsRow(personId, studySet)?.get(PracticeSettingsTable.throughChapter)?.let(ChapterRef::deserialize)
    }

    override fun setStudiedThrough(personId: String, studySet: String, through: ChapterRef): Unit = transaction(db) {
        ensureSettings(personId, studySet)
        PracticeSettingsTable.update({
            (PracticeSettingsTable.personId eq personId) and (PracticeSettingsTable.studySet eq studySet)
        }) { it[throughChapter] = through.serialize() }
    }

    private fun settingsRow(person: String, set: String): ResultRow? = PracticeSettingsTable.selectAll()
        .where { (PracticeSettingsTable.personId eq person) and (PracticeSettingsTable.studySet eq set) }
        .singleOrNull()

    /** Every write goes through here first, so this one table knows who has history (see the migration). */
    private fun ensureSettings(person: String, set: String) {
        lockPeople(person)
        PracticeSettingsTable.insertIgnore {
            it[personId] = person
            it[studySet] = set
        }
    }

    override fun memory(personId: String, studySet: String): Map<String, MemoryState> = transaction(db) {
        PracticeMemoryTable.selectAll()
            .where { (PracticeMemoryTable.personId eq personId) and (PracticeMemoryTable.studySet eq studySet) }
            .associate { it[PracticeMemoryTable.itemKey] to it.toMemoryState() }
    }

    private fun ResultRow.toMemoryState() = MemoryState(this[PracticeMemoryTable.level], this[PracticeMemoryTable.dueDay])

    override fun dailySession(personId: String, studySet: String, day: Int): PracticeSession? = transaction(db) {
        PracticeSessionsTable.selectAll().where { isDaily(personId, studySet) and (PracticeSessionsTable.day eq day) }
            .singleOrNull()?.toSession()
    }

    override fun dropUnstartedReview(personId: String, studySet: String, day: Int): Unit = transaction(db) {
        lockPeople(personId) // so that an answer on its way is either saved first or finds nothing to answer
        PracticeSessionsTable.deleteWhere {
            isDaily(personId, studySet) and (PracticeSessionsTable.day eq day) and isUnanswered() and
                (PracticeSessionsTable.completed eq false)
        }
    }

    private fun isUnanswered(): Op<Boolean> = PracticeSessionsTable.answers eq NO_ANSWERS

    private fun isDaily(personId: String, studySet: String): Op<Boolean> = (PracticeSessionsTable.personId eq personId) and
        (PracticeSessionsTable.studySet eq studySet) and PracticeSessionsTable.chapter.isNull()

    override fun session(personId: String, sessionId: String): PracticeSession? = transaction(db) {
        PracticeSessionsTable.selectAll()
            .where { (PracticeSessionsTable.id eq sessionId) and (PracticeSessionsTable.personId eq personId) }
            .singleOrNull()?.toSession()
    }

    private fun ResultRow.toSession() = PracticeSession(
        id = this[PracticeSessionsTable.id],
        personId = this[PracticeSessionsTable.personId],
        studySet = this[PracticeSessionsTable.studySet],
        day = this[PracticeSessionsTable.day],
        chapter = this[PracticeSessionsTable.chapter]?.let(ChapterRef::deserialize),
        questions = json.decodeFromString<List<PracticeQuestionDto>>(this[PracticeSessionsTable.questions]),
        answers = json.decodeFromString<Map<Int, List<Boolean>>>(this[PracticeSessionsTable.answers]),
        completed = this[PracticeSessionsTable.completed],
    )

    override fun createSession(session: PracticeSession): PracticeSession = transaction(db) {
        ensureSettings(session.personId, session.studySet)
        session.chapter?.let { chapter ->
            PracticeSessionsTable.deleteWhere {
                (PracticeSessionsTable.personId eq session.personId) and (PracticeSessionsTable.studySet eq session.studySet) and
                    (PracticeSessionsTable.chapter eq chapter.serialize()) and isUnanswered()
            }
        }
        // The one-daily index settles two requests at once: the later one inserts nothing and reads the winner.
        val inserted = PracticeSessionsTable.insertIgnore {
            it[id] = session.id
            it[personId] = session.personId
            it[studySet] = session.studySet
            it[day] = session.day
            it[chapter] = session.chapter?.serialize()
            it[questions] = json.encodeToString(session.questions)
            it[answers] = json.encodeToString(session.answers)
            it[completed] = session.completed
        }.insertedCount > 0
        if (inserted) session
        else checkNotNull(dailySession(session.personId, session.studySet, session.day)) { "Session id ${session.id} is taken" }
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
    ): AnswerResult = transaction(db) {
        // Held until this commits, so the same answer sent twice at once is still counted once.
        lockPeople(personId)
        val session = session(personId, sessionId) ?: return@transaction AnswerResult(AnswerOutcome.NO_SESSION)
        fun daysOnceDone(done: Boolean) = if (done) completedDays(personId, session.studySet) else null
        session.refusal(index, attempt, today)?.let { return@transaction AnswerResult(it, daysOnceDone(session.completed)) }

        val question = session.questions[index]
        val answers = session.answers + (index to session.answers[index].orEmpty() + correct)
        val isCompleted = answers.size == session.questions.size
        PracticeSessionsTable.update({ PracticeSessionsTable.id eq sessionId }) {
            it[PracticeSessionsTable.answers] = json.encodeToString(answers)
            it[completed] = isCompleted
        }
        val firstEver = attempt == 0 && remember(personId, session.studySet, question.itemKey, correct, today)
        addToTotals(session.studySet, question.questionKey, division, correct, elapsedMs, firstEver)
        AnswerResult(AnswerOutcome.RECORDED, daysOnceDone(isCompleted))
    }

    override fun recordGameAnswer(
        personId: String,
        studySet: String,
        line: GameResultLine,
        division: Division?,
        today: Int,
        countInTotals: Boolean,
    ): Boolean = transaction(db) {
        if (!lockPlayer(personId)) return@transaction false
        ensureSettings(personId, studySet)
        val firstEver = remember(personId, studySet, line.itemKey, line.correct, today)
        if (countInTotals) addToTotals(studySet, line.questionKey, division, line.correct, line.elapsedMs, firstEver)
        true
    }

    override fun expectedShare(personId: String): Int? = transaction(db) {
        GameSharesTable.selectAll().where { GameSharesTable.personId eq personId }.singleOrNull()?.get(GameSharesTable.share)
    }

    override fun moveExpectedShare(personId: String, from: Int?, to: Int): Boolean = transaction(db) {
        if (!lockPlayer(personId) || expectedShare(personId) != from) return@transaction false
        putShare(personId, to)
        true
    }

    private fun putShare(personId: String, share: Int) {
        GameSharesTable.upsert {
            it[GameSharesTable.personId] = personId
            it[GameSharesTable.share] = share
        }
    }

    /**
     * False when no account has this person any more. A game goes on with someone who was in it when their account was
     * deleted, and by then their practice has been erased.
     */
    private fun lockPlayer(personId: String): Boolean = lockPeople(personId) == 1 &&
        PeopleTable.select(PeopleTable.id).where { (PeopleTable.id eq personId) and PeopleTable.managedByUserId.isNotNull() }.any()

    /** Updates what the person knows of [key]. True when they had never answered it before. */
    private fun remember(person: String, set: String, key: String, correct: Boolean, today: Int): Boolean {
        val before = PracticeMemoryTable.selectAll().where {
            (PracticeMemoryTable.personId eq person) and (PracticeMemoryTable.studySet eq set) and
                (PracticeMemoryTable.itemKey eq key)
        }.singleOrNull()?.toMemoryState()
        val after = before.afterAnswer(correct, today)
        PracticeMemoryTable.upsert {
            it[personId] = person
            it[studySet] = set
            it[itemKey] = key
            it[level] = after.level
            it[dueDay] = after.dueDay
        }
        return before == null
    }

    private fun addToTotals(set: String, key: String, division: Division?, correct: Boolean, ms: Long, first: Boolean) {
        val divisionName = division?.name.orEmpty()
        val rightOne = if (correct) 1 else 0
        QuestionStatsTable.insertIgnore {
            it[studySet] = set
            it[questionKey] = key
            it[QuestionStatsTable.division] = divisionName
        }
        QuestionStatsTable.update({
            (QuestionStatsTable.studySet eq set) and (QuestionStatsTable.questionKey eq key) and
                (QuestionStatsTable.division eq divisionName)
        }) {
            it.update(asked) { asked + 1 }
            it.update(right) { right + rightOne }
            it.update(totalMs) { totalMs + ms }
            if (first) {
                it.update(firstAsked) { firstAsked + 1 }
                it.update(firstRight) { firstRight + rightOne }
                it.update(firstTotalMs) { firstTotalMs + ms }
            }
        }
    }

    override fun completedDays(personId: String, studySet: String): Set<Int> = transaction(db) {
        PracticeSessionsTable.select(PracticeSessionsTable.day)
            .where { isDaily(personId, studySet) and (PracticeSessionsTable.completed eq true) }
            .map { it[PracticeSessionsTable.day] }.toSet()
    }

    override fun addVerseRun(
        personId: String,
        studySet: String,
        run: VerseRun,
        division: Division?,
        answers: List<VerseAnswerDto>,
    ): Boolean = transaction(db) {
        ensureSettings(personId, studySet)
        val inserted = FindVerseRunsTable.insertIgnore {
            it[id] = run.id
            it[FindVerseRunsTable.personId] = personId
            it[FindVerseRunsTable.studySet] = studySet
            it[day] = run.day
            it[total] = run.total
            it[right] = run.right
            it[elapsedMs] = run.elapsedMs
        }.insertedCount > 0
        // In key order, so two runs saved at once can't each hold a row the other is waiting for.
        if (inserted) answers.sortedBy { it.questionKey }.forEach {
            addToTotals(studySet, it.questionKey, division, it.correct, it.elapsedMs, first = false)
        }
        inserted
    }

    override fun verseRuns(personId: String, studySet: String): List<VerseRun> = transaction(db) {
        FindVerseRunsTable.selectAll()
            .where { (FindVerseRunsTable.personId eq personId) and (FindVerseRunsTable.studySet eq studySet) }
            .orderBy(FindVerseRunsTable.day to SortOrder.DESC, FindVerseRunsTable.savedOrder to SortOrder.DESC)
            .map {
                VerseRun(
                    it[FindVerseRunsTable.id], it[FindVerseRunsTable.day], it[FindVerseRunsTable.total],
                    it[FindVerseRunsTable.right], it[FindVerseRunsTable.elapsedMs],
                )
            }
    }

    override fun questionTotals(studySet: String): List<QuestionTotals> = transaction(db) {
        QuestionStatsTable.selectAll().where { QuestionStatsTable.studySet eq studySet }.map {
            QuestionTotals(
                questionKey = it[QuestionStatsTable.questionKey],
                division = it[QuestionStatsTable.division].ifEmpty { null }?.let(Division::valueOf),
                asked = it[QuestionStatsTable.asked],
                right = it[QuestionStatsTable.right],
                totalMs = it[QuestionStatsTable.totalMs],
                firstAsked = it[QuestionStatsTable.firstAsked],
                firstRight = it[QuestionStatsTable.firstRight],
                firstTotalMs = it[QuestionStatsTable.firstTotalMs],
            )
        }
    }

    override fun eraseRetired(currentStudySet: String, today: Int): Int = transaction(db) {
        PracticeSettingsTable.update({
            (PracticeSettingsTable.studySet eq currentStudySet) and PracticeSettingsTable.retiredDay.isNotNull()
        }) { it[retiredDay] = null }
        PracticeSettingsTable.update({
            (PracticeSettingsTable.studySet neq currentStudySet) and PracticeSettingsTable.retiredDay.isNull()
        }) { it[retiredDay] = today }
        val expired = PracticeSettingsTable.selectAll()
            .where { PracticeSettingsTable.retiredDay lessEq (today - RETIRED_PRACTICE_DAYS) }
            .map { it[PracticeSettingsTable.personId] to it[PracticeSettingsTable.studySet] }
        lockPeople(*expired.map { it.first }.toTypedArray())
        expired.forEach { (person, set) -> erase(person, set) }
        expired.distinctBy { it.first }.size
    }

    private fun erase(person: String, set: String) {
        PracticeSessionsTable.deleteWhere { (personId eq person) and (studySet eq set) }
        PracticeMemoryTable.deleteWhere { (personId eq person) and (studySet eq set) }
        FindVerseRunsTable.deleteWhere { (personId eq person) and (studySet eq set) }
        PracticeSettingsTable.deleteWhere { (personId eq person) and (studySet eq set) }
    }

    override fun hasHistory(personId: String): Boolean = transaction(db) {
        PracticeSettingsTable.selectAll().where { PracticeSettingsTable.personId eq personId }.any() || expectedShare(personId) != null
    }

    override fun erase(personId: String): Unit = transaction(db) {
        lockPeople(personId)
        studySetsOf(personId).forEach { erase(personId, it) }
        GameSharesTable.deleteWhere { GameSharesTable.personId eq personId }
    }

    private fun studySetsOf(person: String): List<String> = PracticeSettingsTable.select(PracticeSettingsTable.studySet)
        .where { PracticeSettingsTable.personId eq person }.map { it[PracticeSettingsTable.studySet] }

    override fun addDevice(userId: String, personId: String): String = transaction(db) {
        val deviceId = UUID.randomUUID().toString()
        PracticeDevicesTable.insert {
            it[id] = deviceId
            it[PracticeDevicesTable.userId] = userId
            it[PracticeDevicesTable.personId] = personId
        }
        deviceId
    }

    override fun device(id: String): PracticeDevice? = transaction(db) {
        PracticeDevicesTable.selectAll().where { PracticeDevicesTable.id eq id }.singleOrNull()
            ?.let { PracticeDevice(it[PracticeDevicesTable.userId], it[PracticeDevicesTable.personId]) }
    }

    override fun removeDevice(id: String): Unit = transaction(db) {
        PracticeDevicesTable.deleteWhere { PracticeDevicesTable.id eq id }
    }

    override fun removeDevicesOf(userId: String): Unit = transaction(db) {
        PracticeDevicesTable.deleteWhere { PracticeDevicesTable.userId eq userId }
    }

    override fun merge(keepId: String, mergeId: String): Unit = transaction(db) {
        lockPeople(keepId, mergeId)
        PracticeDevicesTable.update({ PracticeDevicesTable.personId eq mergeId }) { it[personId] = keepId }
        expectedShare(mergeId)?.let { if (expectedShare(keepId) == null) putShare(keepId, it) }
        GameSharesTable.deleteWhere { personId eq mergeId }
        for (set in studySetsOf(mergeId)) {
            mergeSettings(keepId, mergeId, set)
            mergeMemory(keepId, mergeId, set)
            mergeSessions(keepId, mergeId, set)
            FindVerseRunsTable.update({
                (FindVerseRunsTable.personId eq mergeId) and (FindVerseRunsTable.studySet eq set)
            }) { it[personId] = keepId }
            erase(mergeId, set)
        }
    }

    private fun mergeSettings(keepId: String, mergeId: String, set: String) {
        val theirs = settingsRow(mergeId, set) ?: return
        val ours = settingsRow(keepId, set)
        fun ResultRow.through() = this[PracticeSettingsTable.throughChapter]?.let(ChapterRef::deserialize)
        val retired = theirs[PracticeSettingsTable.retiredDay]
        PracticeSettingsTable.upsert {
            it[personId] = keepId
            it[studySet] = set
            it[throughChapter] = laterOf(ours?.through(), theirs.through())?.serialize()
            it[retiredDay] = if (ours == null) retired else mergedRetiredDay(ours[PracticeSettingsTable.retiredDay], retired)
        }
    }

    private fun mergeMemory(keepId: String, mergeId: String, set: String) {
        val ours = memory(keepId, set)
        val better = memory(mergeId, set).filter { (key, theirs) -> ours[key]?.let { strongerOf(it, theirs) != it } ?: true }
        PracticeMemoryTable.batchUpsert(better.entries) { (key, state) ->
            this[PracticeMemoryTable.personId] = keepId
            this[PracticeMemoryTable.studySet] = set
            this[PracticeMemoryTable.itemKey] = key
            this[PracticeMemoryTable.level] = state.level
            this[PracticeMemoryTable.dueDay] = state.dueDay
        }
    }

    /** A person has one daily review a day, so where both have one the finished one stays (ours, if both are). */
    private fun mergeSessions(keepId: String, mergeId: String, set: String) {
        fun dailies(person: String): Map<Int, Pair<String, Boolean>> = PracticeSessionsTable
            .select(PracticeSessionsTable.id, PracticeSessionsTable.day, PracticeSessionsTable.completed)
            .where { isDaily(person, set) }
            .associate { it[PracticeSessionsTable.day] to (it[PracticeSessionsTable.id] to it[PracticeSessionsTable.completed]) }
        val ours = dailies(keepId)
        val dropped = dailies(mergeId).mapNotNull { (day, theirs) ->
            ours[day]?.let { if (theirs.second && !it.second) it.first else theirs.first }
        }
        PracticeSessionsTable.deleteWhere { id inList dropped }
        PracticeSessionsTable.update({
            (PracticeSessionsTable.personId eq mergeId) and (PracticeSessionsTable.studySet eq set)
        }) { it[personId] = keepId }
    }
}
