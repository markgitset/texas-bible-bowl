package net.markdrew.biblebowl.api

import kotlinx.serialization.Serializable

/** A chapter as a book code ("ACT") and number, for places that need more than a display string. */
@Serializable
data class ChapterDto(val bookCode: String, val chapter: Int)

/**
 * One question in a practice session. The browser checks the answer itself, so the right one is included.
 * With [choices], [correctChoice] is the index of the right one; with none, the person types a chapter and any of
 * [acceptedChapters] is right.
 */
@Serializable
data class PracticeQuestionDto(
    /** What the answer is remembered under, for this person. */
    val itemKey: String,
    val kind: PracticeKind,
    /** What the totals are kept under; differs from [itemKey] when one item can be asked several ways. */
    val questionKey: String,
    val prompt: String,
    val choices: List<String> = emptyList(),
    val correctChoice: Int? = null,
    val acceptedChapters: List<ChapterDto> = emptyList(),
    /** The right answer as shown afterwards. */
    val answer: String,
    val references: List<String> = emptyList(),
    /** Something worth pointing out with the answer, such as the other places a repeated heading appears. */
    val note: String? = null,
)

/** How one quotation in a finished Find the Verse run went. */
@Serializable
data class VerseAnswerDto(val questionKey: String, val correct: Boolean, val elapsedMs: Long)

/** One Find the Verse question. The verse is included because the browser checks the answer itself. */
@Serializable
data class FindVerseQuestionDto(
    val questionKey: String,
    val quotation: String,
    val bookCode: String,
    val chapter: Int,
    val verse: Int,
)

/** Someone the account may practice as. Screens show only [firstName]. */
@Serializable
data class PracticePersonDto(
    val id: String,
    val name: String,
    val firstName: String,
    /** Null for a child too young for any division. */
    val division: Division?,
    /** This is the account's own person. */
    val isSelf: Boolean,
    /** On a registration for some season, so they can't be removed here. */
    val registered: Boolean,
)

/** The account's people, themselves first. */
@Serializable
data class PracticePeopleResponse(val people: List<PracticePersonDto>, val hasPin: Boolean)

/** Adds a child to practice; [birthdate] is ISO-8601. */
@Serializable
data class AddPracticePersonRequest(val name: String, val birthdate: String)

/** Sets the 4-digit PIN for switching who is practicing. */
@Serializable
data class SetPinRequest(val pin: String)

/**
 * Proves an adult is changing who practices on a child's device: exactly one of [pin] and the account's [password].
 * [personId] is who to change to. [newPin] replaces a forgotten PIN, and only the password allows it.
 */
@Serializable
data class SwitchRequest(
    val pin: String? = null,
    val password: String? = null,
    val personId: String? = null,
    val newPin: String? = null,
)

/** A [token] that opens [person]'s practice and nothing else. */
@Serializable
data class PracticeDeviceResponse(val token: String, val person: PracticePersonDto)
