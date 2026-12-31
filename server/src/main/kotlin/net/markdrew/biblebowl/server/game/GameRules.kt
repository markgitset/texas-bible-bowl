package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GAME_SECONDS
import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.MAX_GAME_QUESTIONS
import net.markdrew.biblebowl.api.PodiumPlaceDto
import net.markdrew.biblebowl.api.RACE_TO_WIN
import net.markdrew.biblebowl.server.game.GameResult.Ok
import net.markdrew.biblebowl.server.game.GameResult.Refused
import kotlin.math.roundToInt

/*
 * The rules of a live game. Each function takes the game as it is and returns it as it becomes. None reads a clock or
 * keeps anything, so whichever server is asked, and however often, the outcome is the same.
 */

private const val MOST_PLAYERS = 50
private const val MOST_IN_A_TEAM = 10
private const val LONGEST_NAME = 20

/** As typed, before spaces are tidied. */
private const val LONGEST_TYPED_NAME = 100

/** How long a question shows before its choices: this, and more for each character, up to the longest. */
private const val READING_MS = 3_000L
private const val READING_MS_PER_CHARACTER = 50L
private const val LONGEST_READING_MS = 10_000L

/** After the clock runs out, for answers still on their way. */
internal const val LATE_ARRIVALS_MS = 2_000L

/** This long past a question's end, no server can have been running it, and its players may have had no chance. */
private const val INTERRUPTED_AFTER_MS = 5_000L

private const val AUTO_MS_WHEN_MOST_WERE_RIGHT = 5_000L
private const val AUTO_MS_WHEN_MOST_MISSED = 12_000L
private const val REVEAL_MS = 2_000L
private const val FEWEST_TO_REPLAY = 5

/** Any kind of space, and characters that show as nothing at all, which could make two names look the same. */
private val spaces = Regex("[\\s\\p{Z}]+")
private val invisible = Regex("\\p{Cf}")

// --- reading a game ------------------------------------------------------------

val GameState.limitMs: Long get() = settings.seconds * 1000L

/** The question's results are out. Until then nothing may show who was right. */
val GameState.isAnswerShown: Boolean get() = phase == GamePhase.ANSWER || phase == GamePhase.PODIUM

/** Points [player] begins with, or how many in a row in a race. A team has the average of its members', and guests have none. */
fun GameState.headStart(player: GamePlayer): Int = when {
    isRace -> raceStart(player)
    !settings.headStarts -> 0
    player.size != null -> headStart(player.size, questions.size)
    else -> player.members.sumOf { member -> member.share?.let { headStart(it, questions.size) } ?: 0 } / player.members.size
}

fun GameState.score(player: GamePlayer): Int = headStart(player) + player.answers.values.sumOf { it.points }

/** The podium's places as far as they've been shown, from the lowest. After a tie, some places stay empty. */
fun GameState.podium(): List<PodiumPlaceDto> = podiumPlaces().take(podiumShown).filter { it.names.isNotEmpty() }

/** Without anyone the host has removed since. */
private fun GameState.podiumPlaces(): List<PodiumPlaceDto> = finishes.filter { it.place <= 3 }.groupBy { it.place }
    .map { (place, sharing) ->
        val there = sharing.mapNotNull { (id) -> players.find { it.id == id } }
        PodiumPlaceDto(
            place, there.map { it.name }, sharing.first().score, sharing.first().timeMs,
            percents = if (isRace) there.map { it.percentRight() } else emptyList(),
        )
    }
    .sortedByDescending { it.place }

fun GameState.awards(): GameAwardsDto {
    fun best(least: Int, count: (GamePlayer) -> Int): Pair<List<String>, Int> {
        val most = players.maxOfOrNull(count)?.takeIf { it >= least } ?: return emptyList<String>() to 0
        return players.filter { count(it) == most }.map { it.name } to most
    }
    val (mostRight, right) = best(least = 1) { it.right }
    if (isRace) return GameAwardsDto(mostRight, right, comeback = best(least = 1) { it.comebacks }.first)
    val (longestRun, run) = best(least = 2) { it.longestRun() }
    return GameAwardsDto(mostRight, right, longestRun, run)
}

