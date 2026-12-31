package net.markdrew.biblebowl.server.study.practice

import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.generation.quiz.headingChapterLabel
import net.markdrew.biblebowl.generation.quiz.repeatNote
import net.markdrew.biblebowl.generation.review.ReviewItem
import net.markdrew.biblebowl.model.BRIEF_BOOK_FORMAT
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.Heading
import net.markdrew.biblebowl.model.HeadingEvent
import net.markdrew.biblebowl.model.NO_BOOK_FORMAT
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.model.VerseRange
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.model.groupByWording
import net.markdrew.biblebowl.model.wordingKey
import net.markdrew.biblebowl.server.study.VersePlace
import net.markdrew.biblebowl.server.study.versesByWording
import kotlin.random.Random

private const val CHOICES = 4

/** Right this many times, a heading's chapter is typed instead of chosen. */
private const val TYPED_FROM_LEVEL = 2

/** Every place a heading's title appears, in Bible order. Practice treats them as one heading. */
private typealias HeadingPlaces = List<Heading>

private fun StudyData.headingsByTitle(): List<HeadingPlaces> = groupByWording(headings) { it.title }

private val Heading.firstVerse: VerseRef get() = verseRange.start
private val Heading.chapter: ChapterRef get() = firstVerse.chapterRef

/** What a heading's items are remembered under: its first place. */
private fun HeadingPlaces.key(kind: String) = "$kind:${first().firstVerse.absoluteVerse}"

/**
 * [CHOICES] neighbors from [inOrder] that include [answer], as in the real rounds. Where the answer falls among
 * them is random, so its position says nothing.
 */
private fun <T> neighbors(inOrder: List<T>, answer: T, random: Random): List<T> {
    val size = minOf(CHOICES, inOrder.size)
    val at = inOrder.indexOf(answer)
    val start = random.nextInt((at - size + 1).coerceAtLeast(0), minOf(at, inOrder.size - size) + 1)
    return inOrder.subList(start, start + size)
}

/** Which chapter is this heading in? Chosen at first, then typed. */
internal class HeadingQuestions(private val studyData: StudyData) : QuestionSource {

    override val kind = PracticeKind.HEADING

    private val byKey = studyData.headingsByTitle().associateBy { it.key("H") }

    override val items = byKey.map { (key, places) ->
        ReviewItem(key, PracticeKind.HEADING, places.map { it.chapter }.distinct())
    }

    /** By the chapter of the first place, since that is the answer. */
    override fun keysIn(reading: VerseRange): List<String> =
        items.filter { it.chapters.first() in reading.toChapterRange() }.map { it.key }

    override fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto? {
        val places = byKey[itemKey] ?: return null
        val right = places.map { it.chapter }.distinct()
        val typed = level >= TYPED_FROM_LEVEL
        // A repeated heading's other chapters are right too, and one that runs on into the next chapter is partly there,
        // so none of those are offered as wrong.
        val partlyRight = places.flatMap { listOf(it.chapter, it.verseRange.endInclusive.chapterRef) }.toSet() - right.first()
        val choices = if (typed) emptyList() else neighbors(studyData.chapterRefs - partlyRight, right.first(), random)
        return PracticeQuestionDto(
            itemKey = itemKey,
            kind = PracticeKind.HEADING,
            questionKey = itemKey + if (typed) ":type" else ":choose",
            prompt = places.first().title,
            choices = choices.map(::label),
            correctChoice = if (typed) null else choices.indexOf(right.first()),
            acceptedChapters = right.map { ChapterDto(it.book.name, it.chapter) },
            answer = label(right.first()),
            references = places.map { it.verseRange.format(BRIEF_BOOK_FORMAT) },
            note = repeatNote(places.map { it.verseRange.format(if (studyData.isMultiBook) BRIEF_BOOK_FORMAT else NO_BOOK_FORMAT) }),
        )
    }

    private fun label(chapter: ChapterRef) = headingChapterLabel(chapter.book.name, chapter.chapter, studyData.isMultiBook)
}

/** Every verse with the other places its wording occurs. */
internal class PlacedVerses(private val studyData: StudyData) {

    /** Each wording once, with its places in Bible order. */
    val byWording: List<List<VersePlace>> = studyData.versesByWording()

    private val twins: Map<VerseRef, List<VersePlace>> = byWording.flatMap { places -> places.map { it.ref to places } }.toMap()

