package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.PodiumPlaceDto
import net.markdrew.biblebowl.server.game.GameResult.Ok
import net.markdrew.biblebowl.server.game.GameResult.Refused

/*
 * The rules of a live game. Each function takes the game as it is and returns it as it becomes. None reads a clock or
 * keeps anything, so whichever server is asked, and however often, the outcome is the same.
 */

private const val MOST_PLAYERS = 50
private const val MOST_IN_A_TEAM = 10
private const val LONGEST_NAME = 20

/** How long a question shows before its choices: this, and more for each character, up to the longest. */
private const val READING_MS = 3_000L
private const val READING_MS_PER_CHARACTER = 50L
private const val LONGEST_READING_MS = 10_000L

/** After the clock runs out, for answers still on their way. */
private const val LATE_ARRIVALS_MS = 2_000L

/** This long past a question's end, no server can have been running it, and its players may have had no chance. */
private const val INTERRUPTED_AFTER_MS = 5_000L

private const val AUTO_MS_WHEN_MOST_WERE_RIGHT = 5_000L
private const val AUTO_MS_WHEN_MOST_MISSED = 12_000L
private const val REVEAL_MS = 4_000L
private const val FEWEST_TO_REPLAY = 5

private val spaces = Regex("\\s+")

// --- reading a game ------------------------------------------------------------

val GameState.limitMs: Long get() = settings.seconds * 1000L

/** The question's results are out. Until then nothing may show who was right. */
val GameState.isAnswerShown: Boolean get() = phase == GamePhase.ANSWER || phase == GamePhase.PODIUM

/** Points [player] begins with. A team has the average of its members', and guests have none. */
fun GameState.headStart(player: GamePlayer): Int = when {
    !settings.headStarts -> 0
    player.size != null -> headStart(player.size, questions.size)
    else -> player.members.sumOf { member -> member.share?.let { headStart(it, questions.size) } ?: 0 } / player.members.size
}

fun GameState.score(player: GamePlayer): Int = headStart(player) + player.answers.values.sumOf { it.points }

/** The podium's places as far as they've been shown, from the lowest. After a tie, some places stay empty. */
fun GameState.podium(): List<PodiumPlaceDto> = podiumPlaces().take(podiumShown)

/** Everyone who was here for a question, best first, with their places. Someone who came after the last has none. */
fun GameState.finishers(): List<Pair<Int, GamePlayer>> = players.filter { it.from in questions.indices }.ranked(::score)

private fun GameState.podiumPlaces(): List<PodiumPlaceDto> = finishers().filter { (place, _) -> place <= 3 }
    .groupBy({ it.first }, { it.second })
    .map { (place, sharing) -> PodiumPlaceDto(place, sharing.map { it.name }, score(sharing.first())) }
    .sortedByDescending { it.place }

fun GameState.awards(): GameAwardsDto {
    fun best(least: Int, count: (GamePlayer) -> Int): Pair<List<String>, Int> {
        val most = players.maxOfOrNull(count)?.takeIf { it >= least } ?: return emptyList<String>() to 0
        return players.filter { count(it) == most }.map { it.name } to most
    }
    val (mostRight, right) = best(least = 1) { it.right }
    val (longestRun, run) = best(least = 2) { it.longestRun() }
    return GameAwardsDto(mostRight, right, longestRun, run)
}

val GamePlayer.right: Int get() = answers.values.count { it.correct }

private fun GamePlayer.longestRun(): Int {
    var run = 0
    return (0..(answers.keys.maxOrNull() ?: 0)).maxOf { index ->
        run = if (answers[index]?.correct == true) run + 1 else 0
        run
    }
}

/**
 * The questions worth asking again, in the order they were asked: whatever at least a third missed, or the five most
 * missed if there were fewer. Saying nothing counts as a miss, but not for someone who hadn't joined yet.
 */
fun GameState.missed(): List<GameQuestion> {
    val misses = questions.indices.map { index -> players.count { index >= it.from && it.answers[index]?.correct != true } }
    val byAThird = misses.indices.filter { index -> misses[index] > 0 && misses[index] * 3 >= players.count { index >= it.from } }
    val chosen =
        if (byAThird.size >= FEWEST_TO_REPLAY) byAThird
        else misses.indices.filter { misses[it] > 0 }.sortedByDescending { misses[it] }.take(FEWEST_TO_REPLAY).sorted()
    return chosen.map { questions[it] }
}

// --- before the game -----------------------------------------------------------

fun GameState.withQuestions(questions: List<GameQuestion>, settings: GameSettingsDto): GameResult =
    if (phase != GamePhase.SETUP) notNow() else Ok(copy(questions = questions, settings = settings))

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

fun GameState.join(player: GamePlayer): GameResult {
    val name = cleanName(player.name)
    val members = player.members.map { member -> cleanName(member.name)?.let { member.copy(name = it) } }
    return when {
        locked -> Refused("locked", "The host isn't letting anyone else in")
        players.size >= MOST_PLAYERS -> Refused("full", "This game is full")
        members.isEmpty() || members.size > (if (player.isTeam) MOST_IN_A_TEAM else 1) ->
            Refused("bad_team", "A team can have up to $MOST_IN_A_TEAM people")
        name == null || null in members -> badName()
        isTaken(name) -> nameTaken()
        else -> {
            val from = if (isAnswerShown) index + 1 else index
            Ok(copy(players = players + player.copy(name = name, members = members.filterNotNull(), from = from)))
        }
    }
}

fun GameState.rename(id: String, name: String): GameResult {
    val new = cleanName(name)
    return when {
        new == null -> badName()
        isTaken(new, exceptFor = id) -> nameTaken()
        else -> change(id) { it.copy(name = new) }
    }
}

