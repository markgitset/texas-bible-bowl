package net.markdrew.biblebowl.server.game

import kotlinx.coroutines.runBlocking
import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.SubmitQuestionRequest
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.HeadingEvent
import net.markdrew.biblebowl.model.Round
import net.markdrew.biblebowl.model.StudySet
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.server.InventedChapter
import net.markdrew.biblebowl.server.data.DEFAULT_SEASON
import net.markdrew.biblebowl.server.data.InMemoryQuestionRepository
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.data.InMemoryUserRepository
import net.markdrew.biblebowl.server.inventedStudyService
import net.markdrew.biblebowl.server.seedStudyGuideQuestions
import net.markdrew.biblebowl.server.study.practice.PracticeCatalog
import net.markdrew.biblebowl.server.study.practice.PracticeCatalogs
import java.time.Clock
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a live game asks from a reading, over invented text in two numbered books. */
class GameCatalogTest {

    private val service = inventedStudyService(
        StudySet("Two books", "game-test", Book.SA1.chapterRange(31, 31), Book.SA2.chapterRange(1, 3)),
        listOf(
            InventedChapter(
                "The Long Road" to listOf("Winter came.", "A baker of Joppa went to Lydda.", "Everyone slept."),
                "A Quiet Supper" to listOf("In Tarsus they ate bread.", "Then they sang."),
            ),
            InventedChapter("The Storm" to listOf("The wind reached Antioch.", "Everyone hid.")),
            InventedChapter("The Long Road" to listOf("The baker came home by way of Damascus.")),
            InventedChapter(
                "The Counting" to (1..40).map { "Sack number $it was carried in." },
                "The End" to listOf("A baker of Joppa went to Lydda."),
            ),
        ),
    )

    private val bank = InMemoryQuestionRepository()

