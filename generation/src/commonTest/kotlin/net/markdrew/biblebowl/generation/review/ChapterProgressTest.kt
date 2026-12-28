package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeKind.DETAIL
import net.markdrew.biblebowl.api.PracticeKind.FILL_BLANK
import net.markdrew.biblebowl.api.PracticeKind.HEADING
import net.markdrew.biblebowl.api.PracticeKind.WHAT_HAPPENS
import kotlin.test.Test
import kotlin.test.assertEquals

class ChapterProgressTest {

    private val strong = MemoryState(3, 105)
    private val headings = items(HEADING, 3, 3)
    private val events = items(WHAT_HAPPENS, 3, 3)
    private val details = items(DETAIL, 3, 40)
    private val blanks = items(FILL_BLANK, 3, 30)
    private val all = headings + events + details + blanks

    private fun percent(strongItems: List<ReviewItem>, items: List<ReviewItem> = all) =
        chapterProgress(ch(3), items, remember(strongItems, strong)).percent

    @Test
    fun everythingNeededIsAHundred() {
        assertEquals(100, percent(all))
        assertEquals(100, percent(headings + events + details.take(10) + blanks.take(5)))
    }

    @Test
    fun eachKindCountsByItsWeight() {
        assertEquals(0, percent(emptyList()))
        assertEquals(40, percent(headings))
        assertEquals(30, percent(events))
        assertEquals(10, percent(details.take(5)))
    }

    @Test
    fun reportsStrongAndNeededForEachKind() {
        val progress = chapterProgress(ch(3), all, remember(headings.take(1) + details.take(25), strong))
        assertEquals(
            listOf(KindProgress(HEADING, 1, 1, 3), KindProgress(WHAT_HAPPENS, 0, 0, 3),
                KindProgress(DETAIL, 10, 10, 10), KindProgress(FILL_BLANK, 0, 0, 5)),
            progress.kinds,
        )
    }

    @Test
    fun aShortChapterNeedsOnlyWhatItHas() {
        val seven = items(DETAIL, 3, 7)
        assertEquals(listOf(KindProgress(DETAIL, 7, 7, 7)), chapterProgress(ch(3), seven, remember(seven, strong)).kinds)
    }

    @Test
    fun aMissingKindsWeightIsSharedByTheOthers() {
        assertEquals(100, percent(events + details + blanks, events + details + blanks))
        assertEquals(50, percent(events, events + details + blanks))
    }

    @Test
    fun oneShortIsNeverAHundred() {
        val manyHeadings = items(HEADING, 3, 300)
        assertEquals(99, percent(manyHeadings.drop(1), manyHeadings))
    }

    @Test
    fun onlyStrongItemsInThisChapterCount() {
        val elsewhere = items(HEADING, 4, 3)
        assertEquals(0, percent(elsewhere, all + elsewhere))
        assertEquals(0, chapterProgress(ch(3), all, remember(all, MemoryState(2, 105))).percent)
    }

    @Test
    fun aRepeatedHeadingCountsInEachOfItsChapters() {
        val repeated = ReviewItem("repeated", HEADING, listOf(ch(3), ch(7)))
        for (chapter in listOf(3, 7)) {
            assertEquals(100, chapterProgress(ch(chapter), listOf(repeated), remember(listOf(repeated), strong)).percent)
        }
    }

    @Test
    fun answeringAnythingOnceStartsIt() {
        // The first days are all started and nothing strong; without this they would look like no progress at all.
        val started = remember(headings.take(2) + details.take(12), MemoryState(0, 101))
        val kinds = chapterProgress(ch(3), all, started).kinds
        assertEquals(listOf(2, 0, 10, 0), kinds.map { it.started }, "never more than needed")
        assertEquals(listOf(0, 0, 0, 0), kinds.map { it.strong })
    }

    @Test
    fun aChapterWithNothingToPracticeIsEmpty() {
        assertEquals(ChapterProgress(ch(3), 0, emptyList()), chapterProgress(ch(3), emptyList(), emptyMap()))
    }

    @Test
    fun kindsAreInLearningOrder() =
        assertEquals(listOf(HEADING, WHAT_HAPPENS, DETAIL, FILL_BLANK), PracticeKind.entries.toList())
}
