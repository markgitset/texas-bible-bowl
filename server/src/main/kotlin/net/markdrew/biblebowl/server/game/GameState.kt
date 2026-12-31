package net.markdrew.biblebowl.server.game

import kotlinx.serialization.Serializable
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.server.data.GameRepository

/**
 * Someone answering on a device. [personId] is null for a guest, and so is [share], the percentage they are expected to
 * get right.
 */
@Serializable
data class GameMember(
    val name: String,
    val personId: String? = null,
    val share: Int? = null,
    val division: Division? = null,
    /** False while [share] is only what their division is expected to get, because nothing is kept about them yet. */
    val isShareKept: Boolean = false,
)

@Serializable
data class GameAnswer(val choice: Int, val correct: Boolean, val elapsedMs: Long, val points: Int)

/**
 * An answer in a race. It carries where it left the player, so that their latest one is enough to show them, or to tell
 * whether the race is over.
 */
@Serializable
data class RaceAnswer(
    /** Which of the player's own answers this is, from 0. */
    val number: Int,
    /** By index. */
    val question: Int,
    val choice: Int,
    val correct: Boolean,
    val elapsedMs: Long,
    val answeredAt: Long,
    /** Right in a row, head start included. */
    val run: Int,
    /** The longest [run] so far. */
    val best: Int,
    /** The question that follows, by index. */
    val next: Int,
)

/** What a player's races so far in this open game say about them, which sets how their expected share moves. */
@Serializable
data class RaceTally(
    /** The item keys they have been asked. Only the first time says what they know. */
    val met: Set<String> = emptySet(),
    /** The same for what the other kind of game asked them. It counts for that game, and so not here. */
    val seen: Set<String> = emptySet(),
    val firstRight: Int = 0,
    val hasFinished: Boolean = false,
    /** How far races have moved their expected share. */
    val moved: Int = 0,
)

/** One device: a single player or a team. */
@Serializable
data class GamePlayer(
    val id: String,
    /** The secret their device proves itself with. Never sent to anyone else. */
    val key: String,
    val name: String,
    val isTeam: Boolean,
    val members: List<GameMember>,
    /** The head start the host chose; null for the one worked out from [members]. */
    val size: HeadStartSize? = null,
    /** The first question they could answer, by index. */
    val from: Int = 0,
    /** By question index. */
    val answers: Map<Int, GameAnswer> = emptyMap(),
    /** This race's answers, in order. While the race is on, only the latest may be here; see [GameRepository.byCode]. */
    val raced: List<RaceAnswer> = emptyList(),
    /** Came too late for this race. */
    val isWaiting: Boolean = false,
    val tally: RaceTally = RaceTally(),
)

/** Where someone finished, worked out once so that nothing the host does on the podium can change it. */
@Serializable
data class GameFinish(val playerId: String, val place: Int, val score: Int, /** For whoever finished a race. */ val timeMs: Long? = null)

/** One game. Everything about it is here, so any server can carry it on. Times are epoch milliseconds. */
@Serializable
data class GameState(
    val code: String,
    val hostUserId: String,
    val studySet: String,
    val settings: GameSettingsDto,
    val phase: GamePhase = GamePhase.SETUP,
    val questions: List<GameQuestion> = emptyList(),
    /** The question being asked, or last asked. */
    val index: Int = 0,
    /** Goes up each time any question is asked, even again, so that a tap or an answer sent late can't count for another. */
    val asking: Int = 0,
    val players: List<GamePlayer> = emptyList(),
    val locked: Boolean = false,
    /** At this answer, Auto waits for the host. */
    val held: Boolean = false,
    /** Everyone who was here for a question, best first, once the game has ended. */
    val finishes: List<GameFinish> = emptyList(),
    /** How many of the podium's places have been shown. */
    val podiumShown: Int = 0,
    val isReplay: Boolean = false,
    val phaseStartedAt: Long = 0,
    /** When the phase ends by itself; null when it waits for the host. */
    val phaseEndsAt: Long? = null,
)

/** What came of asking a game to change. */
sealed interface GameResult {
    data class Ok(val state: GameState) : GameResult
    data class Refused(val code: String, val message: String) : GameResult
}
