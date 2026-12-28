package net.markdrew.biblebowl.generation.review

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef

internal fun ch(chapter: Int) = ChapterRef(Book.ACT, chapter)

internal fun item(kind: PracticeKind, chapter: Int, n: Int) = ReviewItem("$kind:$chapter:$n", kind, listOf(ch(chapter)))

/** [count] items of [kind] in [chapter], numbered from 1. */
internal fun items(kind: PracticeKind, chapter: Int, count: Int) = (1..count).map { item(kind, chapter, it) }

/** A memory with every one of [items] in the same [state]. */
internal fun remember(items: List<ReviewItem>, state: MemoryState) = items.associate { it.key to state }
