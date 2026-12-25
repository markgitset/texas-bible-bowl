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

/** On a child's own device, the person id that means whoever the device belongs to. */
const val PRACTICE_DEVICE_PERSON = "me"

/** A [token] that opens [person]'s practice and nothing else. */
@Serializable
data class PracticeDeviceResponse(val token: String, val person: PracticePersonDto)

/** Where today's daily review stands. */
@Serializable
enum class DailyState { NOT_STARTED, IN_PROGRESS, DONE }

/** What the practice page shows first. [through] is null until someone says how far they have studied. */
@Serializable
data class PracticeHomeDto(
    val person: PracticePersonDto,
    val through: ChapterDto?,
    val streak: Int,
    val daily: DailyState,
    /** Of the [total] questions in today's review, if it has been started. */
    val answered: Int,
    val total: Int,
)

/** A daily review, or practice on one chapter. [answers] holds right or wrong for each try, by question index. */
@Serializable
data class PracticeSessionDto(
    val id: String,
    /** Empty when there was nothing to ask, and then it is [completed] already. */
    val questions: List<PracticeQuestionDto>,
    val answers: Map<Int, List<Boolean>>,
    val completed: Boolean,
)

/** Try number [attempt] at a question, 0 to [MAX_PRACTICE_ATTEMPTS] - 1. Sending the same one again is harmless. */
@Serializable
data class PracticeAnswerRequest(val index: Int, val attempt: Int, val correct: Boolean, val elapsedMs: Long)

const val MAX_PRACTICE_ATTEMPTS = 3

/** [streak] is worked out only once every question has been answered, so it's null until then. */
@Serializable
data class PracticeAnswerResponse(val completed: Boolean, val streak: Int?)

/** Of the [needed] items of one kind in a chapter, how many have been [started], and how many are [strong]. */
@Serializable
data class KindProgressDto(val kind: PracticeKind, val strong: Int, val started: Int, val needed: Int)

@Serializable
data class ChapterProgressDto(val chapter: ChapterDto, val percent: Int, val kinds: List<KindProgressDto>)

/** A finished Find the Verse run; [date] is ISO-8601. */
@Serializable
data class VerseRunDto(val date: String, val total: Int, val right: Int, val elapsedMs: Long)

/** Every chapter of the season in order, and Find the Verse runs newest first. */
@Serializable
data class PracticeProgressDto(val chapters: List<ChapterProgressDto>, val verseRuns: List<VerseRunDto>)

/** A finished Find the Verse run. [runId] is a UUID the browser makes up, so that sending it twice saves it once. */
@Serializable
data class FindVerseRunRequest(val runId: String, val answers: List<VerseAnswerDto>)
