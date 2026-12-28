package net.markdrew.biblebowl.generation.review

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemoryTest {

    private val today = 100

    private fun after(before: MemoryState?, correct: Boolean) = before.afterAnswer(correct, today)

    @Test
    fun aFirstAnswerStartsTheMemory() {
        assertEquals(MemoryState(1, 101), after(null, correct = true))
        assertEquals(MemoryState(0, 101), after(null, correct = false))
    }

    @Test
    fun rightWhenDueGoesUpOneLevelAndWaitsLonger() {
        assertEquals(MemoryState(1, 101), after(MemoryState(0, 100), correct = true))
        assertEquals(MemoryState(2, 102), after(MemoryState(1, 100), correct = true))
        assertEquals(MemoryState(3, 105), after(MemoryState(2, 100), correct = true))
        assertEquals(MemoryState(4, 110), after(MemoryState(3, 90), correct = true))
        assertEquals(MemoryState(5, 121), after(MemoryState(4, 100), correct = true))
    }

    @Test
    fun theTopLevelStaysAtTheTop() {
        assertEquals(MemoryState(5, 121), after(MemoryState(5, 100), correct = true))
    }

    @Test
    fun rightBeforeItIsDueChangesNothing() {
        assertEquals(MemoryState(3, 104), after(MemoryState(3, 104), correct = true))
    }

    @Test
    fun wrongStartsOverEvenBeforeItIsDue() {
        assertEquals(MemoryState(0, 101), after(MemoryState(5, 110), correct = false))
    }

    @Test
    fun strongMeansLevelThreeOrHigher() {
        assertFalse(MemoryState(2, 100).isStrong)
        assertTrue(MemoryState(3, 100).isStrong)
        assertTrue(MemoryState(5, 100).isStrong)
    }
}
