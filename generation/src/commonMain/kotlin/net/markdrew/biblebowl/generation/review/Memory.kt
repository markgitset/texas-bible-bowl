package net.markdrew.biblebowl.generation.review

/** Days until an item comes back, by the level it just reached. A miss (level 0) is back the next day. */
private val daysUntilDue = listOf(1, 1, 2, 5, 10, 21)

private const val STRONG_LEVEL = 3

/**
 * How well one person knows one item. [level] runs from 0 (just missed) to 5; [dueDay] is the epoch day
 * it should be asked again. Days are always passed in, never read from a clock.
 */
data class MemoryState(val level: Int, val dueDay: Int) {

    /** Right when due on three separate days without a miss since. */
    val isStrong: Boolean get() = level >= STRONG_LEVEL

    fun isDue(today: Int): Boolean = dueDay <= today
}

/**
 * The memory after answering on [today]; the receiver is null for an item never answered before.
 * Right when due goes up a level, right early changes nothing (seeing it again the same day proves
 * little), and wrong starts over.
 */
fun MemoryState?.afterAnswer(correct: Boolean, today: Int): MemoryState = when {
    !correct -> atLevel(0, today)
    this == null -> atLevel(1, today)
    !isDue(today) -> this
    else -> atLevel((level + 1).coerceAtMost(daysUntilDue.lastIndex), today)
}

private fun atLevel(level: Int, today: Int) = MemoryState(level, today + daysUntilDue[level])
