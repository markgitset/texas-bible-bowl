package net.markdrew.biblebowl.api

import kotlinx.serialization.Serializable

/**
 * What a practice question is about, declared in the order to learn a book: which chapter each heading
 * is in, what happens under each heading, then the details.
 *
 * [weight] is the kind's share of a chapter's progress; the weights add up to 100. [target] is how many
 * strong items of this kind a chapter needs to be complete, or null when it needs all of them.
 */
@Serializable
enum class PracticeKind(val label: String, val weight: Int, val target: Int?) {
    HEADING("Headings", 40, null),
    WHAT_HAPPENS("What happens", 30, null),
    DETAIL("Details", 20, 10),
    FILL_BLANK("Fill in the blank", 10, 5),
}
