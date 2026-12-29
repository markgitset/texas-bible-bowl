package net.markdrew.biblebowl.api

import kotlinx.serialization.Serializable

/** A verse; [bookCode] is the Book enum name (e.g. "ACT"). */
@Serializable
data class VerseDto(val bookCode: String, val chapter: Int, val verse: Int)

/** Verses read, both ends included. It may run across chapters or books. */
@Serializable
data class ReadingDto(val from: VerseDto, val to: VerseDto)

/** One kind of question in a live game, and what it may ask about. Headings and what happens use every chapter that [reading] touches. */
@Serializable
data class GameKindDto(val kind: PracticeKind, val on: Boolean, val reading: ReadingDto)

/** How a host wants a live game. [reading] is this week's, and each of [kinds] has its own beside it. */
@Serializable
data class GameSettingsDto(
    val reading: ReadingDto,
    val kinds: List<GameKindDto>,
    /** At most [MAX_GAME_QUESTIONS]; there are fewer when the reading hasn't that many. */
    val questions: Int = 20,
    /** How long the choices stay open; one of [GAME_SECONDS]. */
    val seconds: Int = 20,
    val speedBonus: Boolean = true,
    val headStarts: Boolean = true,
    /** Moves on from each answer by itself. */
    val auto: Boolean = false,
)

/** A head start the host gives by hand. */
@Serializable
enum class HeadStartSize { NONE, SMALL, MEDIUM, LARGE }

/** How long the choices may stay open, in seconds. */
val GAME_SECONDS: List<Int> = listOf(10, 20, 30, 60)

const val MAX_GAME_QUESTIONS = 50

/** Where a live game is. */
@Serializable
enum class GamePhase {
    /** The host is choosing the settings, perhaps with players waiting from the last game. */
    SETUP,
    LOBBY,
    /** The question alone, before its choices. */
    READING,
    ANSWERING,
    /** The right answer, for as long as anyone wants to talk about it. */
    ANSWER,
    /** No server was running the question when it should have ended. The host asks it again. */
    INTERRUPTED,
    PODIUM,
}

/** The question on screen. [choices] is empty until they may be seen. */
@Serializable
data class GameQuestionDto(val kind: PracticeKind, val prompt: String, val choices: List<String> = emptyList())

/** The right answer, sent only once the question has ended. [counts] is how many chose each choice. */
@Serializable
data class GameAnswerDto(
    val correctChoice: Int,
    val answer: String,
    val counts: List<Int>,
    val references: List<String>,
    val note: String?,
)

@Serializable
data class StandingDto(val place: Int, val name: String, val score: Int)

/** Everyone who shares one [place]. */
@Serializable
data class PodiumPlaceDto(val place: Int, val names: List<String>, val score: Int)

/** Prizes that ignore head starts. Everyone who ties is named; empty when nobody earned one. */
@Serializable
data class GameAwardsDto(val mostRight: List<String>, val right: Int, val longestRun: List<String>, val run: Int)

/** A player or team as the host sees them. Scores are only in [HostViewDto.top] and the podium. */
@Serializable
data class HostPlayerDto(
    val id: String,
    val name: String,
    val isTeam: Boolean,
    /** Who is on the team; empty for a single player. */
    val members: List<String>,
    /** At least one of them is signed in, so misses go into their daily review. */
    val signedIn: Boolean,
    val connected: Boolean,
    /** Has answered the question on screen. */
    val answered: Boolean,
    val headStart: Int,
    /** The host's own choice of head start; null for the one worked out. */
    val size: HeadStartSize?,
)

/** A question before the game, for the host to look over. */
@Serializable
data class GamePreviewDto(
    val kind: PracticeKind,
    val prompt: String,
    val choices: List<String>,
    val answer: String,
    val references: List<String>,
)

/** Everything the big screen shows. It replaces the one before it. */
@Serializable
data class HostViewDto(
    val code: String,
    val phase: GamePhase,
    /** Sent back with whatever the host taps, so that a tap can't land on another screen. */
    val asking: Int,
    val settings: GameSettingsDto,
    /** The question on screen, from 1, of [total]. */
    val number: Int,
    val total: Int,
    /** Until the clock runs out or the game moves on; null when nothing is timed. */
    val remainingMs: Long?,
    val locked: Boolean,
    /** Auto is waiting for the host at this answer. */
    val held: Boolean,
    val isReplay: Boolean,
    val players: List<HostPlayerDto>,
    /** Only while choosing the settings. */
    val preview: List<GamePreviewDto> = emptyList(),
    val question: GameQuestionDto? = null,
    val answer: GameAnswerDto? = null,
    /** The top five; null while the standings are hidden. */
    val top: List<StandingDto>? = null,
    /** What has been revealed so far, lowest place first. */
    val podium: List<PodiumPlaceDto> = emptyList(),
    /** With the last of the podium. */
    val awards: GameAwardsDto? = null,
    /** Someone missed something, so there is something to replay. */
    val canReplay: Boolean = false,
)

/** How the player did on the question that just ended. [right] is null when they didn't answer. */
@Serializable
data class PlayerResultDto(val right: Boolean?, val points: Int, val correctChoice: Int, val answer: String)

/** The next player up, and how many points ahead they are. */
@Serializable
data class AheadDto(val name: String, val points: Int)

/** Where a player finished, and how many they got right of those asked while they were there. */
@Serializable
data class PlayerFinishDto(val place: Int, val of: Int, val right: Int, val asked: Int)

/** Everything one player's device shows. It replaces the one before it. */
@Serializable
data class PlayerViewDto(
    val code: String,
    val phase: GamePhase,
    /** Sent back with an answer, so that it can't count for another question. */
    val asking: Int,
    val name: String,
    val number: Int,
    val total: Int,
    val remainingMs: Long?,
    val headStart: Int,
    /** Without the question on screen, until it ends. */
    val score: Int,
    val question: GameQuestionDto? = null,
    val chosen: Int? = null,
    val result: PlayerResultDto? = null,
    /** Null while the standings are hidden. */
    val place: Int? = null,
    val ahead: AheadDto? = null,
    /** Once first place has been shown on the big screen. */
    val finish: PlayerFinishDto? = null,
)
