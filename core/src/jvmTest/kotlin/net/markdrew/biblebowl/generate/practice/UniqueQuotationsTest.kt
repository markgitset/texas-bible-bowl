package net.markdrew.biblebowl.generate.practice

import net.markdrew.biblebowl.model.StandardStudySet
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.ws.EsvIndexer
import net.markdrew.biblebowl.ws.Passage
import net.markdrew.biblebowl.ws.PassageMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which quotations Find the Verse may ask: only those whose wording is in the study text once. */
class UniqueQuotationsTest {

    /** One Genesis chapter of invented [verses], numbered from 1. */
    private fun study(vararg verses: String): StudyData {
        val lastVerse = 1_001_000 + verses.size
        val meta = PassageMeta(
            canonical = "Genesis 1:1–${verses.size}",
            chapterStart = listOf(1_001_001, lastVerse),
            chapterEnd = listOf(1_001_001, lastVerse),
            prevVerse = null, nextVerse = null, prevChapter = null, nextChapter = null,
        )
        val body = verses.withIndex().joinToString(" ") { (i, verse) -> "[${i + 1}] $verse" }
        val text = "_______________________________________________________\nAn Invented Heading\n\n$body"
        val passage = Passage(meta.canonical, 1_001_001..lastVerse, meta, text)
        return EsvIndexer(StandardStudySet.GENESIS.set).indexBook(sequenceOf(passage))
    }

    private fun texts(vararg verses: String): List<String> = uniqueQuotations(study(*verses)).map { it.text }

    @Test
    fun keepsAQuotationThatAppearsOnce() {
        val quotations = uniqueQuotations(study("The boats were tied at the dock.", "Nobody came to untie the ropes."))
        assertEquals(listOf("The boats were tied at the dock.", "Nobody came to untie the ropes."), quotations.map { it.text })
        assertEquals(listOf(1, 2), quotations.map { it.verse.verse })
    }

    @Test
    fun dropsAQuotationRepeatedInAnotherVerse() {
        assertEquals(
            listOf("Nobody came to untie the ropes."),
            texts("The boats were tied at the dock.", "Nobody came to untie the ropes.", "The boats were tied at the dock."),
        )
    }

    @Test
    fun dropsAQuotationRepeatedInTheVeryNextVerse() {
        assertEquals(emptyList(), texts("The boats were tied at the dock.", "The boats were tied at the dock."))
    }

    @Test
    fun dropsAQuotationFoundInsideALongerVerse() {
        val found = texts("He went up to the city.", "The brothers waited and he went up to the city with them before dark.")
        assertFalse("He went up to the city." in found, "its words are also inside verse 2: $found")
        assertTrue(found.any { "The brothers waited" in it }, "the longer wording is still unique: $found")
    }

    @Test
    fun ignoresCaseLineBreaksAndPunctuationWhenComparing() {
        val found = texts("The word went out.", "On that day the word\n went out, and nobody slept until morning.")
        assertFalse("The word went out." in found, "same words in verse 2: $found")
    }

    @Test
    fun aClosingQuoteMarkDoesNotHideARepeat() {
        val found = texts("You are welcome here.", "The sign said, ‘You are welcome here’ in tall painted letters.")
        assertFalse("You are welcome here." in found, "same words inside single quotes in verse 2: $found")
    }

    @Test
    fun matchesWholeWordsOnly() {
        val found = texts("he saw the ark there.", "he saw the arks there.")
        assertEquals(listOf("he saw the ark there.", "he saw the arks there."), found)
    }

    @Test
    fun keepsTheFifteenCharacterMinimum() {
        assertEquals(listOf("Nobody came to untie the ropes."), texts("They slept.", "Nobody came to untie the ropes."))
    }
}