fun GameState.remove(id: String): GameResult =
    if (players.none { it.id == id }) notPlaying() else Ok(copy(players = players.filter { it.id != id }))

fun GameState.lock(on: Boolean): GameResult = Ok(copy(locked = on))

/** The host's choice of head start, or null to go back to the one worked out. */
fun GameState.setHeadStart(id: String, size: HeadStartSize?): GameResult = change(id) { it.copy(size = size) }

private fun GameState.change(id: String, change: (GamePlayer) -> GamePlayer): GameResult =
    if (players.none { it.id == id }) notPlaying() else Ok(copy(players = players.map { if (it.id == id) change(it) else it }))

private fun cleanName(name: String): String? = name.trim().replace(spaces, " ").takeIf { it.length in 1..LONGEST_NAME }

private fun GameState.isTaken(name: String, exceptFor: String? = null): Boolean =
    players.any { it.id != exceptFor && it.name.equals(name, ignoreCase = true) }

// --- playing -----------------------------------------------------------------------

/**
 * The host's button: starts the game, ends the question early, or goes on from an answer. While a question is being
 * read it does nothing, so that tapping twice at an answer skips nothing.
 */
fun GameState.next(now: Long): GameResult = when (phase) {
    GamePhase.LOBBY -> Ok(ask(0, now))
    GamePhase.ANSWERING -> Ok(showAnswer(now))
    GamePhase.ANSWER -> Ok(goOn(now))
    GamePhase.INTERRUPTED -> Ok(ask(index, now))
    GamePhase.SETUP, GamePhase.READING, GamePhase.PODIUM -> notNow()
}

private fun GameState.to(phase: GamePhase, now: Long, lasting: Long?) =
    copy(phase = phase, phaseStartedAt = now, phaseEndsAt = lasting?.let { now + it }, held = false)

private fun GameState.ask(index: Int, now: Long): GameState {
    val reading = READING_MS + READING_MS_PER_CHARACTER * questions[index].asked.prompt.length
    return copy(index = index).to(GamePhase.READING, now, reading.coerceAtMost(LONGEST_READING_MS))
}

private fun GameState.showAnswer(now: Long): GameState = to(GamePhase.ANSWER, now, autoMs())

private fun GameState.goOn(now: Long): GameState =
    if (index + 1 in questions.indices) ask(index + 1, now)
    else to(GamePhase.PODIUM, now, REVEAL_MS.takeIf { podiumPlaces().isNotEmpty() })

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
    if (phase != GamePhase.ANSWER) notNow() else Ok(copy(held = true, phaseEndsAt = null))

/**
 * Takes a player's answer to the question at index [question]. The first one stands; sending another changes nothing.
 * [elapsedMs] is what the player's device measured from when it showed the choices.
 */
fun GameState.answer(playerId: String, question: Int, choice: Int, elapsedMs: Long, now: Long): GameResult {
    val player = players.find { it.id == playerId }
    val endsAt = phaseEndsAt
    return when {
        player == null -> notPlaying()
        question == index && question in player.answers -> Ok(this)
        question == index && phase == GamePhase.READING -> Refused("too_early", "The choices aren't out yet")
        question != index || phase != GamePhase.ANSWERING || (endsAt != null && now >= endsAt) ->
            Refused("question_over", "That question is over")
        choice !in questions[index].asked.choices.indices -> Refused("no_such_choice", "There's no such choice")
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
 * the podium. Returns the same game when nothing is. [connected] is whose devices are there to answer.
 */
fun GameState.tick(now: Long, connected: Set<String>, hostHere: Boolean): GameState {
    val overdue = phaseEndsAt?.let { now - it } ?: return this
    return when (phase) {
        GamePhase.READING -> when {
            overdue > INTERRUPTED_AFTER_MS -> interrupted(now)
            overdue >= 0 -> to(GamePhase.ANSWERING, now, limitMs + LATE_ARRIVALS_MS)
            else -> this
        }
        GamePhase.ANSWERING -> {
            val here = players.filter { it.id in connected }
            when {
                overdue > INTERRUPTED_AFTER_MS -> interrupted(now)
                overdue >= 0 || (here.isNotEmpty() && here.all { index in it.answers }) -> showAnswer(now)
                else -> this
            }
        }
        GamePhase.ANSWER -> when {
            overdue < 0 -> this
            hostHere -> goOn(now)
            else -> copy(held = true, phaseEndsAt = null)
        }
        GamePhase.PODIUM ->
            if (overdue < 0) this
            else copy(podiumShown = podiumShown + 1, phaseEndsAt = (now + REVEAL_MS).takeIf { podiumShown + 1 < podiumPlaces().size })
        GamePhase.SETUP, GamePhase.LOBBY, GamePhase.INTERRUPTED -> this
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
    if (phase == GamePhase.READING || phase == GamePhase.ANSWERING) notNow()
    else Ok(startedOver().copy(phase = GamePhase.SETUP, questions = emptyList(), isReplay = false))

private fun GameState.startedOver() = copy(
    index = 0, players = players.map { it.copy(from = 0, answers = emptyMap()) }, held = false, podiumShown = 0, phaseEndsAt = null,
)

private fun notNow() = Refused("not_now", "The game has moved on")
private fun notPlaying() = Refused("not_playing", "That player isn't in this game")
private fun badName() = Refused("bad_name", "Use a name of 1 to $LONGEST_NAME characters")
private fun nameTaken() = Refused("name_taken", "Someone here already has that name. Add an initial.")
