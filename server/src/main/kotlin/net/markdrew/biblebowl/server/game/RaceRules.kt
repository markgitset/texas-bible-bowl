package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.RACE_LAST_MINUTE_MS
import net.markdrew.biblebowl.api.RACE_MISS_MS
import net.markdrew.biblebowl.api.RACE_TO_WIN
import net.markdrew.biblebowl.server.game.GameResult.Ok
import net.markdrew.biblebowl.server.game.GameResult.Refused
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * What is different about a race: where each player starts, which question they get next, and how it ends. Pure, like
 * the rest of the rules in GameRules.kt.
 */

private const val COUNTDOWN_MS = 3_000L

/** The most that one question can count for, since a phone may be left on a table. */
private const val LONGEST_ANSWER_MS = 60_000L

/** How many others come before a missed question does again. */
private const val OTHERS_AFTER_A_MISS = 4

private const val FEWEST_QUESTIONS = OTHERS_AFTER_A_MISS + 1

/** With fewer different answers, guessing does too well. */
private const val FEWEST_ANSWERS = 4
private const val MOST_MISSED_SHOWN = 5

val GameState.isRace: Boolean get() = settings.mode == GameMode.RACE

// --- head starts ---------------------------------------------------------------

/** Players who usually get [percent] right or a little more, who start [atTen] in a race to ten. */
private enum class RaceLevel(val from: Int, val percent: Int, val atTen: Int) {
    TOP(90, 90, 0), HIGH(85, 85, 1), GOOD(75, 80, 2), MIDDLE(65, 70, 3), LOW(60, 60, 4), LOWEST(0, 55, 5);

    /**
     * Where they start in a race to [toWin]: wherever makes it as long for them, compared with the [TOP] level, as a race
     * to ten is.
     */
    fun start(toWin: Int): Int {
        val fair = questionsNeeded(10 - atTen) / TOP.questionsNeeded(10)
        return (0 until toWin).minBy { start -> abs(ln(questionsNeeded(toWin - start) / TOP.questionsNeeded(toWin) / fair)) }
    }

    /** How many questions it takes them, on average, to get [inARow]. */
    private fun questionsNeeded(inARow: Int): Double {
        val right = percent / 100.0
        return (1 - right.pow(inARow)) / (right.pow(inARow) * (1 - right))
    }
}

private val starts: Map<Int, Map<RaceLevel, Int>> = RACE_TO_WIN.associateWith { toWin -> RaceLevel.entries.associateWith { it.start(toWin) } }

/** Where someone expected to get [share] percent right starts. */
fun raceStart(share: Int, toWin: Int): Int = starts.getValue(toWin).getValue(RaceLevel.entries.first { share >= it.from })

fun raceStart(size: HeadStartSize, toWin: Int): Int = starts.getValue(toWin).getValue(
    when (size) {
        HeadStartSize.NONE -> RaceLevel.TOP
        HeadStartSize.SMALL -> RaceLevel.GOOD
        HeadStartSize.MEDIUM -> RaceLevel.MIDDLE
        HeadStartSize.LARGE -> RaceLevel.LOWEST
    },
)

/** Where [player] starts, and goes back to after a miss. A team has the average of its members', and guests have none. */
fun GameState.raceStart(player: GamePlayer): Int = when {
    !settings.headStarts -> 0
    player.size != null -> raceStart(player.size, settings.toWin)
    else -> player.members.map { member -> member.share?.let { raceStart(it, settings.toWin) } ?: 0 }.average().roundToInt()
}

// --- whose question is next ----------------------------------------------------

/**
 * One player's questions, by index, in the order they come. All of them come once before any comes again, except that a
 * missed one is back after four others. The same [seed] and answers always give the same order.
 */
class RaceDeck(private val count: Int, seed: Long) {
    private val random = Random(seed)
    private val coming = ArrayDeque((0 until count).shuffled(random))

    var current: Int = coming.removeFirst()
        private set

    fun answer(correct: Boolean) {
        if (correct) {
            if (coming.isEmpty()) {
                addTheRest()
                putCurrentBack(random.nextInt(OTHERS_AFTER_A_MISS, maxOf(count, FEWEST_QUESTIONS)))
            }
        } else {
            if (coming.size < OTHERS_AFTER_A_MISS) addTheRest()
            putCurrentBack(OTHERS_AFTER_A_MISS)
        }
        current = coming.removeFirst()
    }

    private fun addTheRest() {
        coming += ((0 until count) - coming.toSet() - current).shuffled(random)
    }

    private fun putCurrentBack(after: Int) = coming.add(after.coerceAtMost(coming.size), current)
}

/**
 * [player]'s questions up to now, which needs all their answers. The order is the race's, not the player's, so that nobody
 * draws the harder questions. Only their own misses, coming back, set them apart.
 */