val GamePlayer.right: Int get() = answers.values.count { it.correct } + raced.count { it.correct }

/** Of all their answers in a race. 100 only when they missed nothing. */
private fun GamePlayer.percentRight(): Int =
    if (raced.isEmpty() || right == raced.size) 100 else (100.0 * right / raced.size).roundToInt().coerceAtMost(99)

private fun GamePlayer.longestRun(): Int {
    var run = 0
    return (0..(answers.keys.maxOrNull() ?: 0)).maxOf { index ->
        run = if (answers[index]?.correct == true) run + 1 else 0
        run
    }
}

/**
 * The questions worth asking again, in the order they were asked: whatever at least a third missed, and if that isn't
 * five, the most missed of the rest. Saying nothing counts as a miss, but not before someone joined or after their last
 * answer, since they may have left.
 */
fun GameState.missed(): List<GameQuestion> {
    val shares = questions.indices.associateWith { index ->
        val playing = players.filter { index in it.from..(it.answers.keys.maxOrNull() ?: -1) }
        if (playing.isEmpty()) 0.0 else playing.count { it.answers[index]?.correct != true } / playing.size.toDouble()
    }.filterValues { it > 0 }
    val byAThird = shares.filterValues { it >= 1 / 3.0 }.keys
    val mostMissed = shares.keys.sortedByDescending { shares.getValue(it) }.take(FEWEST_TO_REPLAY)
    return (if (byAThird.size >= FEWEST_TO_REPLAY) byAThird else mostMissed).sorted().map { questions[it] }
}

/** A share that a game has changed. [isKept] as in [GameMember.isShareKept], before the game. */
data class MovedShare(val personId: String, val before: Int, val isKept: Boolean, val after: Int)

/**
 * What each person is now expected to get right, where this game changes it: only once it's over, and only
 * for whoever played all of it alone. A replay asks what people have just been told, so it says nothing. Races have
 * rules of their own, in [shareAfterRaces].
 */
fun GameState.newShares(): List<MovedShare> {
    if (phase != GamePhase.PODIUM || isReplay) return emptyList()
    return players.filter { !it.isTeam && (isRace || it.from == 0) }.mapNotNull { player ->
        val member = player.members.single()
        val personId = member.personId ?: return@mapNotNull null
        val before = member.share ?: return@mapNotNull null
        val after = if (isRace) shareAfterRaces(player) ?: before
        else shareAfterGame(before, right = player.right, answered = player.answers.size)
        if (after == before) null else MovedShare(personId, before, member.isShareKept, after)
    }
}

// --- before the game -----------------------------------------------------------

fun GameState.withQuestions(questions: List<GameQuestion>, settings: GameSettingsDto): GameResult =
    when {
        phase != GamePhase.SETUP -> notNow()
        else -> settings.problem() ?: (if (settings.mode == GameMode.RACE) questions.raceProblem() else null)
            ?: Ok(copy(questions = questions, settings = settings))
    }

/** What's wrong with these, if anything, that shows without choosing any questions. */
fun GameSettingsDto.problem(): Refused? = when {
    mode == GameMode.RACE && toWin !in RACE_TO_WIN ->
        Refused("bad_settings", "Choose from ${RACE_TO_WIN.first} to ${RACE_TO_WIN.last} right in a row")
    seconds in GAME_SECONDS && questions in 1..MAX_GAME_QUESTIONS -> null
    else -> Refused("bad_settings", "Choose ${GAME_SECONDS.joinToString()} seconds, and up to $MAX_GAME_QUESTIONS questions")
}

/** Puts [question] in place of the one [at] that index. */
fun GameState.swap(at: Int, question: GameQuestion): GameResult = when {
    phase != GamePhase.SETUP -> notNow()
    at !in questions.indices -> Refused("no_such_question", "There's no such question")
    else -> Ok(copy(questions = questions.mapIndexed { index, old -> if (index == at) question else old }))
}

