package net.markdrew.biblebowl.generate.practice

import net.markdrew.biblebowl.generate.normalizeWS
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.chupacabra.core.length

/** A piece of one [verse] to find: where it is in the study text, and its [text] as it should be shown. */
data class Quotation(val range: IntRange, val text: String, val verse: VerseRef)

/**
 * Every single-verse sentence fragment of at least [minCharLength] characters whose wording is in the
 * study text exactly once, in text order.
 *
 * Find the Verse asks for *the* verse, so a wording found in two places has no single answer. The
 * comparison is on words alone (case, punctuation and line breaks don't count) against the whole
 * study text, so a short sentence that is also part of a longer verse is left out too.
 */
fun uniqueQuotations(studyData: StudyData, minCharLength: Int = 15): List<Quotation> {
    val allWords = paddedWords(studyData.text)
    return studyData.oneVerseSentParts.entries
        .filter { (range, _) -> range.length() >= minCharLength }
        .map { (range, verse) -> Quotation(range, removeUnmatchedCharPairs(studyData.text.substring(range).normalizeWS()), verse) }
        .filter { quotation ->
            val words = paddedWords(quotation.text)
            allWords.indexOf(words).let { first -> first >= 0 && allWords.indexOf(words, first + 1) < 0 }
        }
}

private val nonWordChars = Regex("""(?<![\p{L}\p{N}])'|'(?![\p{L}\p{N}])|[^\p{L}\p{N}']+""")
private val spaces = Regex(" +")

/** [text]'s words, lowercase, with one space before, between and after them. Apostrophes count only inside a word. */
private fun paddedWords(text: String): String =
    " ${text.lowercase().replace('’', '\'').replace(nonWordChars, " ")} ".replace(spaces, " ")
