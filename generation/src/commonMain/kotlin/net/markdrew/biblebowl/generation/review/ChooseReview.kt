package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.model.ChapterRef
import kotlin.random.Random

/** Something to ask about. A repeated heading or wording belongs to every chapter it's in. */
data class ReviewItem(val key: String, val kind: PracticeKind, val chapters: List<ChapterRef>)

const val REVIEW_SIZE = 20

/** The due items a review has room for beside its usual share of new ones. */
private const val DUE_SHARE = 15

/** The due items asked of someone falling behind, which leaves room for only a couple of new ones. */
private const val DUE_SHARE_WHEN_BEHIND = 18

/**
 * The [REVIEW_SIZE] items for [today]'s review, from chapters up to and including [through]: up to [DUE_SHARE] that
 * are due, weakest first, and the rest new, in learning order. Either fills in when the other runs short, and the
 * review is shorter when there isn't enough of both. The same [random] seed gives the same review.
 *
 * When more than [DUE_SHARE] of what's due isn't strong yet, there are fewer new ones. Otherwise someone who misses
 * four in ten would be handed new items faster than any could get strong, and see no progress all season.
 */
fun chooseReview(
    items: List<ReviewItem>,
    memory: Map<String, MemoryState>,
    through: ChapterRef,
    today: Int,
    random: Random,
): List<ReviewItem> {
    val studied = items.filter { item -> item.chapters.any { it <= through } }
    val due = studied.dueWeakestFirst(memory, today)
    val new = studied.newInLearningOrder(memory, random) { item -> item.chapters.filter { it <= through }.max() }
    val behind = due.count { !memory.getValue(it.key).isStrong } > DUE_SHARE
    val dueShare = if (behind) DUE_SHARE_WHEN_BEHIND else DUE_SHARE
    val newCount = (REVIEW_SIZE - minOf(due.size, dueShare)).coerceAtMost(new.size)
    return (due.take(REVIEW_SIZE - newCount) + new.take(newCount)).shuffled(random)
}

/**
 * [REVIEW_SIZE] items to practice from one [chapter]: everything due, then new ones in learning order, then the
 * weakest of what isn't due yet.
 */
fun chooseChapterPractice(
    items: List<ReviewItem>,
    memory: Map<String, MemoryState>,
    chapter: ChapterRef,
    today: Int,
    random: Random,
): List<ReviewItem> {
    val here = items.filter { chapter in it.chapters }
    val notDue = here.filter { memory[it.key]?.isDue(today) == false }.weakestFirst(memory)
    val inOrder = here.dueWeakestFirst(memory, today) + here.newInLearningOrder(memory, random) { chapter } + notDue
    return inOrder.take(REVIEW_SIZE).shuffled(random)
}

private fun List<ReviewItem>.dueWeakestFirst(memory: Map<String, MemoryState>, today: Int): List<ReviewItem> =
    filter { memory[it.key]?.isDue(today) == true }.weakestFirst(memory)

private fun List<ReviewItem>.weakestFirst(memory: Map<String, MemoryState>): List<ReviewItem> =
    sortedWith(compareBy({ memory.getValue(it.key).level }, { memory.getValue(it.key).dueDay }, { it.kind }, { it.key }))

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
