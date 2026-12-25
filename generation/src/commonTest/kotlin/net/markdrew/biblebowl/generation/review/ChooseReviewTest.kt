package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeKind.DETAIL
import net.markdrew.biblebowl.api.PracticeKind.FILL_BLANK
import net.markdrew.biblebowl.api.PracticeKind.HEADING
import net.markdrew.biblebowl.api.PracticeKind.WHAT_HAPPENS
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ChooseReviewTest {

    private val today = 100
    private val due = MemoryState(1, 100)
    private val notDue = MemoryState(3, 104)

    private fun review(items: List<ReviewItem>, memory: Map<String, MemoryState>, through: Int = 3, seed: Int = 1) =
        chooseReview(items, memory, ch(through), today, Random(seed))

    private fun counts(chosen: List<ReviewItem>, memory: Map<String, MemoryState>): Pair<Int, Int> =
        chosen.partition { it.key in memory }.let { (seen, new) -> seen.size to new.size }

    @Test
    fun takesFifteenDueAndFiveNew() {
        val memory = remember(items(DETAIL, 1, 30), due)
        val chosen = review(items(DETAIL, 1, 30) + items(HEADING, 2, 30), memory)
        assertEquals(15 to 5, counts(chosen, memory))
        assertEquals(20, chosen.distinct().size, "nothing is asked twice")
    }

    @Test
    fun weakestDueComeFirst() {
        // Levels 0-4, four of each; within a level, item n has been due since day 90 + n.
        val all = items(DETAIL, 1, 20)
        val memory = all.withIndex().associate { (i, item) -> item.key to MemoryState(i % 5, 90 + i / 5) }
        val new = items(HEADING, 1, 5)
        val chosen = review(all + new, memory).filter { it.kind == DETAIL }
        assertEquals(15, chosen.size)
        val expected = all.filter { memory.getValue(it.key).level <= 2 } +
            all.filter { memory.getValue(it.key).level == 3 && memory.getValue(it.key).dueDay <= 92 }
        assertEquals(expected.toSet(), chosen.toSet())
    }

    @Test
    fun newItemsFillInWhenLittleIsDue() {
        val memory = remember(items(DETAIL, 1, 3), due)
        assertEquals(3 to 17, counts(review(items(DETAIL, 1, 3) + items(HEADING, 1, 40), memory), memory))
    }

    @Test
    fun dueItemsFillInWhenLittleIsNew() {
        val memory = remember(items(DETAIL, 1, 40), due)
        assertEquals(18 to 2, counts(review(items(DETAIL, 1, 40) + items(HEADING, 1, 2), memory), memory))
    }

    @Test
    fun whatIsNotDueYetIsLeftAlone() {
        val memory = remember(items(DETAIL, 1, 30), notDue)
        assertEquals(emptyList(), review(items(DETAIL, 1, 30), memory))
    }

    @Test
    fun newItemsFollowTheLearningOrder() {
        val headings = (1..3).flatMap { items(HEADING, it, 5) }
        val events = (1..3).flatMap { items(WHAT_HAPPENS, it, 5) }
        val chosen = review((1..3).flatMap { items(DETAIL, it, 20) } + events + headings, emptyMap())
        assertEquals(headings.toSet(), chosen.filter { it.kind == HEADING }.toSet(), "every heading first")
        assertEquals(items(WHAT_HAPPENS, 3, 5).toSet(), chosen.filter { it.kind != HEADING }.toSet(), "then chapter 3's events")
    }

    @Test
    fun theLatestChapterComesFirstWithinAKind() {
        val chosen = review((1..3).flatMap { items(HEADING, it, 10) }, emptyMap())
        assertEquals((items(HEADING, 3, 10) + items(HEADING, 2, 10)).toSet(), chosen.toSet())
    }

    @Test
    fun detailsStopAtTenPerChapterUntilBlanksAreIn() {
        val chapters = 1..3
        val details = chapters.flatMap { items(DETAIL, it, 40) }
        val blanks = chapters.flatMap { items(FILL_BLANK, it, 30) }
        val all = details + blanks

        // Nothing seen: ten details from each of the two latest chapters, not twenty from the last one.
        val first = review(all, emptyMap())
        assertEquals(mapOf(ch(3) to 10, ch(2) to 10), first.groupingBy { it.chapters.single() }.eachCount())
        assertTrue(first.all { it.kind == DETAIL })

        val tenDetailsEach = remember(chapters.flatMap { items(DETAIL, it, 10) }, notDue)
        val second = review(all, tenDetailsEach)
        assertEquals(15, second.count { it.kind == FILL_BLANK }, "five blanks for each chapter")
        assertEquals(5, second.count { it.kind == DETAIL }, "and only then more details")

        val blanksToo = tenDetailsEach + remember(chapters.flatMap { items(FILL_BLANK, it, 5) }, notDue)
        assertTrue(review(all, blanksToo).all { it.kind == DETAIL && it.chapters.single() == ch(3) })
    }

    @Test
    fun nothingFromAnUnstudiedChapter() {
        val repeated = ReviewItem("repeated heading", HEADING, listOf(ch(2), ch(9)))
        val seenAhead = items(DETAIL, 4, 5)
        val chosen = review(items(HEADING, 2, 3) + items(HEADING, 4, 3) + seenAhead + repeated, remember(seenAhead, due))
        assertEquals((items(HEADING, 2, 3) + repeated).toSet(), chosen.toSet())
    }

    @Test
    fun returnsFewerWhenThereIsLessToAsk() {
        assertEquals(4, review(items(HEADING, 1, 4), emptyMap()).size)
        assertEquals(emptyList(), review(emptyList(), emptyMap()))
    }

    @Test
    fun sameSeedSameReview() {
        val all = PracticeKind.entries.flatMap { items(it, 1, 30) }
        assertEquals(review(all, emptyMap(), seed = 7), review(all.reversed(), emptyMap(), seed = 7), "whatever order the items arrive in")
        assertNotEquals(review(all, emptyMap(), seed = 7), review(all, emptyMap(), seed = 8))
    }

    @Test
    fun theKindsAreMixedTogether() {
        val memory = remember(items(DETAIL, 1, 15), due)
        val chosen = review(items(DETAIL, 1, 15) + items(HEADING, 1, 5), memory)
        assertNotEquals(chosen.sortedBy { it.kind }, chosen)
        assertNotEquals(chosen.sortedByDescending { it.kind }, chosen)
    }

    @Test
    fun chapterPracticeTakesDueThenNewThenTheWeakestOfTheRest() {
        val dueItems = items(DETAIL, 2, 6)
        val newItems = items(HEADING, 2, 8)
        val rest = items(FILL_BLANK, 2, 10)
        val memory = remember(dueItems, due) +
            rest.withIndex().associate { (i, item) -> item.key to MemoryState(if (i < 6) 1 else 4, 105) }
        val elsewhere = items(HEADING, 1, 20) + items(HEADING, 3, 20)
        val chosen = chooseChapterPractice(dueItems + newItems + rest + elsewhere, memory, ch(2), today, Random(1))
        assertEquals((dueItems + newItems + rest.take(6)).toSet(), chosen.toSet())
        assertEquals(20, chosen.size)
    }
}
