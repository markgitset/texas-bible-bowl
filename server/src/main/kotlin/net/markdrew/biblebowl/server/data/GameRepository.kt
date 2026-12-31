package net.markdrew.biblebowl.server.data

import kotlinx.serialization.Serializable
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.server.game.GameResult
import net.markdrew.biblebowl.server.game.GameState
import net.markdrew.biblebowl.server.game.RaceAnswer
import java.security.SecureRandom

/** The big screen's id among a game's players. */
const val HOST_SCREEN = "host"

/**
 * What moves when anything about a game does, cheap enough to read twice a second. [seenUntil] says, by player id, how
 * long each screen counts as connected; a screen that goes is simply not seen again.
 */
data class GamePulse(val version: Long, val answers: Int, val seenUntil: Map<String, Long>) {
    /** Whose screens are, or were, connected after [time]. */
    fun seenAfter(time: Long): Set<String> = seenUntil.filterValues { it > time }.keys
}

/** What a host is offered next time. [recent] holds the item keys of their last two games, newest first. */
@Serializable
data class HostMemory(
    val studySet: String,
    /** For questions asked together; null when they have only raced. */
    val settings: GameSettingsDto? = null,
    val recent: List<List<String>> = emptyList(),
    val race: GameSettingsDto? = null,
    val lastMode: GameMode = GameMode.QUESTIONS,
) {
    fun afterSetting(new: GameSettingsDto): HostMemory =
        if (new.mode == GameMode.RACE) copy(race = new, lastMode = new.mode) else copy(settings = new, lastMode = new.mode)

    fun afterGame(asked: List<String>): HostMemory = copy(recent = (listOf(asked) + recent).take(2))
}

/** What came of an answer in a race. [kept] is the answer, if this was the request that saved it. */
class RaceReply(val result: GameResult, val kept: RaceAnswer?)

/** The answer that the player with this [key] has now and didn't [before]. */
internal fun GameState.newRaceAnswer(before: GameState, key: String): RaceAnswer? {
    fun GameState.answers() = players.find { it.key == key }?.raced.orEmpty()
    return answers().getOrNull(before.answers().size)
}

/**
 * Open games. Any number of servers use the same ones, so nothing about a game may be kept anywhere else. Times are
 * epoch milliseconds, always passed in.
 */
interface GameRepository {
    /** Opens [state] as a new game with a code of its own; null when its host already has one open. */
    fun create(state: GameState, now: Long): GameState?
    /** The game with every answer, except that while a race is on it has only each player's latest. */
    fun byCode(code: String): GameState?
    fun codeOfGameBy(hostUserId: String): String?

    /**
     * Applies [rule] to the game, with nothing else able to change it meanwhile, and saves what it returns. Null when
     * there's no such game. [rule] may run while others wait, so it must be quick.
     */
    fun change(code: String, now: Long, rule: (GameState) -> GameResult): GameResult?

    /**
     * Saves the answer that [rule] gives the player whose secret is [key]. Unlike [change] it doesn't make others answering wait, but the
     * question can't end until it is done. [rule] sees no other player's answers. Null when there's no such game.
     */
    fun answer(code: String, key: String, rule: (GameState) -> GameResult): GameResult?

    /** The same for an answer in a race. */
    fun raceAnswer(code: String, key: String, rule: (GameState) -> GameResult): RaceReply?

    /** Notes that these screens are connected, and count as so until [until]. */
    fun seen(code: String, playerIds: Set<String>, until: Long)
    fun pulse(code: String): GamePulse?

    /** Erases the game. */
    fun close(code: String)
    /** Erases every game nothing has happened in since [before]. Returns their codes. */
    fun closeIdle(before: Long): List<String>

    fun host(userId: String): HostMemory?
    fun remember(userId: String, memory: HostMemory)
}

private val random = SecureRandom()

/** Five digits, and never a leading zero, which people would drop when reading one out. */
internal fun newGameCode(): String = (10_000 + random.nextInt(90_000)).toString()

internal const val CODE_TRIES = 50

/** In-memory storage for tests and local development without a database. */
class InMemoryGameRepository(private val newCode: () -> String = ::newGameCode) : GameRepository {

    private class Entry(var state: GameState, var version: Long, var lastActive: Long) {
        val seenUntil = mutableMapOf<String, Long>()
    }

    private val lock = Any()
    private val games = mutableMapOf<String, Entry>()
    private val hosts = mutableMapOf<String, HostMemory>()

    override fun create(state: GameState, now: Long): GameState? = synchronized(lock) {
        if (codeOfGameBy(state.hostUserId) != null) return null
        val code = generateSequence(newCode).take(CODE_TRIES).first { it !in games }
        state.copy(code = code).also { games[code] = Entry(it, version = 0, lastActive = now) }
    }

    override fun byCode(code: String): GameState? = synchronized(lock) { games[code]?.state }

    override fun codeOfGameBy(hostUserId: String): String? =
        synchronized(lock) { games.values.find { it.state.hostUserId == hostUserId }?.state?.code }

    override fun change(code: String, now: Long, rule: (GameState) -> GameResult): GameResult? = synchronized(lock) {
        val game = games[code] ?: return null
        rule(game.state).also { result ->
            if (result is GameResult.Ok && result.state != game.state) {
                game.state = result.state
                game.version++
                game.lastActive = now
            }
        }
    }

    override fun answer(code: String, key: String, rule: (GameState) -> GameResult): GameResult? = synchronized(lock) {
        val game = games[code] ?: return null
        rule(game.state).also { result -> if (result is GameResult.Ok) game.state = result.state }
    }

    override fun raceAnswer(code: String, key: String, rule: (GameState) -> GameResult): RaceReply? = synchronized(lock) {
        val game = games[code] ?: return null
        val before = game.state
        val result = rule(before)
        if (result is GameResult.Ok) game.state = result.state
        RaceReply(result, (result as? GameResult.Ok)?.state?.newRaceAnswer(before, key))
    }

    override fun seen(code: String, playerIds: Set<String>, until: Long): Unit = synchronized(lock) {
        val game = games[code] ?: return
        playerIds.forEach { game.seenUntil.merge(it, until, ::maxOf) }
    }

    override fun pulse(code: String): GamePulse? = synchronized(lock) {
        val game = games[code] ?: return null
        GamePulse(game.version, game.state.players.sumOf { it.answers.size + it.raced.size }, game.seenUntil.toMap())
    }

    override fun close(code: String): Unit = synchronized(lock) { games.remove(code) }

    override fun closeIdle(before: Long): List<String> = synchronized(lock) {
        games.filterValues { it.lastActive < before }.keys.toList().onEach(games::remove)
    }

    override fun host(userId: String): HostMemory? = synchronized(lock) { hosts[userId] }

    override fun remember(userId: String, memory: HostMemory): Unit = synchronized(lock) { hosts[userId] = memory }
}
