package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.StudySet
import net.markdrew.biblebowl.server.esv.EsvPassageService
import net.markdrew.biblebowl.server.esv.InMemoryEsvCache
import net.markdrew.biblebowl.server.study.StudyDataService
import kotlin.time.Duration.Companion.milliseconds

/**
 * One invented chapter: headings, each with the verses under it. Verses are numbered straight through. An empty first
 * heading means that the chapter begins partway through the last chapter's section.
 */
internal class InventedChapter(vararg val sections: Pair<String, List<String>>)

/** A study service over invented chapters 1, 2, 3… of Acts, in the format the ESV sends. */
internal fun inventedStudyService(simpleName: String, vararg chapters: InventedChapter): StudyDataService {
    val texts = chapters.withIndex().associate { (index, chapter) ->
        val verses = ChapterRef(Book.ACT, index + 1).verseRange()
        var number = 0
        "${verses.start.absoluteVerse}-${verses.endInclusive.absoluteVerse}" to
            chapter.sections.joinToString("\n\n") { (title, texts) ->
                (if (title.isEmpty()) "  " else "_".repeat(55) + "\n$title\n\n  ") + texts.joinToString(" ") { "[${++number}] $it" }
            }
    }
    val client = HttpClient(MockEngine { request ->
        val query = request.url.parameters["q"].orEmpty()
        val chapter = query.substring(4, 7).toInt()
        val text = Json.encodeToString(texts.getValue(query))
        respond(
            """{"query": "$query", "canonical": "Acts $chapter", "passages": [$text]}""",
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
    })
    return StudyDataService(
        esv = EsvPassageService(
            client, InMemoryEsvCache(), token = "test-esv-token", baseUrl = "https://fake.esv",
            minFetchInterval = 0.milliseconds, // the wait between chapters is for the real ESV
        ),
        studySet = StudySet("Acts 1-${chapters.size}", simpleName, Book.ACT.chapterRange(1, chapters.size)),
    )
}
