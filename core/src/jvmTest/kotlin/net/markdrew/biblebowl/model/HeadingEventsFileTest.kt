package net.markdrew.biblebowl.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What can be checked about Acts' list without the ESV text. */
class HeadingEventsFileTest {

    private val events = HeadingEvents.load(StandardStudySet.ACTS.set)
    private val headings = events.map { it.heading }.distinct()

    @Test
    fun everyHeadingHasTwoOrThreeEvents() {
        assertEquals(85, headings.size)
        assertEquals(emptyMap(), events.groupBy { it.heading }.filterValues { it.size !in 2..3 })
    }

    @Test
    fun everyEventHappensUnderItsOwnHeading() {
        assertEquals(headings.sorted(), headings)
        val nextHeading = headings.zipWithNext().toMap()
        for (event in events) {
            val verse = VerseRef.parse(event.verse)
            assertTrue(verse >= event.heading, "$event comes before its heading")
            nextHeading[event.heading]?.let { assertTrue(verse <= it, "$event is under a later heading") }
        }
    }

    @Test
    fun everyEventIsDifferentAndNamesNoChapter() {
        assertEquals(events.size, events.distinctBy { it.text.lowercase() }.size)
        assertEquals(emptyList(), events.filter { "chapter" in it.text.lowercase() })
    }
}
