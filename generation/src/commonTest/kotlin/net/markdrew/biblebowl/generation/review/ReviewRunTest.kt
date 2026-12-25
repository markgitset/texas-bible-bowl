package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.generation.review.ReviewRun.Position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReviewRunTest {

    /** Answers everything, wrongly while [wrong] says so, and returns the order questions were shown in. */
    private fun ReviewRun.play(wrong: (Position) -> Boolean = { false }): List<Position> = buildList {
        while (true) {
            val shown = current ?: break
            add(shown)
            assertEquals(shown, answer(correct = !wrong(shown)))
            check(size < 100) { "never ends" }
        }
    }

    private fun firsts(vararg indexes: Int) = indexes.map { Position(it, 0) }

    @Test
    fun asksEachInOrderOnceWhenAllAreRight() {
        val run = ReviewRun(3)
        assertEquals(firsts(0, 1, 2), run.play())
        assertNull(run.current)
        assertEquals(listOf(3, 3, 3), listOf(run.firstTryRight, run.answered, run.total))
    }

    @Test
    fun aMissReturnsAfterThreeOthers() {
        val order = ReviewRun(6).play(wrong = { it == Position(1, 0) })
        assertEquals(firsts(0, 1, 2, 3, 4) + Position(1, 1) + firsts(5), order)
    }

    @Test
    fun aMissNearTheEndReturnsAtTheEnd() {
        assertEquals(firsts(0, 1, 2) + Position(1, 1), ReviewRun(3).play(wrong = { it == Position(1, 0) }))
    }

    @Test
    fun aMissReturnsTwiceAtMost() {
        val run = ReviewRun(1)
        assertEquals(listOf(Position(0, 0), Position(0, 1), Position(0, 2)), run.play(wrong = { true }))
        assertEquals(0 to 1, run.firstTryRight to run.answered)
    }

    @Test
    fun gettingItRightLaterEndsItButDoesNotCountAsAFirstTry() {
        val run = ReviewRun(1)
        assertEquals(2, run.play(wrong = { it.attempt == 0 }).size)
        assertEquals(0, run.firstTryRight)
    }

    @Test
    fun savedAnswersPickUpWhereTheyLeftOff() {
        val saved = mapOf(
            0 to listOf(true), 1 to listOf(false), 2 to listOf(false, true), 3 to listOf(false, false), 4 to listOf(false, false, false),
        )
        val run = ReviewRun(7, saved)
        assertEquals(listOf(1, 5, 7), listOf(run.firstTryRight, run.answered, run.total))
        assertEquals(firsts(5, 6) + Position(1, 1) + Position(3, 2), run.play())
    }

    @Test
    fun nothingToAskIsFinishedAtOnce() {
        assertNull(ReviewRun(0).current)
        assertFailsWith<IllegalStateException> { ReviewRun(0).answer(true) }
    }
}