fun GameState.deck(player: GamePlayer): RaceDeck =
    RaceDeck(questions.size, seed = code.hashCode() * 31L + asking).also { deck -> player.raced.forEach { deck.answer(it.correct) } }

fun GameState.firstQuestion(player: GamePlayer): Int = deck(player.copy(raced = emptyList())).current

// --- racing --------------------------------------------------------------------

/** Right in a row, head start included. */
fun GameState.run(player: GamePlayer): Int = player.raced.lastOrNull()?.run ?: raceStart(player)

fun GameState.finishedAt(player: GamePlayer): Long? = player.raced.lastOrNull()?.takeIf { it.run >= settings.toWin }?.answeredAt

private val GameState.racers: List<GamePlayer> get() = players.filter { !it.isWaiting }

/** How long until [player] may answer, after a miss. */
fun racePauseMs(player: GamePlayer, now: Long): Long =
    player.raced.lastOrNull()?.takeIf { !it.correct }?.let { (it.answeredAt + RACE_MISS_MS - now).coerceIn(0, RACE_MISS_MS) } ?: 0

internal fun GameState.startRace(now: Long): GameState = copy(asking = asking + 1).to(GamePhase.COUNTDOWN, now, COUNTDOWN_MS)

/**
 * Takes a player's answer to their own question [number], in the race that began as number [asking]. The first one
 * stands; sending another changes nothing.
 */
fun GameState.raceAnswer(playerId: String, asking: Int, number: Int, choice: Int, elapsedMs: Long, now: Long): GameResult {
    val player = players.find { it.id == playerId } ?: return notPlaying()
    val last = player.raced.lastOrNull()
    return when {
        asking != this.asking || !isRace -> raceOver()
        number < player.raced.size -> Ok(this)
        phase == GamePhase.COUNTDOWN -> Refused("too_early", "The race hasn't started")
        phase != GamePhase.RACING || player.isWaiting || finishedAt(player) != null || phaseEndsAt.let { it != null && now >= it } -> raceOver()
        number > player.raced.size -> notNow()
        racePauseMs(player, now) > 0 -> Refused("too_early", "The next question isn't out yet")
        else -> {
            val deck = deck(player)
            val question = last?.next ?: deck.current // what their screen showed, whatever the order is now
            val asked = questions[question].asked
            if (choice !in asked.choices.indices) return noSuchChoice()
            val correct = choice == asked.correctChoice
            deck.answer(correct)
            val run = if (correct) run(player) + 1 else raceStart(player)
            val answer = RaceAnswer(
                number, question, choice, correct,
                elapsedMs = elapsedMs.coerceAtMost(now - (last?.answeredAt ?: phaseStartedAt)).coerceIn(0, LONGEST_ANSWER_MS),
                answeredAt = now, run = run, best = maxOf(run, last?.best ?: 0), next = deck.current,
            )
            change(playerId) { it.copy(raced = it.raced + answer) }
        }
    }
}

/** Starts the last minute, though nobody has won. It can't be started twice, and nothing adds time to it. */
fun GameState.lastMinute(asking: Int, now: Long): GameResult =
    if (phase != GamePhase.RACING || asking != this.asking || phaseEndsAt != null) notNow() else Ok(lastMinuteFrom(now))

private fun GameState.lastMinuteFrom(start: Long): GameState = copy(phaseEndsAt = start + RACE_LAST_MINUTE_MS + LATE_ARRIVALS_MS)

/** What time has made due in the 3-2-1 or the race. [connected] is everyone who isn't known to have gone. */
internal fun GameState.raceTick(now: Long, connected: Set<String>): GameState {
    if (phase == GamePhase.COUNTDOWN) return when {
        isInterrupted(now) -> to(GamePhase.COUNTDOWN, now, COUNTDOWN_MS)
        phaseEndsAt.let { it != null && now >= it } -> to(GamePhase.RACING, now, lasting = null)
        else -> this
    }
    val won = racers.mapNotNull(::finishedAt).minOrNull()
    val timed = when {
        phaseEndsAt != null -> this
        won == null -> return this
        else -> lastMinuteFrom(won).let { if (it.isInterrupted(now)) lastMinuteFrom(now) else it }
    }
    return when {
        racers.all { finishedAt(it) != null } -> timed.endRace(now)
        // Nobody could play while no server was there.
        timed.isInterrupted(now) -> lastMinuteFrom(now)
        now >= checkNotNull(timed.phaseEndsAt) || racers.all { finishedAt(it) != null || it.id !in connected } -> timed.endRace(now)
        else -> timed
    }
}