    /** Every place the wording of [verse] occurs, itself included. */
    fun placesOf(verse: VerseRef): List<VersePlace> = twins.getValue(verse)

    fun note(places: List<VersePlace>): String? = repeatNote(places.map { studyData.verseRefFormat(it.ref).plainSpaces() })

    /** The study data's formats keep a reference on one line in print; on screen, ordinary spaces do. */
    private fun String.plainSpaces() = replace('\u00A0', ' ')
}

/** How the id of a clue begins when it is a verse, and not something written about one. */
private const val VERSE_CLUE = "v"

/** The question puts a verse of the text on screen, which the ESV licence limits. */
internal val PracticeQuestionDto.showsVerse: Boolean
    get() = kind == PracticeKind.FILL_BLANK || (kind == PracticeKind.WHAT_HAPPENS && questionKey.substringAfterLast(':').startsWith(VERSE_CLUE))

/** Which heading does this belong under? Shows something that happens there, or a verse when nobody has written any. */
internal class WhatHappensQuestions(
    studyData: StudyData,
    private val verses: PlacedVerses,
    findVerses: StudyVerses,
    events: List<HeadingEvent>,
) : QuestionSource {

    override val kind = PracticeKind.WHAT_HAPPENS

    /** One thing to show. [alsoUnder] is every heading it's true of. */
    private class Clue(val id: String, val text: String, val reference: String, val alsoUnder: Set<String>, val note: String?)
    private class Asked(val title: String, val clues: List<Clue>)

    private val headings = studyData.headingsByTitle()
    private val titles = headings.map { it.first().title }

    /** Clues for every place of every heading that has any. */
    private val byKey: Map<String, Asked>
    override val items: List<ReviewItem>

    init {
        val eventsAt = events.groupBy { it.heading }
        val versesAt = verses.byWording.flatten().filter { it.heading != null }.groupBy { it.heading?.firstVerse }
        // Only from the chapter it begins in, which is as far as whoever is asked has surely studied. An event further
        // on, or whose verse can't be read, isn't used.
        fun clues(heading: Heading): List<Clue> {
            val written = eventsAt[heading.firstVerse].orEmpty().mapIndexedNotNull { i, event ->
                if (findVerses.firstOf(event.verse)?.chapterRef != heading.chapter) null
                else Clue("e${i + 1}", event.text, event.verse, setOf(wordingKey(heading.title)), note = null)
            }
            return written.ifEmpty { versesAt[heading.firstVerse].orEmpty().filter { it.ref.chapterRef == heading.chapter }.sortedBy { it.ref }.map(::verseClue) }
        }
        // Clues come from the first place that has any: whoever is asked has studied at least that far.
        val asked = headings.mapNotNull { places ->
            val usable = places.filter { clues(it).isNotEmpty() }
            if (usable.isEmpty()) null else places to usable
        }
        byKey = asked.associate { (places, usable) -> places.key("W") to Asked(places.first().title, clues(usable.first())) }
        items = asked.map { (places, usable) ->
            ReviewItem(places.key("W"), PracticeKind.WHAT_HAPPENS, usable.map { it.chapter }.distinct())
        }
    }

    /** By the chapter of the first place, since that is where its clues come from. */
    override fun keysIn(reading: VerseRange): List<String> =
        items.filter { it.chapters.first() in reading.toChapterRange() }.map { it.key }

    private fun verseClue(verse: VersePlace): Clue {
        val places = verses.placesOf(verse.ref)
        return Clue(
            id = "$VERSE_CLUE${verse.ref.absoluteVerse}",
            text = verse.text,
            reference = verse.ref.format(),
            alsoUnder = places.mapNotNull { it.heading?.title }.map(::wordingKey).toSet(),
            note = verses.note(places),
        )
    }

    override fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto? {
        val asked = byKey[itemKey] ?: return null
        val clue = asked.clues.random(random)
        val choices = neighbors(titles.filter { it == asked.title || wordingKey(it) !in clue.alsoUnder }, asked.title, random).shuffled(random)
        return PracticeQuestionDto(
            itemKey = itemKey,
            kind = PracticeKind.WHAT_HAPPENS,
            questionKey = "$itemKey:${clue.id}",
            prompt = clue.text,
            choices = choices,
            correctChoice = choices.indexOf(asked.title),
            answer = asked.title,
            references = listOf(clue.reference),
            note = clue.note,
        )
    }
}
