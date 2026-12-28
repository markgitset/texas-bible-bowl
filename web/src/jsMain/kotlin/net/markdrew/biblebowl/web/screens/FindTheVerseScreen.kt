package net.markdrew.biblebowl.web.screens

import kotlinx.browser.window
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.FindVerseQuestionDto
import net.markdrew.biblebowl.api.FindVerseRunRequest
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.VerseAnswerDto
import net.markdrew.biblebowl.generation.quiz.QuizSound
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.spinner
import net.markdrew.biblebowl.web.ui.QuizAudio
import net.markdrew.biblebowl.web.ui.runProgress
import net.markdrew.biblebowl.web.ui.soundToggle
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLSelectElement
import kotlin.js.Date
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Seconds for each question on the real Round 1: 25 minutes for 40. */
private const val TEST_PACE_SECONDS = 38

/** Find the Verse: look up quotations in a paper Bible against a clock that only counts up. */
object FindTheVerseScreen {

    fun render(container: HTMLElement) {
        val person = PracticeDevice.person ?: return Shell.navigate(Routes.PRACTICE)
        container.clear()
        val root = container.child("div")
        root.child("h1", "page-title", "Find the Verse")
        root.child("p", "fs-5", "Get your paper Bible.")
        root.child(
            "p", "text-muted",
            "You'll see ten quotations, one at a time. Find each one and type its chapter and verse. The clock " +
                "counts up, so take the time you need.",
        )
        root.child("button", "btn btn-primary btn-lg w-100", "Start") {
            setAttribute("type", "button")
            onClick { start(root, person) }
        }.focus()
    }

    private fun start(root: HTMLElement, person: PracticePersonDto) {
        root.clear()
        root.spinner()
        Shell.scope.launch {
            try {
                val questions = Session.api.findTheVerse(person.id)
                if (root.isShowing) Run(root, person, questions).draw()
            } catch (e: Throwable) {
                if (root.isShowing) practiceProblem(root, e) { start(root, person) }
            }
        }
    }

