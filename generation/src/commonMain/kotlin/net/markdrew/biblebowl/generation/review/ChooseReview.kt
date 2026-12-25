package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.model.ChapterRef
import kotlin.random.Random

/** Something to ask about. A repeated heading or wording belongs to every chapter it's in. */
data class ReviewItem(val key: String, val kind: PracticeKind, val chapters: List<ChapterRef>)

/**
 * The [count] items for [today]'s review, from chapters up to and including [through]: up to [maxDue] that are
 * due, weakest first, and the rest new, in learning order. Either fills in when the other runs short, and the
 * review is shorter when there isn't enough of both. The same [random] seed gives the same review.
 */
fun chooseReview(
    items: List<ReviewItem>,
    memory: Map<String, MemoryState>,
    through: ChapterRef,
    today: Int,
    random: Random,
    count: Int = 20,
    maxDue: Int = 15,
): List<ReviewItem> {
    val studied = items.filter { item -> item.chapters.any { it <= through } }
    val due = studied.dueWeakestFirst(memory, today)
    val new = studied.newInLearningOrder(memory, random) { item -> item.chapters.filter { it <= through }.max() }
    val newCount = (count - minOf(due.size, maxDue)).coerceAtMost(new.size)
    return (due.take(count - newCount) + new.take(newCount)).shuffled(random)
}

/**
 * [count] items to practice from one [chapter]: everything due, then new ones in learning order, then the
 * weakest of what isn't due yet.
 */
fun chooseChapterPractice(
    items: List<ReviewItem>,
    memory: Map<String, MemoryState>,
    chapter: ChapterRef,
    today: Int,
    random: Random,
    count: Int = 20,
): List<ReviewItem> {
    val here = items.filter { chapter in it.chapters }
    val notDue = here.filter { memory[it.key]?.isDue(today) == false }.weakestFirst(memory)
    val inOrder = here.dueWeakestFirst(memory, today) + here.newInLearningOrder(memory, random) { chapter } + notDue
    return inOrder.take(count).shuffled(random)
}

private fun List<ReviewItem>.dueWeakestFirst(memory: Map<String, MemoryState>, today: Int): List<ReviewItem> =
    filter { memory[it.key]?.isDue(today) == true }.weakestFirst(memory)

private fun List<ReviewItem>.weakestFirst(memory: Map<String, MemoryState>): List<ReviewItem> =
    sortedWith(compareBy({ memory.getValue(it.key).level }, { memory.getValue(it.key).dueDay }, { it.key }))

/**
 * The never-answered items, by kind in learning order and then latest [chapterOf] first.
 *
 * A chapter can have far more details than anyone needs before moving on, so a kind with a target introduces
 * only that many per chapter at first. The rest wait until every kind has had its turn; otherwise a season
 * of details would come before the first fill in the blank.
 */
private fun List<ReviewItem>.newInLearningOrder(
    memory: Map<String, MemoryState>,
    random: Random,
    chapterOf: (ReviewItem) -> ChapterRef,
): List<ReviewItem> {
    val (seen, unseen) = partition { it.key in memory }
    val seenCounts = seen.groupingBy { it.kind to chapterOf(it) }.eachCount()
    val (now, later) = unseen.sortedBy { it.key }.shuffled(random)
        .groupBy { it.kind to chapterOf(it) }.entries
        .sortedWith(compareBy<Map.Entry<Pair<PracticeKind, ChapterRef>, *>> { it.key.first }.thenByDescending { it.key.second })
        .map { (group, items) ->
            val allowed = group.first.target?.let { (it - (seenCounts[group] ?: 0)).coerceAtLeast(0) } ?: items.size
            items.take(allowed) to items.drop(allowed)
        }
        .unzip()
    return now.flatten() + later.flatten()
}
