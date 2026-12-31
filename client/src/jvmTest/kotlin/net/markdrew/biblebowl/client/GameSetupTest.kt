package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GameScope
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class GameSetupTest {

    private fun acts(chapter: Int, verse: Int) = VerseDto("ACT", chapter, verse)
    private val setup = GameSetup(listOf(acts(1, 26), acts(2, 47), acts(3, 26), VerseDto("ROM", 1, 32)))

    private fun GameSettingsDto.readingOf(kind: PracticeKind) = kinds.single { it.kind == kind }.reading

    @Test
    fun aFirstGameAsksAboutTheFirstChapterWithFillInTheBlankOff() {
        val first = setup.firstGame()
        assertEquals(ReadingDto(acts(1, 1), acts(1, 26)), first.reading)
        assertEquals(PracticeKind.entries.toList(), first.kinds.map { it.kind })
        assertEquals(listOf(PracticeKind.FILL_BLANK), first.kinds.filter { !it.on }.map { it.kind })
    }

    @Test
    fun headingsCoverEveryChapterThroughTheReadingAndDetailsOnlyTheReading() {
        val reading = ReadingDto(acts(2, 14), acts(3, 10))
        val game = setup.withReading(setup.firstGame(), reading)
        assertEquals(reading, game.reading)
        assertEquals(ReadingDto(acts(1, 1), acts(3, 26)), game.readingOf(PracticeKind.HEADING))
        assertEquals(ReadingDto(acts(1, 1), acts(3, 26)), game.readingOf(PracticeKind.WHAT_HAPPENS))
        assertEquals(reading, game.readingOf(PracticeKind.DETAIL))
        assertEquals(reading, game.readingOf(PracticeKind.FILL_BLANK))
    }

    @Test
    fun aFirstRaceAsksOnlyAboutHeadingsThroughTheReading() {
        val race = setup.withReading(setup.startingFrom(null, GameMode.RACE), ReadingDto(acts(2, 1), acts(2, 20)))
        assertEquals(GameMode.RACE, race.mode)
        assertEquals(listOf(PracticeKind.HEADING), race.kinds.filter { it.on }.map { it.kind })
        assertEquals(ReadingDto(acts(1, 1), acts(2, 47)), race.readingOf(PracticeKind.HEADING))
        assertEquals(GameMode.QUESTIONS, setup.startingFrom(null, GameMode.QUESTIONS).mode)
    }

    @Test
    fun aKindAsksAboutThisWeekOrEverythingSoFarOrTheWholeSet() {
        val week = ReadingDto(acts(2, 14), acts(3, 10))
        fun asking(scope: GameScope) =
            setup.withScope(setup.withReading(setup.firstGame(), week), PracticeKind.DETAIL, scope).readingOf(PracticeKind.DETAIL)
        assertEquals(week, asking(GameScope.WEEK))
        assertEquals(ReadingDto(acts(1, 1), acts(3, 10)), asking(GameScope.CUMULATIVE))
        assertEquals(ReadingDto(acts(1, 1), VerseDto("ROM", 1, 32)), asking(GameScope.ALL))
    }

    @Test
    fun aChosenScopeStaysWhenTheReadingMoves() {
        val chosen = setup.withScope(setup.withScope(setup.firstGame(), PracticeKind.HEADING, GameScope.WEEK), PracticeKind.DETAIL, GameScope.ALL)
        val moved = setup.withReading(chosen, ReadingDto(acts(3, 1), acts(3, 9)))
        assertEquals(ReadingDto(acts(3, 1), acts(3, 26)), moved.readingOf(PracticeKind.HEADING))
        assertEquals(ReadingDto(acts(1, 1), VerseDto("ROM", 1, 32)), moved.readingOf(PracticeKind.DETAIL))
        assertEquals(ReadingDto(acts(1, 1), acts(3, 26)), moved.readingOf(PracticeKind.WHAT_HAPPENS))
    }

    @Test
    fun settingsSavedBeforeScopesGetTheUsualOnes() {
        val week = """{"from":{"bookCode":"ACT","chapter":2,"verse":14},"to":{"bookCode":"ACT","chapter":3,"verse":10}}"""
        val own = """{"from":{"bookCode":"ACT","chapter":3,"verse":1},"to":{"bookCode":"ACT","chapter":3,"verse":2}}"""
        val saved = Json.decodeFromString<GameSettingsDto>(
            """{"reading":$week,"kinds":[{"kind":"HEADING","on":true,"reading":$own},{"kind":"DETAIL","on":false,"reading":$own}],"questions":7}""",
        )
        val game = setup.startingFrom(saved)
        assertEquals(ReadingDto(acts(1, 1), acts(3, 26)), game.readingOf(PracticeKind.HEADING))
        assertEquals(ReadingDto(acts(2, 14), acts(3, 10)), game.readingOf(PracticeKind.DETAIL))
        assertEquals(listOf(true, false), game.kinds.map { it.on })
        assertEquals(7, game.questions)
    }

    @Test
    fun settingsFromAnotherStudySetKeepAllButTheVerses() {
        val genesis = ReadingDto(VerseDto("GEN", 1, 1), VerseDto("GEN", 2, 3))
        val first = setup.firstGame()
        val saved = setup.withScope(first, PracticeKind.DETAIL, GameScope.ALL).let { settings ->
            settings.copy(reading = genesis, questions = 7, kinds = settings.kinds.map { it.copy(reading = genesis) })
        }
        val game = setup.startingFrom(saved)
        assertEquals(first.reading, game.reading)
        assertEquals(ReadingDto(acts(1, 1), VerseDto("ROM", 1, 32)), game.readingOf(PracticeKind.DETAIL))
        assertEquals(7, game.questions)
        assertEquals(first, setup.startingFrom(null))
    }

    @Test
    fun aReadingNeverEndsBeforeItBegins() {
        val reading = ReadingDto(acts(2, 14), acts(2, 40))
        assertEquals(ReadingDto(acts(3, 5), acts(3, 26)), setup.startingAt(reading, acts(3, 5)))
        assertEquals(ReadingDto(acts(2, 20), acts(2, 40)), setup.startingAt(reading, acts(2, 20)))
        assertEquals(ReadingDto(acts(1, 1), acts(1, 9)), setup.endingAt(reading, acts(1, 9)))
        assertEquals(ReadingDto(acts(2, 14), VerseDto("ROM", 1, 3)), setup.endingAt(reading, VerseDto("ROM", 1, 3)))
        assertEquals(ReadingDto(VerseDto("ROM", 1, 3), VerseDto("ROM", 1, 32)), setup.startingAt(reading, VerseDto("ROM", 1, 3)))
    }

    @Test
    fun aReadingIsNamedAsShortlyAsItCanBe() {
        fun label(from: VerseDto, to: VerseDto) = setup.label(ReadingDto(from, to))
        assertEquals("Acts 2:14–40", label(acts(2, 14), acts(2, 40)))
        assertEquals("Acts 2:14", label(acts(2, 14), acts(2, 14)))
        assertEquals("Acts 2:14–3:10", label(acts(2, 14), acts(3, 10)))
        assertEquals("Acts 2", label(acts(2, 1), acts(2, 47)))
        assertEquals("Acts 1–3", label(acts(1, 1), acts(3, 26)))
        assertEquals("Acts 1:1 – Romans 1:3", label(acts(1, 1), VerseDto("ROM", 1, 3)))
        assertEquals("Acts 1 – Romans 1", label(acts(1, 1), VerseDto("ROM", 1, 32)))
    }
}
