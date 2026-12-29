package net.markdrew.biblebowl.api

import kotlinx.serialization.Serializable

/** A verse; [bookCode] is the Book enum name (e.g. "ACT"). */
@Serializable
data class VerseDto(val bookCode: String, val chapter: Int, val verse: Int)

/** Verses read, both ends included. It may run across chapters or books. */
@Serializable
data class ReadingDto(val from: VerseDto, val to: VerseDto)

/** One kind of question in a live game, and what it may ask about. Headings use every chapter [reading] touches. */
@Serializable
data class GameKindDto(val kind: PracticeKind, val on: Boolean, val reading: ReadingDto)

/** How a host wants a live game. [reading] is this week's, and each of [kinds] has its own beside it. */
@Serializable
data class GameSettingsDto(
    val reading: ReadingDto,
    val kinds: List<GameKindDto>,
    val questions: Int = 20,
    /** How long the choices stay open. */
    val seconds: Int = 20,
    val speedBonus: Boolean = true,
    val headStarts: Boolean = true,
    /** Moves on from each answer by itself. */
    val auto: Boolean = false,
)

/** A head start the host gives by hand. */
@Serializable
enum class HeadStartSize { NONE, SMALL, MEDIUM, LARGE }
