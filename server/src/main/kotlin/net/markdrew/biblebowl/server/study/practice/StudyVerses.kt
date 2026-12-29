package net.markdrew.biblebowl.server.study.practice

import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.StudyData
import net.markdrew.biblebowl.model.VerseRange
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.server.study.VersePlace

/** The ESV licence's limit on what one screen shows at a time. */
private const val MAX_PASSAGE_VERSES = 20

/** The verses of one study set, and how to find them from a written reference. */
internal class StudyVerses(private val studyData: StudyData, placed: PlacedVerses) {

    private val inOrder: List<VersePlace> = placed.byWording.flatten().sortedBy { it.ref }
    private val byChapter: Map<ChapterRef, List<VersePlace>> = inOrder.groupBy { it.ref.chapterRef }

    /**
     * The first verse of [reference], such as "1 Samuel 3:4-5", or in [book] when it names none ("3:4"). Null if it
     * can't be read or isn't in the set. People write these by hand in the bank.
     */
    fun firstOf(reference: String, book: Book? = null): VerseRef? {
        val (name, chapter, verse) = written.find(reference.replace('\u00A0', ' '))?.destructured ?: return null
        val named = if (name.isEmpty()) book else studyData.studySet.books.find { it.briefName.equals(name, ignoreCase = true) }
            ?: Book.parse(name, default = null)
        return byChapter[ChapterRef(named ?: return null, chapter.toInt())]?.find { it.ref.verse == verse.toInt() }?.ref
    }

    /** The last verse of each chapter, in order. */
    val lastVerses: List<VerseRef> = byChapter.values.map { it.last().ref }

    /** Every verse of [chapter], or null if it isn't in the set. */
    fun chapter(chapter: ChapterRef): VerseRange? = byChapter[chapter]?.let { it.first().ref..it.last().ref }

    /** The verses under the same heading as [at], or when there are too many to show, twenty that include it. */
    fun passage(at: VerseRef): List<VersePlace> {
        val here = studyData.headings.lastOrNull { at in it.verseRange }?.verseRange ?: at..at
        val verses = inOrder.filter { it.ref in here }
        val from = (verses.indexOfFirst { it.ref == at } + 1 - MAX_PASSAGE_VERSES).coerceAtLeast(0)
        return verses.drop(from).take(MAX_PASSAGE_VERSES)
    }

    private companion object {
        val written = Regex("""^\s*(?:(\S.*?)\.?\s+)?(\d{1,3}):(\d{1,3})""")
    }
}
