package net.markdrew.biblebowl.server.study.practice

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.markdrew.biblebowl.api.FindVerseQuestionDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.QuestionDto
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.generate.practice.Quotation
import net.markdrew.biblebowl.generate.practice.uniqueQuotations
import net.markdrew.biblebowl.generation.review.ReviewItem
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.HeadingEvent
import net.markdrew.biblebowl.model.HeadingEvents
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.model.StudySet
import net.markdrew.biblebowl.model.VerseRange
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.model.wordingKey
import net.markdrew.biblebowl.server.data.QuestionRepository
import net.markdrew.biblebowl.server.data.QuestionScope
import net.markdrew.biblebowl.server.game.GameQuestion
import net.markdrew.biblebowl.server.study.StudyDataService
import net.markdrew.biblebowl.server.study.VersePlace
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/** One kind of question: everything it can ask about, and how to ask it. */
internal interface QuestionSource {
    val kind: PracticeKind
    val items: List<ReviewItem>
    /** A question about [itemKey] for someone who knows it at [level]; null when it isn't one of [items]. */
    fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto?
    /** The keys of the [items] that someone who has read [reading] is ready for. */
    fun keysIn(reading: VerseRange): List<String>
}

/** How long the bank's questions are kept when nothing here has changed them. */
private val BANK_KEPT_FOR = Duration.ofMinutes(10)

/** How many choices a live game can show: each has its own shape and color. */
private val GAME_CHOICES = 2..5

/**
 * Makes each study set's [PracticeCatalog]. What comes from the text is worked out once per set and kept. The question
 * bank is most of a megabyte, so it's kept too, until a question's status changes. In case something other than this
 * server changed the database, it's read again now and then.
 */
class PracticeCatalogs(
    private val questions: QuestionRepository,
    private val clock: Clock,
    private val events: (StudySet) -> List<HeadingEvent> = HeadingEvents::load,
) {
    private val mutex = Mutex()
    private val fromText = mutableMapOf<StudyDataService, TextQuestions>()
    private val kept = mutableMapOf<StudyDataService, Kept>()

    private class Kept(val approvals: Int, val at: Instant, val catalog: PracticeCatalog)

    suspend fun forService(service: StudyDataService): PracticeCatalog = mutex.withLock {
        // Noted before reading, so that a change made meanwhile causes another read rather than being missed.
        val (approvals, now) = questions.approvals to clock.instant()
        kept[service]?.takeIf { it.approvals == approvals && now < it.at + BANK_KEPT_FOR }?.let { return it.catalog }
        val text = fromText.getOrPut(service) {
            val studyData = service.studyData()
            val verses = PlacedVerses(studyData)
            val findVerses = StudyVerses(studyData, verses)
            TextQuestions(
                studyData,
                findVerses,
                listOf(
                    HeadingQuestions(studyData),
                    WhatHappensQuestions(studyData, verses, findVerses, events(service.studySet)),
                    FillBlankQuestions(studyData, verses, service.categoryResolution()),
                ),
            )
        }
        val scope = QuestionScope.Ranges(service.studySet.chapterRanges, includeBookWide = false)
        val catalog = PracticeCatalog(text, DetailQuestions(questions.list(QuestionStatus.APPROVED, scope), text.verses))
        kept[service] = Kept(approvals, now, catalog)
        catalog
    }
}

/** The questions that come from the study text, which never change while the server runs. */
internal class TextQuestions(studyData: StudyData, val verses: StudyVerses, val sources: List<QuestionSource>) {
    /** Every quotation Find the Verse may ask about, by its question key. */
    val quotations: Map<String, Quotation> by lazy {
        // A hash of the words, so that if the text of a verse is ever revised its totals start over.
        uniqueQuotations(studyData).associateBy { "V:${it.verse.absoluteVerse}:${wordingKey(it.text).hashCode().toUInt().toString(16)}" }
    }
}

/** Everything practice can ask about in one study set. */
class PracticeCatalog internal constructor(private val text: TextQuestions, details: QuestionSource) {

    private val sources = text.sources + details

    val items: List<ReviewItem> = sources.flatMap { it.items }

    /** The last verse of each chapter, in order. */
    val lastVerses: List<VerseRef> get() = text.verses.lastVerses

