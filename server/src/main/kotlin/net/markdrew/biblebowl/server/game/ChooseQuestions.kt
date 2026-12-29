package net.markdrew.biblebowl.server.game

import kotlinx.serialization.Serializable
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.model.AbsoluteVerseNum
import kotlin.random.Random

/** A question in a live game. Its passage is looked up from the verse [at] when it's shown, and never saved with the game. */
@Serializable
data class GameQuestion(val asked: PracticeQuestionDto, val at: AbsoluteVerseNum)

/**
 * The item keys of a game's questions, in the order they're asked: kind by kind in learning order. The kinds share
 * [count] evenly, with any extras going to the earlier ones, and when one runs short the others fill in. What [recent]
 * games didn't ask comes first. The same [random] seed gives the same game.
 */
fun chooseKeys(
    available: Map<PracticeKind, List<String>>,
    count: Int,
    recent: Set<String>,
    random: Random,
): List<String> {
    val left = available.toSortedMap().mapValues { (_, keys) ->
        val (asked, fresh) = keys.distinct().partition { it in recent }
        ArrayDeque(fresh.shuffled(random) + asked.shuffled(random))
    }
    val chosen = left.mapValues { mutableListOf<String>() }
    // One from each kind in turn, until there are enough or none are left.
    val turns = generateSequence { left.keys.filter { left.getValue(it).isNotEmpty() }.ifEmpty { null } }.flatten()
    for (kind in turns.take(count)) chosen.getValue(kind) += left.getValue(kind).removeFirst()
    return chosen.values.flatten()
}
