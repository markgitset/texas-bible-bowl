package net.markdrew.biblebowl.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A verse; [bookCode] is the Book enum name (e.g. "ACT"). */
@Serializable
data class VerseDto(val bookCode: String, val chapter: Int, val verse: Int)

/** Verses read, both ends included. It may run across chapters or books. */
@Serializable
data class ReadingDto(val from: VerseDto, val to: VerseDto)

/** How much of the study set a kind of question asks about. */
@Serializable
enum class GameScope {
    /** This week's reading. */
    WEEK,
    /** From the first verse of the set through the end of this week's reading. */
    CUMULATIVE,
    /** The whole set. */
    ALL,
}

/** Usually headings and what happens ask about everything so far, and the rest about this week. */
val PracticeKind.usualScope: GameScope
    get() = if (this == PracticeKind.HEADING || this == PracticeKind.WHAT_HAPPENS) GameScope.CUMULATIVE else GameScope.WEEK

/**
 * One kind of question in a live game, and the verses it may ask about, which the host's page works out from [scope].
 * Headings and what happens use every chapter that [reading] touches.
 */
@Serializable
data class GameKindDto(val kind: PracticeKind, val on: Boolean, val reading: ReadingDto, val scope: GameScope = kind.usualScope)

/** The two kinds of live game. */
@Serializable
enum class GameMode {
    /** Everyone answers the same question together. */
    QUESTIONS,
    /** Everyone goes at their own pace, to a number right in a row. */
    RACE,
}

/** How a host wants a live game. [reading] is this week's. */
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
    /** A race uses only the reading, the kinds, head starts and [toWin]. */
    val mode: GameMode = GameMode.QUESTIONS,
    /** How many right in a row win a race; one of [RACE_TO_WIN]. */
    val toWin: Int = 10,
)

/** A head start the host gives by hand. */
@Serializable
enum class HeadStartSize { NONE, SMALL, MEDIUM, LARGE }

/** How long the choices may stay open, in seconds. */
val GAME_SECONDS: List<Int> = listOf(10, 20, 30, 60)

const val MAX_GAME_QUESTIONS = 50

/** How many right in a row a race may be to. */
val RACE_TO_WIN: IntRange = 5..20

/** The most questions a race may have. */
const val MAX_RACE_QUESTIONS = 200

/** How long the others have once someone wins a race. */
const val RACE_LAST_MINUTE_MS = 60_000L

/** How long the right answer shows after a miss in a race. */
const val RACE_MISS_MS = 3_000L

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
    /** The 3-2-1 before a race. */
    COUNTDOWN,
    /** A race, through its last minute. */
    RACING,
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
data class PodiumPlaceDto(
    val place: Int,
    val names: List<String>,
    /** In a race, the longest streak. */
    val score: Int,
    /** How long they took to win or finish a race; null when they didn't, and in the other kind of game. */
    val timeMs: Long? = null,
    /** In a race, the percent of their answers that were right, for each of [names]. */
    val percents: List<Int> = emptyList(),
)

/** Prizes that ignore head starts. Everyone who ties is named; empty when nobody earned one. A race has no [longestRun]. */
@Serializable
data class GameAwardsDto(
    val mostRight: List<String>,
    val right: Int,
    val longestRun: List<String> = emptyList(),
    val run: Int = 0,
    /** Who later got right the most questions that they had missed, in a race. How many isn't said. */
    val comeback: List<String> = emptyList(),
)

/** Someone's track in a race. */
@Serializable
data class RaceTrackDto(
    /** Right in a row, head start included. */
    val run: Int,
    /** Once they have finished. */
    val place: Int? = null,
)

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
    /** Null outside a race, and for someone waiting for the next one. */
    val track: RaceTrackDto? = null,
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
    /** The questions most missed in a race, with the last of its podium. */
    val mostMissed: List<GamePreviewDto> = emptyList(),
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
    /** How the question went, once it has ended, for a player who was there to be asked. */
    val result: PlayerResultDto? = null,
    /** Null while the standings are hidden. */
    val place: Int? = null,
    val ahead: AheadDto? = null,
    /** Once first place has been shown on the big screen. In a race, null then for someone who got nothing right. */
    val finish: PlayerFinishDto? = null,
    /** The whole podium has been shown. */
    val isOver: Boolean = false,
    /** Null when the game isn't a race. */
    val race: PlayerRaceDto? = null,
)

/** How a race is going for one player. */
@Serializable
data class PlayerRaceDto(
    val toWin: Int,
    val run: Int,
    /** Which of their own questions this is, from 0. Sent back with the answer; a view with a lower one is out of date. */
    val number: Int,
    /** How the question before went; null at the first. */
    val last: RaceAnswerDto? = null,
    /** How long until the question on screen may be answered, after a miss. */
    val pauseMs: Long = 0,
    /** Once they have finished: their place so far. */
    val place: Int? = null,
    /** They came during the last minute, and are in the next race. */
    val isWaiting: Boolean = false,
)

