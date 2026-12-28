package net.markdrew.biblebowl.server

import kotlinx.coroutines.runBlocking
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.api.SubmitQuestionRequest
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.HeadingEvent
import net.markdrew.biblebowl.model.Round
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.server.data.InMemoryQuestionRepository
import net.markdrew.biblebowl.server.study.practice.PracticeCatalog
import net.markdrew.biblebowl.server.study.practice.PracticeCatalogs
import kotlin.random.Random
import net.markdrew.biblebowl.api.QuestionDto
import net.markdrew.biblebowl.server.data.QuestionRepository
import net.markdrew.biblebowl.server.data.QuestionScope
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PracticeCatalogTest {

    /**
     * Invented text. "The Long Road" is a heading in chapters 1 and 3, and "And it was so." is verse 1:2 and
     * verse 4:2. The place names are ones the word lists know.
     */
    private val service = inventedStudyService(
        "practice-test",
        InventedChapter(
            "The Long Road" to listOf("A baker walked from Joppa to Lydda before winter.", "And it was so."),
            "A Quiet Supper" to listOf("In Tarsus they ate bread, and in Tarsus they slept."),
        ),
        InventedChapter("The Storm" to listOf("The wind reached Antioch and shattered the windows.", "Everyone hid.")),
        InventedChapter("The Long Road" to listOf("The baker returned by way of Damascus with God beside him.")),
        InventedChapter("A New Oven" to listOf("The baker of Joppa quickly mended a chimney.", "And it was so.")),
        InventedChapter("The Harvest" to listOf("The farmers sang loudly and gathered barley for the baker of Antioch.",
            "They thanked Jesus and trusted Christ and the Holy Spirit.")),
    )

    private val bank = InMemoryQuestionRepository()

    private fun catalog(events: List<HeadingEvent> = emptyList()): PracticeCatalog =
        runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { events }.forService(service) }

    private fun ch(n: Int) = ChapterRef(Book.ACT, n)
    private fun verse(chapter: Int, verse: Int) = VerseRef(Book.ACT, chapter, verse).absoluteVerse

    private fun PracticeCatalog.ask(key: String, level: Int = 0, seed: Int = 0): PracticeQuestionDto =
        assertNotNull(question(key, level, Random(seed)), "nothing to ask for $key")

    /** The same item asked many times, to see everything it might show. */
    private fun PracticeCatalog.askOften(key: String, level: Int = 0) = (0 until 200).map { ask(key, level, it) }

    private fun PracticeQuestionDto.right() = choices[assertNotNull(correctChoice)]

    private fun submit(
        prompt: String, answer: String = "a", choices: List<String> = listOf("a", "b", "c"), chapter: Int? = 1, approve: Boolean = true,
    ): String {
        val request = SubmitQuestionRequest(Round.FACT_FINDER, prompt, answer, listOf("Acts 1:1"), choices, "ACT", chapter)
        val id = bank.submit("author", null, request, Book.ACT).id
        if (approve) bank.setStatus(id, QuestionStatus.APPROVED)
        return id
    }

    // --- items -------------------------------------------------------------------

    @Test
    fun aRepeatedHeadingOrVerseIsOneItemInEachOfItsChapters() {
        val items = catalog().items.associateBy { it.key }
        assertEquals(listOf(ch(1), ch(3)), items.getValue("H:${verse(1, 1)}").chapters)
        assertEquals(PracticeKind.HEADING, items.getValue("H:${verse(1, 1)}").kind)
        assertEquals(listOf(ch(1)), items.getValue("H:${verse(1, 3)}").chapters)
        assertNull(items["H:${verse(3, 1)}"], "the second place of a repeated heading")
        assertEquals(PracticeKind.WHAT_HAPPENS, items.getValue("W:${verse(2, 1)}").kind)
        assertEquals(5, items.values.count { it.kind == PracticeKind.HEADING })
    }

    @Test
    fun everyItemCanBeAskedAndUnknownOnesCannot() {
        submit("Who?")
        val catalog = catalog()
        for (item in catalog.items) for (level in 0..5) {
            val question = catalog.ask(item.key, level)
            assertEquals(item.key, question.itemKey)
            assertEquals(item.kind, question.kind)
            assertTrue(question.prompt.isNotBlank() && question.answer.isNotBlank())
        }
        for (gone in listOf("D:gone", "H:${verse(9, 9)}", "F:x", "", "nonsense")) assertNull(catalog.question(gone, 0, Random(0)))
    }

    // --- headings ------------------------------------------------------------------

    @Test
    fun aHeadingOffersFourNeighboringChaptersInOrder() {
        val asked = catalog().askOften("H:${verse(2, 1)}")
        for (question in asked) {
            assertEquals("The Storm", question.prompt)
            assertEquals("Chapter 2", question.right())
            assertEquals("Chapter 2", question.answer)
            assertEquals(4, question.choices.size)
            assertEquals(question.choices.sorted(), question.choices)
            assertEquals("H:${verse(2, 1)}:choose", question.questionKey)
            assertNull(question.note)
            assertEquals(listOf("Acts 2:1-2"), question.references)
        }
        assertEquals(setOf(0, 1), asked.map { it.correctChoice }.toSet(), "the answer isn't always in the same position")
    }

    @Test
    fun aRepeatedHeadingNeverOffersItsOtherChapter() {
        for (question in catalog().askOften("H:${verse(1, 1)}", level = 1)) {
            assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 4", "Chapter 5"), question.choices)
            assertEquals("Chapter 1", question.right())
            assertEquals("This exact wording appears in 2 places: 1:1-2 · 3:1", question.note)
        }
    }

    @Test
    fun afterTwoRightTheChapterIsTyped() {
        val question = catalog().ask("H:${verse(1, 1)}", level = 2)
        assertEquals(emptyList(), question.choices)
        assertNull(question.correctChoice)
        assertEquals(listOf(ChapterDto("ACT", 1), ChapterDto("ACT", 3)), question.acceptedChapters)
        assertEquals("H:${verse(1, 1)}:type", question.questionKey)
    }

    /** "The Crossing" runs on into chapter 2, as two of the headings in Acts run on into the next chapter. */
    private val crossing = inventedStudyService(
        "crossing",
        InventedChapter("The Dock" to listOf("They bought rope."), "The Crossing" to listOf("The ship left at dawn.", "Gulls followed it.")),
        InventedChapter("" to listOf("At noon the sail tore."), "The Shore" to listOf("They walked to the inn.")),
        InventedChapter("The Inn" to listOf("Supper was cold.")),
        InventedChapter("The Road" to listOf("It rained.")),
        InventedChapter("The Gate" to listOf("It was shut.")),
    )

    @Test
    fun aHeadingThatRunsIntoTheNextChapterNeverOffersThatChapterAsWrong() {
        val catalog = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()).forService(crossing) }
        for (question in catalog.askOften("H:${verse(1, 2)}")) {
            assertEquals("Chapter 1", question.right())
            assertEquals(listOf("Chapter 1", "Chapter 3", "Chapter 4", "Chapter 5"), question.choices)
        }
    }

    // Someone who has studied only the first chapter is asked about this heading.
    @Test
    fun whatHappensShowsOnlyVersesFromTheChapterTheHeadingBeginsIn() {
        val catalog = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()) { emptyList() }.forService(crossing) }
        val prompts = catalog.askOften("W:${verse(1, 2)}").map { it.prompt }.toSet()
        assertEquals(setOf("The ship left at dawn.", "Gulls followed it."), prompts)
    }

    // --- what happens ----------------------------------------------------------------

    @Test
    fun whatHappensShowsAVerseFromUnderTheHeading() {
        val asked = catalog().askOften("W:${verse(2, 1)}")
        assertEquals(
            setOf("The wind reached Antioch and shattered the windows.", "Everyone hid."),
            asked.map { it.prompt }.toSet(),
        )
        for (question in asked) {
            assertEquals("The Storm", question.right())
            assertEquals(4, question.choices.toSet().size)
        }
        assertEquals(setOf("W:${verse(2, 1)}:v${verse(2, 1)}", "W:${verse(2, 1)}:v${verse(2, 2)}"), asked.map { it.questionKey }.toSet())
        assertEquals(setOf(0, 1, 2, 3), asked.map { it.correctChoice }.toSet())
    }

    @Test
    fun whatHappensNeverOffersAnotherHeadingTheVerseIsAlsoUnder() {
        val repeated = catalog().askOften("W:${verse(4, 1)}").filter { it.prompt == "And it was so." }
        assertTrue(repeated.isNotEmpty())
        for (question in repeated) {
            assertTrue("The Long Road" !in question.choices)
            assertEquals(4, question.choices.size)
            assertEquals("This exact wording appears in 2 places: 1:2 · 4:2", question.note)
        }
    }

    @Test
    fun whatHappensPrefersWrittenEvents() {
        val storm = VerseRef(Book.ACT, 2, 1)
        val catalog = catalog(listOf(HeadingEvent(storm, "Acts 2:1", "Glass breaks"), HeadingEvent(storm, "Acts 2:2", "People hide")))
        val asked = catalog.askOften("W:${verse(2, 1)}")
        assertEquals(setOf("Glass breaks", "People hide"), asked.map { it.prompt }.toSet())
        assertEquals(setOf("W:${verse(2, 1)}:e1", "W:${verse(2, 1)}:e2"), asked.map { it.questionKey }.toSet())
        assertEquals(listOf("Acts 2:2"), asked.first { it.prompt == "People hide" }.references)
        assertEquals("The Harvest", catalog.ask("W:${verse(5, 1)}").right(), "a heading without events still uses its verses")
    }

    // --- details ---------------------------------------------------------------------

    @Test
    fun aDetailIsTheBankQuestionWithItsChoicesShuffled() {
        val id = submit("Who baked?", answer = "The baker", choices = listOf("The baker", "The farmer", "A friend", "All of the above"))
        val catalog = catalog()
        assertEquals(listOf(ch(1)), catalog.items.single { it.key == "D:$id" }.chapters)
        val asked = catalog.askOften("D:$id")
        for (question in asked) {
            assertEquals("The baker", question.right())
            assertEquals("All of the above", question.choices.last(), "it only makes sense at the end")
            assertEquals("D:$id", question.questionKey)
            assertEquals(listOf("Acts 1:1"), question.references)
        }
        assertEquals(setOf(0, 1, 2), asked.map { it.correctChoice }.toSet())
    }

    @Test
    fun onlyUsableApprovedQuestionsAreDetails() {
        submit("not approved", approve = false)
        submit("about the whole book", chapter = null)
        submit("one choice", choices = listOf("a"))
        submit("no choices", choices = emptyList())
        submit("answer missing", answer = "z")
        submit("not in this set", chapter = 20)
        assertEquals(emptyList(), catalog().items.filter { it.kind == PracticeKind.DETAIL })
    }

    @Test
    fun aStatusChangeTakesEffectAtOnce() {
        val catalogs = PracticeCatalogs(bank, Clock.systemUTC()) { emptyList() }
        val id = submit("Who?")
        assertTrue(runBlocking { catalogs.forService(service) }.items.any { it.key == "D:$id" })
        bank.setStatus(id, QuestionStatus.REJECTED)
        val after = runBlocking { catalogs.forService(service) }
        assertTrue(after.items.none { it.key == "D:$id" })
        assertNull(after.question("D:$id", 0, Random(0)))
    }

    @Test
    fun theBankIsReadAgainOnlyWhenItMayHaveChanged() {
        var reads = 0
        val counted = object : QuestionRepository by bank {
            override fun list(status: QuestionStatus?, scope: QuestionScope, roundType: Round?, limit: Int?): List<QuestionDto> {
                reads++
                return bank.list(status, scope, roundType, limit)
            }
        }
        val clock = MovingClock(Instant.EPOCH)
        val catalogs = PracticeCatalogs(counted, clock) { emptyList() }
        fun readsAfter(times: Int) = repeat(times) { runBlocking { catalogs.forService(service) } }.let { reads }
        submit("Who?")
        assertEquals(1, readsAfter(5))
        submit("Who else?")
        assertEquals(2, readsAfter(5))
        clock.now += Duration.ofMinutes(9)
        assertEquals(2, readsAfter(5))
        clock.now += Duration.ofMinutes(2)
        assertEquals(3, readsAfter(5), "in case something else changed the database")
    }

    // --- fill in the blank -------------------------------------------------------------

    @Test
    fun theMissingWordIsBlankedEverywhereInTheVerse() {
        val asked = catalog().askOften("F:${verse(1, 3)}").filter { it.answer == "Tarsus" }
        assertTrue(asked.isNotEmpty())
        for (question in asked) {
            assertEquals("In ______ they ate bread, and in ______ they slept.", question.prompt)
            assertEquals("Tarsus", question.right())
            assertEquals("F:${verse(1, 3)}:tarsus", question.questionKey)
            assertTrue(setOf("Joppa", "Lydda", "Antioch", "Damascus").containsAll(question.choices - "Tarsus"), "${question.choices}")
            assertEquals(4, question.choices.toSet().size)
        }
    }

    @Test
    fun wrongWordsAreNeverElsewhereInTheVerse() {
        val asked = catalog().askOften("F:${verse(1, 1)}").filter { it.answer == "Joppa" }
        assertTrue(asked.isNotEmpty())
        for (question in asked) assertTrue("Lydda" !in question.choices)
    }

    @Test
    fun namesForGodAreNeverTheMissingWord() {
        val catalog = catalog()
        val blanks = catalog.items.filter { it.kind == PracticeKind.FILL_BLANK }.flatMap { catalog.askOften(it.key) }
        val names = setOf("God", "Jesus", "Christ", "Holy Spirit") // enough of them to make four choices
        assertTrue(blanks.none { question -> question.choices.any { it in names } })
        assertContains(blanks.map { it.answer }, "Damascus")
    }

    @Test
    fun possessivesDontGiveTheAnswerAway() {
        val boat = inventedStudyService(
            "possessives",
            InventedChapter("The Boat" to listOf("They sat in Paul’s boat.", "Barnabas slept.", "Silas rowed.", "Timothy fished.")),
        )
        val catalog = runBlocking { PracticeCatalogs(bank, Clock.systemUTC()).forService(boat) }
        val name = catalog.askOften("F:${verse(1, 1)}").first { it.answer.startsWith("Paul") }
        assertEquals("They sat in ______’s boat.", name.prompt)
        assertEquals(setOf("Paul", "Barnabas", "Silas", "Timothy"), name.choices.toSet())
    }

    @Test
    fun aVerseWithNothingWorthBlankingIsLeftOut() {
        val keys = catalog().items.map { it.key }
        assertTrue("F:${verse(1, 2)}" !in keys, "every word of it is ordinary")
        assertTrue("F:${verse(4, 2)}" !in keys)
    }

    @Test
    fun aWordFoundOnceIsBlankedAmongOthersThatCouldFit() {
        val asked = catalog().askOften("F:${verse(2, 1)}").filter { it.answer == "shattered" }
        assertTrue(asked.isNotEmpty())
        for (question in asked) {
            assertEquals(4, question.choices.toSet().size)
            assertTrue(question.choices.all { it.endsWith("ed") }, "grammar shouldn't give it away: ${question.choices}")
        }
    }

    // --- find the verse ------------------------------------------------------------------

    @Test
    fun findTheVerseAsksOnlyUniqueWordingFromStudiedChapters() {
        val catalog = catalog()
        val all = catalog.findTheVerse(ch(5), Random(1))
        assertTrue(all.size in 5..10)
        assertTrue(all.none { it.quotation.startsWith("And it was so") })
        assertEquals(all.size, all.map { it.chapter to it.verse }.toSet().size, "a verse is asked once")
        assertEquals(all.size, all.map { it.questionKey }.toSet().size)
        assertEquals(3, catalog.findTheVerse(ch(5), Random(1), count = 3).size)
        assertTrue(catalog.findTheVerse(ch(1), Random(1)).let { it.isNotEmpty() && it.all { q -> q.chapter == 1 && q.bookCode == "ACT" } })
        assertEquals(all.map { it.questionKey }.toSet(), catalog().findTheVerse(ch(5), Random(2)).map { it.questionKey }.toSet(), "keys are stable")
    }
}