    private class Run(
        private val root: HTMLElement,
        private val person: PracticePersonDto,
        private val questions: List<FindVerseQuestionDto>,
    ) {
        /** Made once, so that saving again after a lost reply saves the same run. */
        @OptIn(ExperimentalUuidApi::class)
        private val id = Uuid.random().toString()
        private val answers = mutableListOf<VerseAnswerDto>()
        private val books = Session.studySet.books

        fun draw() {
            root.clear()
            if (questions.isEmpty()) {
                root.child("p", "text-muted", "There are no quotations to ask about yet.")
                return
            }
            val question = questions.getOrNull(answers.size) ?: return save()

            root.runProgress(answers.size, questions.size)
            lateinit var clock: HTMLElement
            root.child("div", "d-flex justify-content-between align-items-center mb-2") {
                child("span", "text-muted small", "Quotation ${answers.size + 1} of ${questions.size}")
                child("div", "d-flex align-items-center gap-2") {
                    soundToggle()
                    child("a", "btn btn-sm btn-outline-secondary", "Stop") { setAttribute("href", "#${Routes.PRACTICE}") }
                }
            }
            root.child("p", "d-flex justify-content-between mb-2") {
                clock = child("span", "fw-semibold", "0:00") { setAttribute("aria-hidden", "true") }
                child("span", "text-muted small", "Test pace: $TEST_PACE_SECONDS seconds each")
            }
            root.child("div", "card section-card mb-3") {
                child("div", "card-body") { child("p", "fs-5 mb-0", "“${question.quotation}”") }
            }

            val startedAt = Date.now()
            var ticking = 0
            ticking = window.setInterval({
                if (clock.isShowing) clock.textContent = minutes(Date.now() - startedAt) else window.clearInterval(ticking)
            }, 250)
            answerForm(question) { correct ->
                window.clearInterval(ticking)
                answers += VerseAnswerDto(question.questionKey, correct, (Date.now() - startedAt).toLong())
            }
        }

        private fun answerForm(question: FindVerseQuestionDto, onAnswer: (Boolean) -> Unit) {
            val form = root.child("form")
            var book: HTMLSelectElement? = null
            lateinit var chapter: HTMLInputElement
            lateinit var verse: HTMLInputElement
            lateinit var check: HTMLButtonElement
            form.child("div", "row g-2 align-items-end mb-3") {
                if (books.size > 1) {
                    child("div", "col-12 col-sm-4") {
                        child("label", "form-label", "Book") { setAttribute("for", "find-book") }
                        book = child("select", "form-select form-select-lg") {
                            id = "find-book"
                            setAttribute("required", "")
                            child("option", text = "Choose…") { setAttribute("value", "") }
                            books.forEach { b -> child("option", text = b.briefName) { setAttribute("value", b.name) } }
                        } as HTMLSelectElement
                    }
                }
                chapter = numberBox("find-chapter", "Chapter")
                verse = numberBox("find-verse", "Verse")
                child("div", "col-12 col-sm-auto d-grid") {
                    check = child("button", "btn btn-primary btn-lg", "Check") { setAttribute("type", "submit") } as HTMLButtonElement
                }
            }
            val footer = form.child("div") { setAttribute("role", "status") }
            (book ?: chapter).focus()
            form.addEventListener("submit", { event ->
                event.preventDefault()
                if (check.disabled) return@addEventListener
                val picked = book?.value ?: question.bookCode
                val correct = picked == question.bookCode &&
                    chapter.value.toIntOrNull() == question.chapter && verse.value.toIntOrNull() == question.verse
                onAnswer(correct)
                listOfNotNull(book, chapter, verse, check).forEach { it.setAttribute("disabled", "") }
                QuizAudio.play(if (correct) QuizSound.CORRECT else QuizSound.WRONG)
                footer.child("p", if (correct) "fw-semibold text-success fs-5" else "fs-5") {
                    if (correct) append("✓ Correct") else {
                        append("It's ")
                        child("strong", text = question.reference())
                    }
                }
                val last = answers.size == questions.size
                form.child("button", "btn btn-primary w-100", if (last) "Finish" else "Next") {
                    setAttribute("type", "button")
                    onClick { draw() }
                }.focus()
            })
        }

        private fun HTMLElement.numberBox(boxId: String, label: String): HTMLInputElement {
            lateinit var box: HTMLInputElement
            child("div", "col") {
                child("label", "form-label", label) { setAttribute("for", boxId) }
                box = child("input", "form-control form-control-lg") as HTMLInputElement
            }
            box.id = boxId
            box.type = "text"
            box.required = true
            box.maxLength = 3
            box.setAttribute("inputmode", "numeric")
            box.setAttribute("pattern", "[0-9]+")
            box.setAttribute("title", "A number")
            box.setAttribute("autocomplete", "off")
            return box
        }

        private fun FindVerseQuestionDto.reference(): String =
            "${bookByCode(bookCode)?.briefName ?: bookCode} $chapter:$verse"

        private fun save() {
            root.clear()
            root.spinner()
            Shell.scope.launch {
                try {
                    val saved = Session.api.saveVerseRun(person.id, FindVerseRunRequest(id, answers))
                    if (!root.isShowing) return@launch
                    drawFinish(saved.right, saved.total, saved.elapsedMs)
                } catch (e: Throwable) {
                    if (root.isShowing) practiceProblem(root, e) { save() }
                }
            }
        }

        private fun drawFinish(right: Int, total: Int, elapsedMs: Long) {
            root.clear()
            root.child("div", "card section-card") {
                child("div", "card-body text-center py-4") {
                    child("h1", "page-title", "Find the Verse")
                    child("p", "fs-4 mb-1", "$right of $total found")
                    child("p", "mb-3", "Average time: ${elapsedMs / 1000 / total} seconds. Test pace: $TEST_PACE_SECONDS seconds.")
                    child("div", "d-grid gap-2 d-sm-flex justify-content-center") {
                        child("button", "btn btn-primary", "Go again") {
                            setAttribute("type", "button")
                            onClick { start(root, person) }
                        }
                        child("a", "btn btn-outline-primary", "Back to practice") { setAttribute("href", "#${Routes.PRACTICE}") }
                    }
                }
            }
            (root.querySelector("button") as? HTMLElement)?.focus()
        }
    }

    private fun minutes(ms: Double): String {
        val seconds = (ms / 1000).toInt()
        return "${seconds / 60}:${"${seconds % 60}".padStart(2, '0')}"
    }
}