fun GameState.openLobby(): GameResult = when {
    phase != GamePhase.SETUP -> notNow()
    questions.isEmpty() -> Refused("no_questions", "There's nothing to ask about that reading. Choose more verses or another kind of question.")
    else -> Ok(copy(phase = GamePhase.LOBBY))
}

// --- players ---------------------------------------------------------------------

/**
 * Adds [player]. A key that is already here is the same request again, and changes nothing. Someone signed in who is
 * already playing alone gets their own place back on the new device, whose key replaces the old one's.
 */
fun GameState.join(player: GamePlayer): GameResult {
    if (players.any { it.key == player.key }) return Ok(this)
    val people = player.members.mapNotNull { it.personId }
    val already = players.filter { each -> each.members.any { it.personId in people } }
    if (!player.isTeam) already.singleOrNull { !it.isTeam }?.let { mine -> return change(mine.id) { it.copy(key = player.key) } }
    if (already.isNotEmpty() || people.toSet().size < people.size) return Refused("already_here", "Someone on this device is already playing")
    val name = cleanName(player.name)
    val members = player.members.map { member -> cleanName(member.name)?.let { member.copy(name = it) } }
    return when {
        locked -> Refused("locked", "The host isn't letting anyone else in")
        players.size >= MOST_PLAYERS -> Refused("full", "This game is full")
        members.isEmpty() || members.size > (if (player.isTeam) MOST_IN_A_TEAM else 1) -> badTeam()
        name == null || null in members -> badName()
        isTaken(name) -> nameTaken()
        else -> {
            val from = if (isAnswerShown) index + 1 else index
            // A race lets people in until its last minute.
            val isWaiting = isRace && (phase == GamePhase.PODIUM || (phase == GamePhase.RACING && phaseEndsAt != null))
            val new = player.copy(name = name, members = members.filterNotNull(), from = from, isWaiting = isWaiting)
            Ok(copy(players = players + new))
        }
    }
}

/** Refuses a request to join that is too big to be real, before anyone waits for it. The rest is up to [join]. */
fun JoinRequest.problem(): Refused? = when {
    members.size > MOST_IN_A_TEAM -> badTeam()
    (members.map { it.name } + name).any { it.length > LONGEST_TYPED_NAME } -> badName()
    else -> null
}

fun GameState.rename(id: String, name: String): GameResult {
    val new = cleanName(name)
    return when {
        new == null -> badName()
        isTaken(new, exceptFor = id) -> nameTaken()
        else -> change(id) { it.copy(name = new, members = if (it.isTeam) it.members else it.members.map { me -> me.copy(name = new) }) }
    }
}

fun GameState.remove(id: String): GameResult =
    if (players.none { it.id == id }) notPlaying() else Ok(copy(players = players.filter { it.id != id }))

fun GameState.lock(on: Boolean): GameResult = Ok(copy(locked = on))

/** The host's choice of head start, or null to go back to the one worked out. A race keeps the ones it began with. */
fun GameState.setHeadStart(id: String, size: HeadStartSize?): GameResult =
    if (isPlaying && isRace) notNow() else change(id) { it.copy(size = size) }

/** From when the first question may be seen until it, or the race, ends. */
private val GameState.isPlaying: Boolean
    get() = phase == GamePhase.READING || phase == GamePhase.ANSWERING || phase == GamePhase.COUNTDOWN || phase == GamePhase.RACING

internal fun GameState.change(id: String, change: (GamePlayer) -> GamePlayer): GameResult =
    if (players.none { it.id == id }) notPlaying() else Ok(copy(players = players.map { if (it.id == id) change(it) else it }))

private fun cleanName(name: String): String? = name.replace(invisible, "").replace(spaces, " ").trim().takeIf { it.length in 1..LONGEST_NAME }

private fun GameState.isTaken(name: String, exceptFor: String? = null): Boolean =
    players.any { it.id != exceptFor && it.name.equals(name, ignoreCase = true) }

// --- playing -----------------------------------------------------------------------

/**
 * The host's button: starts the game, ends the question early, or goes on from an answer. [phase] and [asking] say what
 * was on screen when it was tapped. If the game has moved on since, or on a second tap, nothing happens.
 */