private fun GameState.endRace(now: Long): GameState {
    val placed = racers.filter { racer -> racer.raced.lastOrNull().let { it != null && it.best > raceStart(racer) } }
    val finishers = placed.filter { finishedAt(it) != null }.ranked { -raceTimeMs(it) }
    val others = placed.filter { finishedAt(it) == null }.ranked { it.raced.last().best }.map { (place, player) -> place + finishers.size to player }
    val finishes = (finishers + others).map { (place, player) ->
        GameFinish(player.id, place, score = player.raced.last().best, timeMs = finishedAt(player)?.let { raceTimeMs(player).toLong() })
    }
    return endedWith(finishes, now)
}

/** From the start of the race to when [player] finished it. */
private fun GameState.raceTimeMs(player: GamePlayer): Int = (checkNotNull(finishedAt(player)) - phaseStartedAt).toInt()

/** [player]'s place so far, once they have finished. */
fun GameState.racePlace(player: GamePlayer): Int? =
    finishedAt(player)?.let { mine -> racers.count { other -> finishedAt(other).let { it != null && it < mine } } + 1 }

// --- afterward -------------------------------------------------------------------

private val GamePlayer.firstTries: List<RaceAnswer> get() = raced.distinctBy { it.question }

/** How many questions they missed and later got right. */
internal val GamePlayer.comebacks: Int
    get() = raced.filterNot { it.correct }.distinctBy { it.question }
        .count { miss -> raced.dropWhile { it !== miss }.any { it.question == miss.question && it.correct } }

/**
 * Up to five that the largest shares of players missed on their first try, most missed first. What only one player was asked
 * comes last, so that one person's miss doesn't outrank a question that several people were asked.
 */
fun GameState.mostMissed(): List<GameQuestion> {
    val tries = players.flatMap { it.firstTries }.groupBy({ it.question }, { it.correct }).filterValues { false in it }
    return tries.entries.sortedWith(
        compareBy<Map.Entry<Int, List<Boolean>>> { (_, all) -> all.size == 1 }
            .thenByDescending { (_, all) -> all.count { !it } / all.size.toDouble() }
            .thenByDescending { (_, all) -> all.size },
    ).take(MOST_MISSED_SHOWN).map { questions[it.key] }
}

/** True when [answer] is the first time that [player] has been asked that question since this game was opened. */
fun GameState.isFirstTry(player: GamePlayer, answer: RaceAnswer): Boolean =
    !player.tally.hasMet(keyOf(answer)) && player.raced.first { it.question == answer.question } == answer

private fun RaceTally.hasMet(key: String) = key in met || key in seen

private fun GameState.keyOf(answer: RaceAnswer): String = questions[answer.question].asked.itemKey

/** [player]'s tally with this race in it, and what it says they can now be expected to get right. */
private fun GameState.tallied(player: GamePlayer): Pair<RaceTally, Int?> {
    val fresh = player.firstTries.filterNot { player.tally.hasMet(keyOf(it)) }
    val tally = player.tally.run {
        copy(
            met = met + fresh.map(::keyOf), firstRight = firstRight + fresh.count { it.correct },
            hasFinished = hasFinished || finishedAt(player) != null,
        )
    }
    val before = player.members.singleOrNull()?.share?.takeIf { !player.isTeam } ?: return tally to null
    val after = shareAfterRaces(before - tally.moved, tally.firstRight, tally.met.size, tally.hasFinished)
    return tally.copy(moved = tally.moved + after - before) to after
}

/** Null for a team, and for someone who sat this race out. */
internal fun GameState.shareAfterRaces(player: GamePlayer): Int? = if (player.raced.isEmpty()) null else tallied(player).second

/** Ready for another game, with this one counted for any races to come. */
internal fun GameState.afterRace(player: GamePlayer): GamePlayer = player.copy(
    raced = emptyList(),
    isWaiting = false,
    tally = when {
        player.raced.isNotEmpty() -> tallied(player).first
        isRace || phase != GamePhase.PODIUM -> player.tally
        else -> player.tally.copy(seen = player.tally.seen + questions.drop(player.from).map { it.asked.itemKey })
    },
)

/** Back to the lobby, with the same players and questions. */
fun GameState.raceAgain(): GameResult =
    if (phase != GamePhase.PODIUM || !isRace) notNow() else Ok(startedOver().copy(phase = GamePhase.LOBBY))

// --- setting one up ------------------------------------------------------------

/** Why these questions can't make a race, if they can't. */
internal fun List<GameQuestion>.raceProblem(): Refused? {
    val answers = map { (asked) -> asked.choices[checkNotNull(asked.correctChoice)] }.toSet()
    return if (size >= FEWEST_QUESTIONS && answers.size >= FEWEST_ANSWERS) null
    else Refused("too_few", "There isn't enough in that reading for a race. Choose more verses or another kind of question.")
}

private fun raceOver() = Refused("question_over", "The race is over")
