package net.markdrew.biblebowl.server.study.practice

import net.markdrew.biblebowl.analysis.WordList
import net.markdrew.biblebowl.analysis.oneTimeWords
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.generate.normalizeWS
import net.markdrew.biblebowl.generation.review.ReviewItem
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.model.VerseRange
import net.markdrew.biblebowl.server.study.VersePlace
import net.markdrew.chupacabra.core.DisjointRangeMap
import kotlin.random.Random

private const val BLANK = "______"
private const val WRONG_CHOICES = 3

/**
 * A verse with one word missing. The word is one from the word lists, or one the study text uses only once, and
 * the wrong choices are others of the same sort. Names for God are never the missing word, because "God" and
 * "the Lord" are often equally good answers.
 */
internal class FillBlankQuestions(
    private val studyData: StudyData,
    private val verses: PlacedVerses,
    private val categories: DisjointRangeMap<String>,
) : QuestionSource {

    override val kind = PracticeKind.FILL_BLANK

    /** A [word] that can go missing, and what could stand in its place. */
    private class Blank(val word: String, val wrong: List<String>)
    private class Asked(val places: List<VersePlace>, val blanks: List<Blank>)

    /** The words of each list that appear in the study text. */
    private val listWords: Map<String, List<String>> = categories.entries.groupBy({ it.value }) { (range, category) ->
        wordAt(range).let { if (areNames(category)) it else it.lowercase() }
    }.mapValues { (_, words) -> words.distinctBy { it.lowercase() } }

    /** Words the text uses once that aren't in any list. */
    private val onceRanges = oneTimeWords(studyData).filterNot { categories.intersects(it) }.toSet()
    private val onceWords = onceRanges.map(::wordAt)

    private val byKey: Map<String, Asked> = verses.byWording
        .map { places -> Asked(places, blanksIn(places.first())) }
        .filter { it.blanks.isNotEmpty() }
        .associateBy { "F:${it.places.first().ref.absoluteVerse}" }

    override val items = byKey.map { (key, asked) ->
        ReviewItem(key, PracticeKind.FILL_BLANK, asked.places.map { it.ref.chapterRef }.distinct())
    }

    override fun keysIn(reading: VerseRange): List<String> =
        byKey.filterValues { asked -> asked.places.any { it.ref in reading } }.keys.toList()

    /** The word at [range] without any 's, which stays in the verse: only another possessive could fit there. */
    private fun wordAt(range: IntRange) = studyData.text.substring(range).normalizeWS().replace(possessive, "")

    private fun areNames(category: String) = WordList.byToken(category)?.areNames == true

    private fun blanksIn(verse: VersePlace): List<Blank> {
        val range = studyData.verseIndex.getValue(verse.ref)
        val used = plainWords(verse.text)
        val listed = categories.enclosedBy(range).entries.filter { it.value != WordList.DIVINE.token }.map { (wordRange, category) ->
            val word = wordAt(wordRange)
            Blank(word, wrongFor(word, listWords.getValue(category), used).map { if (areNames(category)) it else it.withCaseOf(word) })
        }
        val once = studyData.words.enclosedBy(range).filter { it in onceRanges }.map { wordRange ->
            val word = wordAt(wordRange)
            val sameCase = wrongFor(word, onceWords.filter { it.first().isUpperCase() == word.first().isUpperCase() }, used)
            // Words that end alike tend to be the same part of speech; otherwise grammar gives the answer away.
            val sameEnding = sameCase.filter { it.takeLast(2) == word.takeLast(2) }
            Blank(word, if (sameEnding.size >= WRONG_CHOICES) sameEnding else sameCase)
        }
        return (listed + once).distinctBy { it.word.lowercase() }
            .filter { it.wrong.size >= WRONG_CHOICES && blankOut(verse.text, it.word) != verse.text }
    }

    /** The [candidates] that can't also be right: not in the verse already, and not a form of [word]. */
    private fun wrongFor(word: String, candidates: List<String>, used: String): List<String> = candidates.filter {
        plainWords(it) !in used && !it.contains(word, ignoreCase = true) && !word.contains(it, ignoreCase = true)
    }

    override fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto? {
        val asked = byKey[itemKey] ?: return null
        val blank = asked.blanks.random(random)
        val choices = (blank.wrong.shuffled(random).take(WRONG_CHOICES) + blank.word).shuffled(random)
        return PracticeQuestionDto(
            itemKey = itemKey,
            kind = PracticeKind.FILL_BLANK,
            questionKey = "$itemKey:${blank.word.lowercase()}",
            prompt = blankOut(asked.places.first().text, blank.word),
            choices = choices,
            correctChoice = choices.indexOf(blank.word),
            answer = blank.word,
            references = asked.places.map { it.ref.format() },
            note = verses.note(asked.places),
        )
    }
}

/** [text] with every whole-word [word] replaced by a blank. */
private fun blankOut(text: String, word: String): String =
    Regex("""(?<![\p{L}\p{N}-])${Regex.escape(word)}(?![\p{L}\p{N}-])""", RegexOption.IGNORE_CASE).replace(text, BLANK)

private val possessive = Regex("['’]s\\b")
private val notWord = Regex("[^\\p{L}\\p{N}-]+")

/** [text]'s words in lowercase with a space around each, so that whole words can be looked up in it. */
private fun plainWords(text: String): String = " ${text.lowercase().replace(possessive, "").replace(notWord, " ").trim()} "

private fun String.withCaseOf(other: String): String =
    if (other.first().isUpperCase()) replaceFirstChar { it.uppercase() } else this
