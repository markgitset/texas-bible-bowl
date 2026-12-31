package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.HeadStartSize
import kotlin.math.roundToInt

private const val RIGHT_POINTS = 1000
private const val SPEED_POINTS = 200

/** How long a slow connection may take before a claimed time is doubted. */
private const val SLOW_CONNECTION_MS = 3_000L

/** Expected to get this share right, or more: no head start. */
private const val STRONG_SHARE = 90

/** Head starts are never more than this part of the game's points: a fifth, per question. */
private const val MOST_PER_QUESTION = RIGHT_POINTS / 5

/** Fewer answers than this say too little about what someone knows. */
private const val ANSWERS_TO_GO_BY = 10

private const val MOST_A_SHARE_MOVES = 5

/** What an answer is worth. The [speedBonus] falls steadily to nothing at [limitMs], and never makes up for a wrong answer. */
fun points(correct: Boolean, elapsedMs: Long, limitMs: Long, speedBonus: Boolean): Int = when {
    !correct -> 0
    speedBonus -> RIGHT_POINTS + (SPEED_POINTS * (limitMs - elapsedMs.coerceIn(0, limitMs)) / limitMs).toInt()
    else -> RIGHT_POINTS
}

/**
 * The time to credit when a device says that it took [claimedMs] and its answer arrived [serverMs] after the choices
 * went out. The difference is the connection's fault, so it costs nothing, up to [SLOW_CONNECTION_MS].
 */
fun creditedMs(claimedMs: Long, serverMs: Long, limitMs: Long): Long =
    claimedMs.coerceAtLeast(serverMs - SLOW_CONNECTION_MS).coerceIn(0, limitMs)

/** The percentage that someone who has never played is expected to get right. No division means too young for one. */
fun startingShare(division: Division?): Int = when (division) {
    null -> 50
    Division.ELEMENTARY -> 55
    Division.JUNIOR -> 70
    Division.SENIOR -> 80
    Division.ADULT -> 85
}

/** The expected percentage after a game played alone: a small step from [before] toward how they did. */
fun shareAfterGame(before: Int, right: Int, answered: Int): Int {
    if (answered < ANSWERS_TO_GO_BY) return before
    val now = (100.0 * right / answered).roundToInt()
    return now.coerceIn(before - MOST_A_SHARE_MOVES, before + MOST_A_SHARE_MOVES)
}

/**
 * The expected percentage after all the races of one open game, from what it would be [without] them. Only first tries
 * count, because repeats are easier. Finishing a race says enough however few there were: otherwise someone who won
 * without a miss would keep their head start for good.
 */
fun shareAfterRaces(without: Int, firstRight: Int, firstTries: Int, hasFinished: Boolean): Int =
    if (firstTries == 0 || (firstTries < ANSWERS_TO_GO_BY && !hasFinished)) without
    else (100.0 * firstRight / firstTries).roundToInt().coerceIn(without - MOST_A_SHARE_MOVES, without + MOST_A_SHARE_MOVES)

/** Points to begin with for someone expected to get [share] percent right: half of what they'd fall behind [STRONG_SHARE]. */
fun headStart(share: Int, questions: Int): Int =
    questions * (RIGHT_POINTS * (STRONG_SHARE - share) / 100 / 2).coerceIn(0, MOST_PER_QUESTION)

fun headStart(size: HeadStartSize, questions: Int): Int = questions * when (size) {
    HeadStartSize.NONE -> 0
    HeadStartSize.SMALL -> MOST_PER_QUESTION / 4
    HeadStartSize.MEDIUM -> MOST_PER_QUESTION / 2
    HeadStartSize.LARGE -> MOST_PER_QUESTION
}

/** Best first, each with its place. Equal scores share one, and the places they used up are skipped: 1, 1, 3. */
fun <T> List<T>.ranked(score: (T) -> Int): List<Pair<Int, T>> {
    val best = sortedByDescending(score)
    return best.map { each -> best.indexOfFirst { score(it) == score(each) } + 1 to each }
}
