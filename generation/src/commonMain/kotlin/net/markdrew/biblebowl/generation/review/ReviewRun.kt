package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.MAX_PRACTICE_ATTEMPTS

/** How many other questions come between a miss and its return. */
private const val OTHERS_BEFORE_RETURN = 3

/**
 * One sitting of [total] questions: which to show next. A missed question comes back after a few others, until it's
 * right or out of tries. [saved] holds the answers from before a reload: right or wrong for each try, by question.
 */
class ReviewRun(val total: Int, saved: Map<Int, List<Boolean>> = emptyMap()) {

    /** Try number [attempt], from 0, at question [index]. */
    data class Position(val index: Int, val attempt: Int)

    private val tries = List(total) { saved[it].orEmpty().toMutableList() }
    private val waiting = ArrayDeque(
        tries.indices.filter { tries[it].isEmpty() } + tries.indices.filter { tries[it].isNotEmpty() && isUnfinished(it) },
    )

    /** What to show now; null when finished. */
    val current: Position? get() = waiting.firstOrNull()?.let { Position(it, tries[it].size) }

    val firstTryRight: Int get() = tries.count { it.firstOrNull() == true }

    /** Questions answered at least once. */
    val answered: Int get() = tries.count { it.isNotEmpty() }

    /** Records the answer to [current], and returns the position it was for. */
    fun answer(correct: Boolean): Position {
        val position = checkNotNull(current) { "nothing left to answer" }
        val index = waiting.removeFirst()
        tries[index] += correct
        if (isUnfinished(index)) waiting.add(minOf(OTHERS_BEFORE_RETURN, waiting.size), index)
        return position
    }

    private fun isUnfinished(index: Int) = true !in tries[index] && tries[index].size < MAX_PRACTICE_ATTEMPTS
}