    private fun catalog(vararg events: HeadingEvent): PracticeCatalog =
        runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { events.toList() }.forService(service) }

    private fun first(verse: Int) = VerseRef(Book.SA1, 31, verse)
    private fun second(chapter: Int, verse: Int) = VerseRef(Book.SA2, chapter, verse)

    private fun detail(
        vararg references: String, chapter: Int = 3, choices: List<String> = listOf("a", "b", "c", "d"),
    ): String {
        val request = SubmitQuestionRequest(Round.FACT_FINDER, "Who? ${references.toList()} $choices", "a", references.toList(), choices, "SA2", chapter)
        return "D:" + bank.submit("author", null, request, Book.SA2).id.also { bank.setStatus(it, QuestionStatus.APPROVED) }
    }

    private val everything = first(1)..second(3, 41)

    private fun VerseRef.key(kind: String) = "$kind:$absoluteVerse"

    @Test
    fun headingsCoverWholeChaptersHoweverLittleWasRead() {
        val catalog = catalog()
        assertEquals(listOf(first(1).key("H"), first(4).key("H")), catalog.keysIn(PracticeKind.HEADING, first(1)..first(2)))
        assertEquals(listOf(first(1).key("W"), first(4).key("W")), catalog.keysIn(PracticeKind.WHAT_HAPPENS, first(5)..first(5)))
    }

    @Test
    fun aReadingCanCrossBooks() {
        assertEquals(
            listOf(first(1).key("H"), first(4).key("H"), second(1, 1).key("H")),
            catalog().keysIn(PracticeKind.HEADING, first(5)..second(1, 1)),
        )
    }

    @Test
    fun aRepeatedHeadingIsAskedOnlyWhenItsFirstPlaceWasRead() {
        val catalog = catalog()
        assertEquals(listOf(second(1, 1).key("H")), catalog.keysIn(PracticeKind.HEADING, second(1, 1)..second(2, 1)))
        val asked = assertNotNull(catalog.gameQuestion(first(1).key("H"), everything, Random(0))).asked
        assertEquals("1 Sam 31", asked.answer)
        assertEquals("1 Sam 31", asked.choices[assertNotNull(asked.correctChoice)])
    }

    @Test
    fun whatHappensNeverUsesAnEventFromALaterChapter() {
        // As Acts 22:30 does, this heading runs into the next chapter.
        val runsOn = inventedStudyService(
            StudySet("Two chapters", "runs-on", Book.ACT.chapterRange(1, 2)),
            listOf(
                InventedChapter("The Storm" to listOf("The wind rose."), "The Trial" to listOf("They sat down.")),
                InventedChapter("" to listOf("He shouted.", "They argued."), "The End" to listOf("All went home.")),
            ),
        )
        val trial = VerseRef(Book.ACT, 1, 2)
        fun prompts(vararg events: HeadingEvent): Set<String> {
            val catalog = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { events.toList() }.forService(runsOn) }
            val chapterOne = VerseRef(Book.ACT, 1, 1)..trial
            assertTrue(trial.key("W") in catalog.keysIn(PracticeKind.WHAT_HAPPENS, chapterOne))
            return (0..20).mapNotNull { catalog.gameQuestion(trial.key("W"), chapterOne, Random(it))?.asked?.prompt }.toSet()
        }
        val later = HeadingEvent(trial, "Acts 2:1", "Somebody shouts")
        assertEquals(setOf("A court gathers"), prompts(HeadingEvent(trial, "Acts 1:2", "A court gathers"), later))
        assertEquals(setOf("They sat down."), prompts(later), "with no event left, its verses do")
    }

    @Test
    fun aQuestionWithTooFewOrTooManyChoicesIsNeverAsked() {
        val six = detail("2 Samuel 3:1", choices = listOf("a", "b", "c", "d", "e", "f"))
        assertNull(catalog().gameQuestion(six, everything, Random(0)))
    }

    @Test
    fun referencesAreReadHoweverPeopleWriteThem() {
        val written = listOf("2 Samuel 3:2", "2 SAMUEL 3:2", "2 Sam. 3:2", "2\u00A0Samuel\u00A03:2", "3:2", " 3:2-4").map { detail(it) }
        assertEquals(written.toSet(), catalog().keysIn(PracticeKind.DETAIL, second(3, 2)..second(3, 2)).toSet())
    }

    @Test
    fun aRepeatedVerseOpensThePlaceThatWasRead() {
        val key = first(2).key("F") // also 2 Samuel 3:41
        assertEquals(second(3, 41).absoluteVerse, catalog().gameQuestion(key, second(3, 41)..second(3, 41), Random(0))?.at)
    }

    @Test
    fun aDetailCountsWhenItsFirstVerseWasRead() {
        val range = detail("2 Samuel 3:4-5")
        val list = detail("2 Samuel 3:15", "2 Samuel 3:34")
        val brief = detail("2 Sam 3:2")
        val catalog = catalog()
        fun read(from: Int, to: Int) = catalog.keysIn(PracticeKind.DETAIL, second(3, from)..second(3, to)).toSet()
        assertEquals(setOf(range), read(4, 4))
        assertEquals(emptySet(), read(5, 14))
        assertEquals(setOf(list), read(15, 15))
        assertEquals(emptySet(), read(16, 40))
        assertEquals(setOf(range, list, brief), read(1, 41))
    }

    @Test
    fun aDetailWithNoVerseNeedsItsWholeChapterRead() {
        val none = detail()
        val nonsense = detail("somewhere in there")
        val missing = detail("2 Samuel 3:99")
        val catalog = catalog()
        assertEquals(emptyList(), catalog.keysIn(PracticeKind.DETAIL, second(3, 1)..second(3, 40)))
        assertEquals(emptyList(), catalog.keysIn(PracticeKind.DETAIL, second(3, 2)..second(3, 41)))
        assertEquals(setOf(none, nonsense, missing), catalog.keysIn(PracticeKind.DETAIL, second(2, 1)..second(3, 41)).toSet())
        assertEquals(second(3, 1).absoluteVerse, catalog.gameQuestion(none, everything, Random(0))?.at)
    }

    @Test
    fun aBlankCountsWhenAnyPlaceOfItsWordingWasRead() {
        val key = first(2).key("F") // also 2 Samuel 3:41
        val catalog = catalog()
        assertTrue(key in catalog.keysIn(PracticeKind.FILL_BLANK, first(2)..first(2)))
        assertTrue(key in catalog.keysIn(PracticeKind.FILL_BLANK, second(3, 41)..second(3, 41)))
        assertTrue(key !in catalog.keysIn(PracticeKind.FILL_BLANK, first(3)..second(3, 40)))
    }

    @Test
    fun everyStudyGuideQuestionBelongsToAReading() {
        val guide = InMemoryQuestionRepository()
        seedStudyGuideQuestions(InMemoryUserRepository(), guide, InMemorySeasonRepository(DEFAULT_SEASON.copy(studySet = "acts")))
        val acts = inventedStudyService(
            "acts-shaped", *Array(28) { InventedChapter("Part ${it + 1}" to (1..61).map { verse -> "Line $verse of part ${it + 1}." }) },
        )
        val catalog = runBlocking { PracticeCatalogs(guide, Clock.systemUTC()) { emptyList() }.forService(acts) }
        fun count(from: VerseRef, to: VerseRef) = catalog.keysIn(PracticeKind.DETAIL, from..to).size
        fun acts(chapter: Int, verse: Int) = VerseRef(Book.ACT, chapter, verse)
        assertEquals(1646, count(acts(1, 1), acts(28, 61)))
        assertEquals(54, count(acts(9, 1), acts(9, 31)))
        // Every one names a verse, so none has to wait for its whole chapter.
        assertEquals(1646, (1..28).sumOf { count(acts(it, 1), acts(it, 60)) })
    }

    @Test
    fun everythingAskedHasTwoToFiveChoicesAndOneIsRight() {
        detail("2 Samuel 3:1", choices = listOf("a", "b", "c", "d", "e"))
        val six = detail("2 Samuel 3:1", choices = listOf("a", "b", "c", "d", "e", "f"))
        val catalog = catalog()
        for (kind in PracticeKind.entries) {
            val keys = catalog.keysIn(kind, first(1)..second(3, 41))
            assertTrue(keys.isNotEmpty(), "nothing to ask of $kind")
            assertTrue(six !in keys)
            for (key in keys) {
                val asked = assertNotNull(catalog.gameQuestion(key, everything, Random(0))).asked
                assertEquals(kind, asked.kind)
                assertTrue(asked.choices.size in 2..5, "$asked")
                assertTrue(assertNotNull(asked.correctChoice) in asked.choices.indices)
            }
        }
        assertNull(catalog.gameQuestion("H:nonsense", everything, Random(0)))
    }

    @Test
    fun headingsWithNothingToChooseBetweenAreLeftOut() {
        val oneChapter = inventedStudyService("one-chapter", InventedChapter("Alone" to listOf("Nobody came.")))
        val catalog = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { emptyList() }.forService(oneChapter) }
        val all = VerseRef(Book.ACT, 1, 1)..VerseRef(Book.ACT, 1, 1)
        assertEquals(emptyList(), catalog.keysIn(PracticeKind.HEADING, all))
        assertEquals(emptyList(), catalog.keysIn(PracticeKind.WHAT_HAPPENS, all))
    }

    // --- races ----------------------------------------------------------------------------

    private fun race(vararg kinds: PracticeKind, reading: ReadingDto) = GameSettingsDto(
        reading, kinds.map { GameKindDto(it, on = true, reading) }, questions = 5, mode = GameMode.RACE,
    )
    private val whole = ReadingDto(VerseDto("SA1", 31, 1), VerseDto("SA2", 3, 41))

    @Test
    fun aRaceAsksEverythingButAtMostTwentyVerses() {
        repeat(7) { detail("2 Samuel 3:${it + 1}") }
        val settings = race(PracticeKind.HEADING, PracticeKind.DETAIL, PracticeKind.FILL_BLANK, reading = whole)
        val chosen = assertNotNull(catalog().chooseGame(settings, recent = emptySet(), Random(0)))
        val byKind = chosen.groupBy { it.asked.kind }.mapValues { it.value.size }
        assertEquals(mapOf(PracticeKind.HEADING to 5, PracticeKind.DETAIL to 7, PracticeKind.FILL_BLANK to 20), byKind)
        assertEquals(chosen.size, chosen.map { it.asked.itemKey }.toSet().size)
    }

    @Test
    fun whatHappensIsAVerseWhenNobodyHasWrittenAnything() {
        val headings = inventedStudyService(
            StudySet("Many headings", "many", Book.ACT.chapterRange(1, 10)),
            List(10) { chapter -> InventedChapter(*Array(3) { "Part ${chapter * 3 + it}" to listOf("Line ${chapter * 3 + it}.") }) },
        )
        val reading = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 10, 3))
        fun count(events: List<HeadingEvent>) = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { events }.forService(headings) }
            .chooseGame(race(PracticeKind.WHAT_HAPPENS, PracticeKind.FILL_BLANK, reading = reading), emptySet(), Random(0))
            .let { assertNotNull(it) }.groupingBy { it.asked.kind }.eachCount()
        assertEquals(mapOf(PracticeKind.WHAT_HAPPENS to 10, PracticeKind.FILL_BLANK to 10), count(emptyList()))
        val written = (0..29).map { HeadingEvent(VerseRef(Book.ACT, it / 3 + 1, it % 3 + 1), "Acts ${it / 3 + 1}:${it % 3 + 1}", "Event $it") }
        assertEquals(mapOf(PracticeKind.WHAT_HAPPENS to 30, PracticeKind.FILL_BLANK to 20), count(written))
    }

    @Test
    fun aRaceHasAtMostTwoHundredQuestionsEvenlyFromEachKind() {
        repeat(230) { detail("2 Samuel 3:${it % 40 + 1}", choices = listOf("a", "b", "c", "x$it")) }
        val chosen = assertNotNull(catalog().chooseGame(race(PracticeKind.HEADING, PracticeKind.DETAIL, reading = whole), emptySet(), Random(0)))
        assertEquals(200, chosen.size)
        assertEquals(5, chosen.count { it.asked.kind == PracticeKind.HEADING })
    }

    @Test
    fun aPassageIsTheHeadingsVersesAndAtMostTwenty() {
        fun passage(verse: VerseRef) = catalog().passage(verse).map { it.ref }
        assertEquals((1..3).map(::first), passage(first(1)))
        assertEquals((1..3).map(::first), passage(first(3)))
        assertEquals((1..20).map { second(3, it) }, passage(second(3, 1)))
        assertEquals((1..20).map { second(3, it) }, passage(second(3, 20)))
        assertEquals((6..25).map { second(3, it) }, passage(second(3, 25)))
        assertEquals((21..40).map { second(3, it) }, passage(second(3, 40)))
        assertEquals("Winter came.", catalog().passage(first(1)).first().text)
    }

    @Test
    fun aQuestionKnowsWhereItsPassageIs() {
        val catalog = catalog()
        assertEquals(first(4).absoluteVerse, catalog.gameQuestion(first(4).key("H"), everything, Random(0))?.at)
        assertEquals(first(2).absoluteVerse, catalog.gameQuestion(first(2).key("F"), everything, Random(0))?.at)
        val detail = detail("2 Samuel 3:7-9")
        assertEquals(second(3, 7).absoluteVerse, catalog().gameQuestion(detail, everything, Random(0))?.at)
    }
}
