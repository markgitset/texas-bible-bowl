package net.markdrew.biblebowl.web.ui

import kotlinx.browser.document
import kotlinx.browser.window
import net.markdrew.biblebowl.generation.quiz.QuizSound
import net.markdrew.biblebowl.generation.quiz.bookShortcutKeys
import net.markdrew.biblebowl.generation.quiz.chapterEntryComplete
import net.markdrew.biblebowl.generation.quiz.lastChapterIn
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.onClick
import org.w3c.dom.Element
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.asList

/** How long a right answer's ✓ shows before moving on by itself. */
private const val CORRECT_FLASH_MS = 500

/** A question as [QuestionCard] shows it. */
class CardQuestion(
    /** The line above the prompt saying what's being asked. */
    val askLine: String,
    val prompt: String,
    /** The right answer, as shown after a wrong one. */
    val answer: String,
    val references: List<String>,
    /** Something to point out before moving on, right or wrong, such as the other places a wording occurs. */
    val note: String?,
)

/**
 * One question on the page, answered by touch or keyboard, with its feedback. A right answer chimes, flashes ✓ and
 * moves on by itself; a wrong one, or one with a note, waits for Continue.
 */
class QuestionCard(
    parent: Element,
    private val question: CardQuestion,
    private val keys: ScreenKeys,
    private val onAnswer: (correct: Boolean) -> Unit,
    private val onContinue: () -> Unit,
    private val onEscape: () -> Unit,
) {
    // The focus target while answering by letter: keys land in the question, and Tab moves on to
    // the choices rather than starting back at the top of the page.
    val stage: HTMLElement = parent.child("div") { tabIndex = -1; setAttribute("style", "outline: none;") }

    private var answered = false
    private var flash: Int? = null

    init {
        stage.child("div", "card section-card mb-3") {
            child("div", "card-body") {
                child("div", "text-muted small mb-1", question.askLine)
                child("p", "fs-5 mb-0", question.prompt)
            }
        }
    }

    /** Stops a right answer's ✓ from moving on. */
    fun cancel() {
        flash?.let { window.clearTimeout(it) }
        flash = null
    }

    private fun moveOn() {
        cancel()
        onContinue()
    }

    private fun feedback(footer: HTMLElement, correct: Boolean) {
        QuizAudio.play(if (correct) QuizSound.CORRECT else QuizSound.WRONG)
        val refs = question.references.joinToString("; ")
        // With a note, the quiz waits for Continue even after a right answer, so it's seen before the next question.
        if (correct && question.note != null) {
            footer.child("p", "tbb-correct-flash fw-semibold text-success fs-5 mb-1", "✓ Correct")
        } else if (correct) {
            footer.child("p", "tbb-correct-flash fw-semibold text-success fs-5 mb-1", "✓ Correct") {
                if (refs.isNotEmpty()) child("span", "small text-muted fw-normal ms-2", refs)
            }
            flash = window.setTimeout({ flash = null; onContinue() }, CORRECT_FLASH_MS)
            keys.handler = { e ->
                when (e.key) {
                    "Enter" -> { moveOn(); true }
                    "Escape" -> { onEscape(); true }
                    else -> false
                }
            }
            return
        }
        if (!correct) footer.child("p", "mb-2") {
            child("span", "text-muted", "Answer: ")
            child("span", "fw-semibold", question.answer) { setAttribute("style", "color:var(--tbb-navy);") }
            if (refs.isNotEmpty()) child("span", "small text-muted ms-2", refs)
        }
        question.note?.let { footer.child("p", "small mb-2", it) { setAttribute("role", "status") } }
        val continueButton = footer.child("button", "btn btn-primary w-100", "Continue") {
            setAttribute("type", "button")
            onClick { moveOn() }
            kbd("Enter")
        }
        continueButton.focus()
        keys.handler = { e ->
            when (e.key) {
                "Enter" -> { moveOn(); true }
                "Escape" -> { onEscape(); true }
                else -> false
            }
        }
    }

    /** Offers [choices], by touch, letter or number. */
    fun showChoices(choices: List<String>, correctIndex: Int) {
        val choicesDiv = stage.child("div", "d-grid gap-2 mb-3")
        val footer = stage.child("div")
        fun pick(i: Int) {
            if (answered) return
            answered = true
            val correct = i == correctIndex
            onAnswer(correct)
            // Instant feedback: green on the correct choice, red on a wrong pick.
            choicesDiv.querySelectorAll("button").asList().forEachIndexed { j, node ->
                val b = node as HTMLButtonElement
                b.className = when {
                    j == correctIndex -> "btn btn-success text-start"
                    j == i -> "btn btn-danger text-start"
                    else -> "btn btn-outline-secondary text-start"
                }
                // Inert but not `disabled`, which would fade the green/red to Bootstrap's 65%.
                b.setAttribute("aria-disabled", "true")
                b.tabIndex = -1
                b.style.setProperty("pointer-events", "none")
            }
            stage.focus()
            feedback(footer, correct)
        }
        choices.forEachIndexed { i, choice ->
            choicesDiv.child("button", "btn btn-outline-primary text-start") {
                setAttribute("type", "button")
                kbd("${'A' + i}", always = true, classes = "me-2")
                appendChild(document.createTextNode(choice))
                onClick { pick(i) }
            }
        }
        stage.focus()
        keys.handler = { e ->
            val key = e.key.uppercase()
            val index = when {
                key.length != 1 -> -1
                key[0] in 'A'..'Z' -> key[0] - 'A'
                key[0] in '1'..'9' -> key[0] - '1'
                else -> -1
            }
            when {
                index in choices.indices -> { pick(index); true }
                e.key == "Escape" -> { onEscape(); true }
                else -> false
            }
        }
    }

    /**
     * Type-the-chapter: pick one of [books] (by letter or tap, when there are several) and type the number;
     * [accepts] judges it. It checks itself the moment the digits can only mean one chapter ("3" in a 28-chapter
     * book), so most answers take one or two keystrokes and no Enter.
     */
    fun showChapterEntry(books: List<Book>, accepts: (Book, chapter: Int) -> Boolean) {
        val set = Session.studySet
        val shortcuts = bookShortcutKeys(books)
        var book: Book? = books.singleOrNull()
        val bookRow = if (books.size > 1) {
            stage.child("p", "fw-semibold mb-1", "Book")
            stage.child("div", "d-flex flex-wrap gap-1 mb-2")
        } else null

        val answerRow = stage.child("div", "d-flex gap-2 align-items-stretch mb-3")
        answerRow.child("label", "visually-hidden", "Chapter") { setAttribute("for", "tbb-quiz-chapter") }
        val input = answerRow.child("input", "form-control form-control-lg") {
            id = "tbb-quiz-chapter"
            setAttribute("type", "text")
            setAttribute("placeholder", "Chapter")
            setAttribute("inputmode", "numeric")
            setAttribute("autocomplete", "off")
            setAttribute("enterkeyhint", "done")
        } as HTMLInputElement
        val checkButton = answerRow.child("button", "btn btn-primary text-nowrap", "Check") {
            setAttribute("type", "button")
            kbd("Enter")
        } as HTMLButtonElement
        val footer = stage.child("div")

        fun submit() {
            if (answered) return
            val chapter = input.value.toIntOrNull() ?: return input.focus()
            val picked = book
            if (picked == null) {
                footer.clear()
                footer.child("p", "small text-danger mb-2", "Pick the book first.")
                return
            }
            answered = true
            val correct = accepts(picked, chapter)
            onAnswer(correct)
            input.disabled = true
            checkButton.disabled = true
            bookRow?.querySelectorAll("button")?.asList()?.forEach { (it as HTMLButtonElement).disabled = true }
            input.classList.add(if (correct) "is-valid" else "is-invalid")
            footer.clear()
            stage.focus()
            feedback(footer, correct)
        }

        fun maybeSubmit() {
            val b = book ?: return
            if (chapterEntryComplete(input.value, set.lastChapterIn(b))) submit()
        }

        fun renderBooks() {
            val row = bookRow ?: return
            row.clear()
            books.forEach { b ->
                row.chip(b.briefName, book == b) {
                    book = b; renderBooks(); input.focus(); maybeSubmit()
                }
                (row.lastElementChild as HTMLElement).kbd("${shortcuts[b]}")
            }
            row.rovingGroup("quiz-book")
        }
        renderBooks()

        input.addEventListener("input", {
            // Digits only — the field is the chapter, and letters are book shortcuts.
            val digits = input.value.filter { it.isDigit() }.take(3)
            if (digits != input.value) input.value = digits
            maybeSubmit()
        })
        checkButton.onClick { submit() }
        input.focus()

        keys.handler = handler@{ e ->
            val key = e.key
            when {
                key == "Escape" -> { onEscape(); true }
                key == "Enter" -> { submit(); true }
                key.length == 1 && key[0].isLetter() -> {
                    val b = shortcuts.entries.firstOrNull { it.value == key[0].uppercaseChar() }?.key
                        ?: return@handler true // swallow stray letters so they never reach the field
                    if (bookRow != null) { book = b; renderBooks(); input.focus(); maybeSubmit() }
                    true
                }
                // Digits typed while focus sits elsewhere (a book chip) still go to the field.
                key.length == 1 && key[0].isDigit() && e.target != input -> {
                    input.value = (input.value + key).take(3); input.focus(); maybeSubmit(); true
                }
                else -> false
            }
        }
    }
}

/** Turns the answer cues on or off, in place — a re-render would cost an answered question its feedback. */
fun Element.soundToggle() {
    child("button", "btn btn-sm btn-outline-secondary") {
        setAttribute("type", "button")
        setAttribute("aria-label", "Answer sounds")
        fun show() {
            setAttribute("aria-pressed", "${QuizAudio.enabled}")
            setAttribute("title", if (QuizAudio.enabled) "Sounds on" else "Sounds off")
            clear()
            child("i", if (QuizAudio.enabled) "bi bi-volume-up-fill" else "bi bi-volume-mute-fill") {
                setAttribute("aria-hidden", "true")
            }
        }
        show()
        onClick { QuizAudio.enabled = !QuizAudio.enabled; show() }
    }
}

/** The thin bar above a question showing how far along [done] of [total] is. */
fun Element.runProgress(done: Int, total: Int) {
    child("div", "progress mb-2") {
        setAttribute("style", "height: 6px;")
        child("div", "progress-bar") {
            setAttribute("style", "width: ${if (total == 0) 0 else done * 100 / total}%; background-color:var(--tbb-navy);")
        }
    }
}