/** The question before. [answer] and [miss] are there only after a miss. */
@Serializable
data class RaceAnswerDto(val right: Boolean, val prompt: String, val answer: String? = null, val miss: RaceMissDto? = null)

/** What to show of a question that a player missed: its choices, and by index theirs and the right one. */
@Serializable
data class RaceMissDto(val choices: List<String>, val chosen: Int, val correctChoice: Int)

/** What the Host page starts from. */
@Serializable
data class HostHomeDto(
    /** The host's open game, to resume or end; null when there's none. */
    val openCode: String?,
    /** What they chose last time; null the first time, and in a season with another book. */
    val settings: GameSettingsDto?,
    /** Every chapter there is to choose from, by its last verse. */
    val chapters: List<VerseDto>,
    /** The same for a race, which is remembered apart. */
    val race: GameSettingsDto? = null,
    /** Which of the two they hosted last, whose reading is the latest. */
    val lastMode: GameMode = GameMode.QUESTIONS,
)

/** Something the host does while running a game. */
@Serializable
sealed interface HostCommand {
    /** Puts another question of the same kind in place of the one at [index]. */
    @Serializable @SerialName("swap") data class Swap(val index: Int) : HostCommand
    @Serializable @SerialName("lobby") data object OpenLobby : HostCommand
    /** Goes on from what was on screen when it was tapped, given by the view's [phase] and [asking]. */
    @Serializable @SerialName("next") data class Next(val phase: GamePhase, val asking: Int) : HostCommand
    @Serializable @SerialName("auto") data class Auto(val on: Boolean) : HostCommand
    @Serializable @SerialName("hold") data object Hold : HostCommand
    @Serializable @SerialName("lock") data class Lock(val on: Boolean) : HostCommand
    @Serializable @SerialName("rename") data class Rename(val id: String, val name: String) : HostCommand
    @Serializable @SerialName("remove") data class Remove(val id: String) : HostCommand
    /** A null [size] goes back to the head start worked out for them. */
    @Serializable @SerialName("headStart") data class HeadStart(val id: String, val size: HeadStartSize?) : HostCommand
    @Serializable @SerialName("replay") data object Replay : HostCommand
    /** Back to the lobby after a race, with the same players and questions. */
    @Serializable @SerialName("raceAgain") data object RaceAgain : HostCommand
    /** Starts the race's last minute, though nobody has won. [asking] as in [Next]. */
    @Serializable @SerialName("lastMinute") data class LastMinute(val asking: Int) : HostCommand
    @Serializable @SerialName("newGame") data object NewGame : HostCommand
}

/** The verses around an answer, for the big screen. */
@Serializable
data class PassageDto(val verses: List<PassageVerseDto>)

@Serializable
data class PassageVerseDto(val reference: String, val text: String)

/** What someone with a code learns before joining. */
@Serializable
data class GameDoorDto(val code: String, val locked: Boolean)

/** Someone joining: a [personId] on the caller's account ([PRACTICE_DEVICE_PERSON] on a child's device), or null for a guest. */
@Serializable
data class JoinMember(val name: String, val personId: String? = null)

/**
 * One device joining a game. [key] is a secret it makes up and keeps: it proves who is answering, and sending the same
 * request again, when the reply to the first was lost, joins only once.
 */
@Serializable
data class JoinRequest(val key: String, val name: String, val isTeam: Boolean = false, val members: List<JoinMember>)

@Serializable
data class GameAnswerRequest(val asking: Int, val choice: Int, val elapsedMs: Long)

/** An answer in a race, to the player's own question [number]. The reply is what they see next. */
@Serializable
data class RaceAnswerRequest(val asking: Int, val number: Int, val choice: Int, val elapsedMs: Long)

/** The header a player's device sends its key in. */
const val PLAYER_KEY_HEADER = "X-Player-Key"

/** A live connection says something at least this often, even when nothing has changed. */
const val LIVE_BEAT_MS = 2_000L

/**
 * This long without a word means that a live connection is gone, whether or not it was closed. Well under the shortest of
 * [GAME_SECONDS], so that whoever was on it can still answer when another server is there to answer to.
 */
const val LIVE_SILENCE_MS = 6_000L

/** Why the server closed a live connection for good. Any other reason means try again. */
object LiveClose {
    /** The game is over, or this device isn't in it. */
    const val GONE: Short = 4404
    /** The account's token is no longer good, or can't host. */
    const val REFUSED: Short = 4403
}
