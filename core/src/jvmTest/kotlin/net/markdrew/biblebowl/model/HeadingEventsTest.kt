package net.markdrew.biblebowl.model

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HeadingEventsTest {

    @Test
    fun readsOneEventPerLine() {
        val events = HeadingEvents.parse(
            """
            # heading	event	what happens

            Acts 1:1	Acts 1:3	A traveler sets out
            Acts 1:1	Acts 1:4	  He stops for the night
            """.trimIndent().replace("\n", "\r\n"),
        )
        val heading = VerseRef(Book.ACT, 1, 1)
        assertEquals(
            listOf(HeadingEvent(heading, "Acts 1:3", "A traveler sets out"), HeadingEvent(heading, "Acts 1:4", "He stops for the night")),
            events,
        )
    }

    @Test
    fun aLineWithMissingColumnsIsNamed() {
        for (bad in listOf("Acts 1:1\tActs 1:4", "Acts 1:1\tActs 1:4\t ", "Acts 1:1\tActs 1:4\ttext\textra")) {
            val failure = assertFailsWith<IllegalArgumentException> { HeadingEvents.parse("Acts 1:1\tActs 1:3\tfine\n$bad") }
            assertContains(failure.message.orEmpty(), "line 2")
        }
    }

    @Test
    fun aSetWithoutAFileHasNone() {
        assertEquals(emptyList(), HeadingEvents.load(StudySet("Nope", "no-such-set", Book.ACT.chapterRange(1, 1))))
    }
}
