package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.VerseRef

internal val testSettings = GameSettingsDto(
    reading = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 1, 9)), kinds = emptyList(),
)

/** Question [n], whose right answer is always B. */
internal fun testQuestion(n: Int, kind: PracticeKind = PracticeKind.HEADING) = GameQuestion(
    PracticeQuestionDto(
        itemKey = "H:$n", kind = kind, questionKey = "H:$n:choose", prompt = "Prompt $n",
        choices = listOf("Wrong $n", "Right $n", "Also wrong $n", "Still wrong $n"), correctChoice = 1,
        answer = "Right $n", references = listOf("Ref $n"), note = "Note $n",
    ),
    at = VerseRef(Book.ACT, 1, n + 1).absoluteVerse,
)

internal const val RIGHT = 1
internal const val WRONG = 0

/** Plays a game by hand. Players are known by their names, and time moves only when told to. */
internal class TestGame(
    vararg names: String,
    questions: Int = 20,
    settings: GameSettingsDto = testSettings.copy(speedBonus = false),
) {
    var now = 1_000_000L
    var state = GameState(
        code = "12345", hostUserId = "host", studySet = "acts", settings = settings,
        questions = List(questions) { testQuestion(it) }, phase = GamePhase.LOBBY,
    )
    /** Whose devices have been there since the choices came out. */
    var connected = names.toSet()
    var hostHere = true

    init {
        names.forEach { join(it) }
    }

    fun player(name: String) = state.players.single { it.id == name }

    fun solo(name: String, share: Int? = null) =
        GamePlayer(id = name, key = "key-$name", name = name, isTeam = false, members = listOf(GameMember(name, share?.let { "p-$name" }, share)))

    fun apply(result: GameResult) {
        state = (result as? GameResult.Ok)?.state ?: throw AssertionError("refused: $result")
    }

    fun join(name: String, share: Int? = null) {
        apply(state.join(solo(name, share)))
        connected = connected + name
    }

    fun tick() {
        state = state.tick(now, connected, hostHere)
    }

    fun pass(ms: Long) {
        now += ms
        tick()
    }

    /** The host's button, tapped on what is on screen now. */
    fun next() = apply(state.next(state.phase, state.asking, now))

    /** From the lobby or an answer to the choices of the next question. */
    fun toChoices() {
        next()
        check(state.phase == GamePhase.READING) { state.phase }
        pass(checkNotNull(state.phaseEndsAt) - now)
        check(state.phase == GamePhase.ANSWERING) { state.phase }
    }

    fun answer(name: String, choice: Int, elapsedMs: Long = 0) =
        state.answer(name, state.asking, choice, elapsedMs, now)

    /** Asks the next question, and ends it with these answers and whoever didn't. */
    fun ask(vararg answers: Pair<String, Int>) {
        toChoices()
        answers.forEach { (name, choice) -> apply(answer(name, choice)) }
        tick()
        if (state.phase == GamePhase.ANSWERING) pass(checkNotNull(state.phaseEndsAt) - now)
        check(state.phase == GamePhase.ANSWER) { state.phase }
    }
}