    /** A question about [itemKey] for someone at [level]; null when it can no longer be asked. */
    fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto? =
        sources.firstNotNullOfOrNull { it.question(itemKey, level, random) }

    /** What a live game may ask of one [kind] after [reading], leaving out what hasn't enough choices, or has too many. */
    fun keysIn(kind: PracticeKind, reading: VerseRange): List<String> = sources.filter { it.kind == kind }.flatMap { source ->
        source.keysIn(reading).filter { key -> source.question(key, level = 0, Random(0))?.choices.orEmpty().size in GAME_CHOICES }
    }

    /**
     * [itemKey] as a live game asks it after [reading]: always with choices, whoever is playing. Null when it can no
     * longer be asked, or came out with too few choices.
     */
    fun gameQuestion(itemKey: String, reading: VerseRange, random: Random): GameQuestion? {
        val asked = question(itemKey, level = 0, random)?.takeIf { it.choices.size in GAME_CHOICES } ?: return null
        val chapters = items.first { it.key == itemKey }.chapters
        val places = asked.references.mapNotNull { text.verses.firstOf(it, chapters.first().book) }
        val at = places.find { it in reading } ?: places.firstOrNull() ?: chapters.firstNotNullOf(text.verses::chapter).start
        return GameQuestion(asked, at.absoluteVerse)
    }

    /** The verses to talk about around [at]: those under its heading, and never more than twenty. */
    fun passage(at: VerseRef): List<VersePlace> = text.verses.passage(at)

    /** Up to [count] quotations, each from a different verse of the chapters up to [through]. */
    fun findTheVerse(through: ChapterRef, random: Random, count: Int = 10): List<FindVerseQuestionDto> =
        text.quotations.entries.filter { it.value.verse.chapterRef <= through }.shuffled(random)
            .distinctBy { it.value.verse }.take(count)
            .map { (key, quotation) ->
                val verse = quotation.verse
                FindVerseQuestionDto(key, quotation.text, verse.book.name, verse.chapter, verse.verse)
            }

    /** True when [questionKey] is one [findTheVerse] could have asked. */
    fun hasQuotation(questionKey: String): Boolean = questionKey in text.quotations
}

/** The bank's multiple-choice questions, asked as written. */
internal class DetailQuestions(approved: List<QuestionDto>, private val verses: StudyVerses) : QuestionSource {

    override val kind = PracticeKind.DETAIL

    private val byKey = approved.filter { it.choices.size >= 2 && it.answer in it.choices && it.chapterRef() != null }
        .associateBy { "D:${it.id}" }

    override val items = byKey.map { (key, question) ->
        ReviewItem(key, PracticeKind.DETAIL, listOfNotNull(question.chapterRef()))
    }

    /** By the first verse of each, or by its whole chapter when it doesn't name one. */
    override fun keysIn(reading: VerseRange): List<String> = byKey.filterValues { question ->
        val chapter = checkNotNull(question.chapterRef())
        val first = question.references.firstOrNull()?.let { verses.firstOf(it, chapter.book) }
        if (first != null) first in reading
        else verses.chapter(chapter)?.let { it.start in reading && it.endInclusive in reading } == true
    }.keys.toList()

    private fun QuestionDto.chapterRef(): ChapterRef? {
        val book = bookCode?.let(::bookByCode) ?: return null
        return chapter?.let { ChapterRef(book, it) }
    }

    override fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto? {
        val asked = byKey[itemKey] ?: return null
        val (last, others) = asked.choices.partition { ofTheAbove.matches(it) }
        val choices = others.shuffled(random) + last
        return PracticeQuestionDto(
            itemKey = itemKey,
            kind = PracticeKind.DETAIL,
            questionKey = itemKey,
            prompt = asked.prompt,
            choices = choices,
            correctChoice = choices.indexOf(asked.answer),
            answer = asked.answer,
            references = asked.references,
        )
    }

    private companion object {
        /** "All of the above" and its relatives, which only make sense as the last choice. */
        val ofTheAbove = Regex("""\s*(all|none|both|neither) of (the above|these)\W*""", RegexOption.IGNORE_CASE)
    }
}
