package net.markdrew.biblebowl.web.screens

import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.ChapterProgressDto
import net.markdrew.biblebowl.api.PracticeProgressDto
import net.markdrew.biblebowl.api.VerseRunDto
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.practiceChapterRoute
import net.markdrew.biblebowl.web.spinner
import org.w3c.dom.HTMLElement

/** How strong each chapter is, with a way to practice it, and past Find the Verse runs. */
object ProgressScreen {

    fun render(container: HTMLElement) {
        // An adult may look at anyone on their account without handing the device over.
        val watching = Shell.currentParams()["person"]?.takeUnless { PracticeDevice.isChildDevice }
        val practicing = PracticeDevice.person
        if (watching == null && practicing == null) return Shell.navigate(Routes.PRACTICE)
        container.clear()
        val body = container.child("div")
        body.spinner()
        Shell.scope.launch {
            try {
                val person =
                    if (watching == null) practicing!!
                    else Session.api.practicePeople().people.firstOrNull { it.id == watching }
                        ?: return@launch Shell.navigate(Routes.PRACTICE_PEOPLE)
                val progress = Session.api.practiceProgress(person.id)
                if (!body.isShowing) return@launch
                body.clear()
                body.child("h1", "page-title", if (person.isSelf) "Your progress" else "${person.firstName}'s progress")
                draw(body, progress, canPractice = watching == null)
                if (watching != null) {
                    body.child("a", "btn btn-outline-primary", "Back to who's practicing") { setAttribute("href", "#${Routes.PRACTICE_PEOPLE}") }
                }
            } catch (e: Throwable) {
                if (body.isShowing) practiceProblem(body, e) { render(container) }
            }
        }
    }

    private fun draw(body: HTMLElement, progress: PracticeProgressDto, canPractice: Boolean) {
        body.child(
            "p", "text-muted",
            "Something is strong once you've gotten it right on three separate days. Headings count the most, then what " +
                "happens under them, then details, then filling in blanks. " +
                if (canPractice) "Open a chapter to see each one or to practice it." else "Open a chapter to see each one.",
        )
        val chapters = progress.chapters.mapNotNull { dto -> dto.chapter.ref()?.let { it to dto } }
        chapters.groupBy({ it.first.book }) { it }.forEach { (book, inBook) ->
            if (!Session.studySet.isSingleBook) body.child("h2", "h5 mt-3", book.briefName)
            body.child("div", "row row-cols-1 row-cols-md-2 row-cols-lg-3 g-2 align-items-start") {
                inBook.forEach { (ref, dto) -> child("div", "col") { chapterBox(ref, dto, canPractice) } }
            }
        }

        body.child("h2", "h5 mt-4", "Find the Verse")
        if (progress.verseRuns.isEmpty()) {
            body.child("p", "text-muted", "No runs yet.")
        } else {
            verseRuns(body, progress.verseRuns)
        }
        if (canPractice) body.child("a", "btn btn-outline-primary", "Find the Verse") { setAttribute("href", "#${Routes.PRACTICE_FIND_THE_VERSE}") }
    }

    private fun HTMLElement.chapterBox(ref: ChapterRef, dto: ChapterProgressDto, canPractice: Boolean) {
        child("details", "card section-card") {
            child("summary", "card-body py-2") {
                child("span", "fw-semibold", ref.label())
                child("span", "float-end", "${dto.percent}%")
                child("div", "progress mt-1") {
                    setAttribute("style", "height: 6px;")
                    setAttribute("aria-hidden", "true") // the percent says it in text
                    child("div", "progress-bar") { setAttribute("style", "width: ${dto.percent}%; background-color:var(--tbb-navy);") }
                }
            }
            child("div", "px-3 pb-3") {
                dto.kinds.forEach { kind ->
                    child("div", "d-flex justify-content-between small") {
                        child("span", text = kind.kind.label)
                        val started = kind.started - kind.strong
                        child(
                            "span", "text-muted",
                            "${kind.strong} of ${kind.needed} strong" + if (started > 0) ", $started started" else "",
                        )
                    }
                }
                if (dto.kinds.isEmpty()) child("p", "small text-muted mb-0", "Nothing to ask about yet.")
                else if (canPractice) child("a", "btn btn-primary btn-sm mt-2", "Practice this") {
                    setAttribute("href", "#${practiceChapterRoute(ref)}")
                    setAttribute("aria-label", "Practice ${ref.label()}")
                }
            }
        }
    }

    private fun verseRuns(body: HTMLElement, runs: List<VerseRunDto>) {
        body.child("div", "table-responsive") {
            child("table", "table table-sm") {
                child("thead") {
                    child("tr") { listOf("Date", "Right", "Average time").forEach { child("th", text = it) { setAttribute("scope", "col") } } }
                }
                child("tbody") {
                    runs.forEach { run ->
                        child("tr") {
                            child("td", text = run.date)
                            child("td", text = "${run.right} of ${run.total}")
                            child("td", text = "${run.elapsedMs / 1000 / run.total} seconds")
                        }
                    }
                }
            }
        }
    }
}
