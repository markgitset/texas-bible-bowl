package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.model.ChapterRef

/** [strong] of the [needed] items of one [kind], and how many have been [started]. Neither exceeds [needed]. */
data class KindProgress(val kind: PracticeKind, val strong: Int, val started: Int, val needed: Int)

/** How well one person knows a [chapter]. [kinds] holds only the kinds the chapter has, in learning order. */
data class ChapterProgress(val chapter: ChapterRef, val percent: Int, val kinds: List<KindProgress>)

/**
 * Progress on [chapter] from its [items] and the person's [memory]. Each kind counts by its weight, shared out
 * among the kinds the chapter has. The percentage rounds down, so 100 always means finished.
 */
fun chapterProgress(chapter: ChapterRef, items: List<ReviewItem>, memory: Map<String, MemoryState>): ChapterProgress {
    val byKind = items.filter { chapter in it.chapters }.groupBy { it.kind }
    val kinds = byKind.entries.sortedBy { it.key }.map { (kind, ofKind) ->
        val needed = minOf(kind.target ?: ofKind.size, ofKind.size)
        KindProgress(
            kind,
            strong = ofKind.count { memory[it.key]?.isStrong == true }.coerceAtMost(needed),
            started = ofKind.count { it.key in memory }.coerceAtMost(needed),
            needed = needed,
        )
    }
    val totalWeight = kinds.sumOf { it.kind.weight }
    // Whole-number arithmetic over a common denominator, so rounding error can't turn 30% into 29%.
    val denominator = kinds.fold(1L) { product, it -> product * it.needed }
    val earned = kinds.sumOf { it.kind.weight * it.strong * (denominator / it.needed) }
    val percent = if (kinds.isEmpty()) 0 else (100 * earned / (denominator * totalWeight)).toInt()
    return ChapterProgress(chapter, percent, kinds)
}