fun GameState.next(phase: GamePhase, asking: Int, now: Long): GameResult = when {
    phase != this.phase || asking != this.asking -> notNow()
    phase == GamePhase.LOBBY -> Ok(if (isRace) startRace(now) else ask(0, now))
    phase == GamePhase.ANSWERING -> Ok(if (isInterrupted(now)) interrupted(now) else showAnswer(now))
    phase == GamePhase.ANSWER -> Ok(goOn(now))
    phase == GamePhase.INTERRUPTED -> Ok(ask(index, now))
    else -> notNow()
}

/** The question should have ended so long ago that no server can have been running it. */
internal fun GameState.isInterrupted(now: Long): Boolean = phaseEndsAt.let { it != null && now - it > INTERRUPTED_AFTER_MS }

internal fun GameState.to(phase: GamePhase, now: Long, lasting: Long?) =
    copy(phase = phase, phaseStartedAt = now, phaseEndsAt = lasting?.let { now + it }, held = false)

private fun GameState.ask(index: Int, now: Long): GameState {
    val reading = READING_MS + READING_MS_PER_CHARACTER * questions[index].asked.prompt.length
    return copy(index = index, asking = asking + 1).to(GamePhase.READING, now, reading.coerceAtMost(LONGEST_READING_MS))
}

private fun GameState.showAnswer(now: Long): GameState = to(GamePhase.ANSWER, now, autoMs())

private fun GameState.goOn(now: Long): GameState {
    if (index + 1 in questions.indices) return ask(index + 1, now)
    // Someone who came after the last question has no place.
    val finishes = players.filter { it.from in questions.indices }.ranked(::score)
        .map { (place, player) -> GameFinish(player.id, place, score(player)) }
    return endedWith(finishes, now)
}

/** The podium, ready to show its places one by one. */
internal fun GameState.endedWith(finishes: List<GameFinish>, now: Long): GameState =
    copy(finishes = finishes).to(GamePhase.PODIUM, now, REVEAL_MS.takeIf { finishes.isNotEmpty() })

/** How long Auto leaves this question's answer up; null when it's off. */
private fun GameState.autoMs(): Long? {
    if (!settings.auto) return null
    val answers = players.mapNotNull { it.answers[index] }
    return if (answers.count { it.correct } * 2 > answers.size) AUTO_MS_WHEN_MOST_WERE_RIGHT else AUTO_MS_WHEN_MOST_MISSED
}

/** Turns Auto on or off. At an answer, its wait starts now. */
fun GameState.setAuto(on: Boolean, now: Long): GameResult {
    val set = copy(settings = settings.copy(auto = on))
    return Ok(if (phase == GamePhase.ANSWER) set.copy(held = false, phaseEndsAt = set.autoMs()?.let { now + it }) else set)
}

/** Keeps this answer up until the host goes on, leaving Auto on for the next. */
fun GameState.hold(): GameResult =
    if (phase != GamePhase.ANSWER || !settings.auto) notNow() else Ok(copy(held = true, phaseEndsAt = null))

/**
 * Takes a player's answer to the question they were shown as number [asking]. The first one stands; sending another
 * changes nothing.
 * [elapsedMs] is what the player's device measured from when it showed the choices.
 */
fun GameState.answer(playerId: String, asking: Int, choice: Int, elapsedMs: Long, now: Long): GameResult {
    val isThisOne = asking == this.asking
    val player = players.find { it.id == playerId }
    val endsAt = phaseEndsAt
    return when {
        player == null -> notPlaying()
        isThisOne && index in player.answers -> Ok(this)
        isThisOne && phase == GamePhase.READING -> Refused("too_early", "The choices aren't out yet")
        !isThisOne || phase != GamePhase.ANSWERING || (endsAt != null && now >= endsAt) ->
            Refused("question_over", "That question is over")
        choice !in questions[index].asked.choices.indices -> noSuchChoice()
        else -> {
            val correct = choice == questions[index].asked.correctChoice
            val credited = creditedMs(elapsedMs, now - phaseStartedAt, limitMs)
            val answer = GameAnswer(choice, correct, credited, points(correct, credited, limitMs, settings.speedBonus))
            change(playerId) { it.copy(answers = it.answers + (index to answer)) }
        }
    }
}

