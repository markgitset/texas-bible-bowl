package net.markdrew.biblebowl.model

/**
 * One thing that happens under a heading, in our own plain words.
 *
 * @param heading the heading's first verse
 * @param verse where it happens, as shown with the answer (e.g. "Acts 2:4")
 */
data class HeadingEvent(val heading: VerseRef, val verse: String, val text: String)

/**
 * Loads a study set's `heading-events.tsv`: heading verse, event verse, text. Blank lines and lines starting
 * with `#` are ignored. The descriptions are the app's own words, not ESV text, so the file ships in the jar.
 */
object HeadingEvents {

    /** Empty when the set has no file. */
    fun load(studySet: StudySet): List<HeadingEvent> =
        HeadingEvents::class.java.getResourceAsStream("/${studySet.simpleName}/heading-events.tsv")
            ?.use { parse(it.readBytes().decodeToString()) }
            .orEmpty()

    /** @throws IllegalArgumentException naming the line, if one doesn't have exactly three filled columns */
    fun parse(tsv: String): List<HeadingEvent> = tsv.lines().withIndex()
        .filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }
        .map { (index, line) ->
            val columns = line.split('\t').map { it.trim() }
            require(columns.size == 3 && columns.none { it.isEmpty() }) {
                "heading-events line ${index + 1} needs a heading verse, an event verse and a text: $line"
            }
            HeadingEvent(VerseRef.parse(columns[0]), columns[1], columns[2])
        }
}