/**
 * Brings on whatever is due at [now]: the choices, the end of a question, Auto's next question, or the next place on
 * the podium. Returns the same game when nothing is.
 *
 * [connected] is everyone whose device has been there since the choices came out, even if it isn't now. Otherwise the
 * first phone to find its way back after a break in the connection could end the question for all the others. In a race it
 * is everyone who isn't known to have gone.
 */
fun GameState.tick(now: Long, connected: Set<String>, hostHere: Boolean): GameState {
    if (phase == GamePhase.COUNTDOWN || phase == GamePhase.RACING) return raceTick(now, connected)
    val overdue = phaseEndsAt?.let { now - it } ?: return this
    return when (phase) {
        GamePhase.READING -> when {
            isInterrupted(now) -> interrupted(now)
            overdue >= 0 -> to(GamePhase.ANSWERING, now, limitMs + LATE_ARRIVALS_MS)
            else -> this
        }
        GamePhase.ANSWERING -> {
            val here = players.filter { it.id in connected }
            when {
                isInterrupted(now) -> interrupted(now)
                overdue >= 0 || (here.isNotEmpty() && here.all { index in it.answers }) -> showAnswer(now)
                else -> this
            }
        }
        GamePhase.ANSWER -> when {
            overdue < 0 -> this
            hostHere && !isInterrupted(now) -> goOn(now)
            else -> copy(held = true, phaseEndsAt = null)
        }
        GamePhase.PODIUM ->
            if (overdue < 0 || !hostHere) this
            else copy(podiumShown = podiumShown + 1, phaseEndsAt = (now + REVEAL_MS).takeIf { podiumShown + 1 < podiumPlaces().size })
        GamePhase.SETUP, GamePhase.LOBBY, GamePhase.INTERRUPTED, GamePhase.COUNTDOWN, GamePhase.RACING -> this
    }
}

/** Waits for the host to ask the question again, forgetting any answers to it. */
private fun GameState.interrupted(now: Long): GameState =
    copy(players = players.map { it.copy(answers = it.answers - index) }).to(GamePhase.INTERRUPTED, now, lasting = null)

// --- again ----------------------------------------------------------------------------

/** Asks what was [missed] again, with the same players and new scores. */
fun GameState.replay(now: Long): GameResult {
    val again = missed()
    return when {
        phase != GamePhase.PODIUM -> notNow()
        again.isEmpty() -> Refused("nothing_missed", "Nobody missed anything")
        else -> Ok(startedOver().copy(questions = again, isReplay = true).ask(0, now))
    }
}

/** Back to the settings, with the players still here. */
fun GameState.newGame(): GameResult =
    if (isPlaying) notNow()
    else if (phase == GamePhase.SETUP) Ok(this) // a second tap, which mustn't lose the questions chosen since
    else Ok(startedOver().copy(phase = GamePhase.SETUP, questions = emptyList(), isReplay = false))

internal fun GameState.startedOver(): GameState {
    val moved = newShares().associateBy { it.personId }
    return copy(
        index = 0,
        players = players.map { player ->
            afterRace(player).copy(from = 0, answers = emptyMap(), members = player.members.map { member ->
                moved[member.personId]?.let { member.copy(share = it.after, isShareKept = true) } ?: member
            })
        },
        held = false, finishes = emptyList(), podiumShown = 0, phaseEndsAt = null,
    )
}

internal fun notNow() = Refused("not_now", "The game has moved on")
internal fun notPlaying() = Refused("not_playing", "That player isn't in this game")
internal fun noSuchChoice() = Refused("no_such_choice", "There's no such choice")
private fun badTeam() = Refused("bad_team", "A team can have up to $MOST_IN_A_TEAM people")
private fun badName() = Refused("bad_name", "Use a name of 1 to $LONGEST_NAME characters")
private fun nameTaken() = Refused("name_taken", "Someone here already has that name. Add an initial.")
