package net.markdrew.biblebowl.web.screens

import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.PracticeSessionDto
import net.markdrew.biblebowl.client.AnswerSender
import net.markdrew.biblebowl.client.meansPracticeIsOver
import net.markdrew.biblebowl.client.withUnsent
import net.markdrew.biblebowl.generation.review.ReviewRun
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.spinner
import net.markdrew.biblebowl.web.waitForConnection
import net.markdrew.biblebowl.web.ui.CardQuestion
import net.markdrew.biblebowl.web.ui.QuestionCard
import net.markdrew.biblebowl.web.ui.ScreenKeys
import net.markdrew.biblebowl.web.ui.runProgress
import net.markdrew.biblebowl.web.ui.soundToggle
import org.w3c.dom.HTMLElement
import kotlin.js.Date

/** The daily review, and practice on one chapter. */
object ReviewScreen {

    private val keys = ScreenKeys()

    /** Today's review, or practice on [chapter] when there is one. */
    fun render(container: HTMLElement, chapter: ChapterRef?) {
        val person = PracticeDevice.person ?: return Shell.navigate(Routes.PRACTICE)
        container.clear()
        // The keys belong to this drawing of the page, so that they stop when another page replaces it.
        val root = container.child("div")
        keys.handler = { false }
        keys.listenOn(root)
        start(root, person, chapter)
    }

    private fun start(root: HTMLElement, person: PracticePersonDto, chapter: ChapterRef?) {
        root.clear()
        root.spinner()
        Shell.scope.launch {
            try {
                val session =
                    if (chapter == null) Session.api.startDaily(person.id)
                    else Session.api.startChapterPractice(person.id, chapter.toDto())
                if (root.isShowing) Sitting(root, person, chapter, session).begin()
            } catch (e: Throwable) {
                if (root.isShowing) practiceProblem(root, e) { start(root, person, chapter) }
            }
        }
    }

    /** One review from its first question to its finish page. */
    private class Sitting(
        private val root: HTMLElement,
        private val person: PracticePersonDto,
        private val chapter: ChapterRef?,
        private val session: PracticeSessionDto,
    ) {
        private val signedInAs = PracticeDevice.signIn
        private val unsent = PracticeDevice.unsentAnswers.of(session.id) // from a visit that lost its connection
        private val run = ReviewRun(session.questions.size, session.answers.withUnsent(unsent))
        private val sender = AnswerSender(
            Shell.scope,
            send = { PracticeDevice.sendAnswer(signedInAs, person.id, session.id, it) },
            pause = { waitForConnection(it) },
            onChange = { answersChanged() },
        )
        private var card: QuestionCard? = null
        private var saving: HTMLElement? = null
        private var finishing = false

        fun begin() {
            unsent.forEach(sender::add)
            draw()
        }

        /** Shows the next question, or the finish page after the last. */
        fun draw() {
            if (!root.isShowing) return // they left while a right answer's ✓ was showing
            sender.failure?.let { return refused(it) }
            root.clear()
            val position = run.current ?: return finish()
            val question = session.questions[position.index]

            root.runProgress(run.answered, run.total)
            root.child("div", "d-flex justify-content-between align-items-center mb-3") {
                child(
                    "span", "text-muted small",
                    if (position.attempt == 0) "Question ${run.answered + 1} of ${run.total}" else "One you missed",
                )
                child("div", "d-flex align-items-center gap-2") {
                    saving = child("span", "text-muted small")
                    soundToggle()
                    child("a", "btn btn-sm btn-outline-secondary", "Stop") { setAttribute("href", "#${Routes.PRACTICE}") }
                }
            }
            showSaving()

            val shownAt = Date.now()
            val card = QuestionCard(
                root,
                CardQuestion(question.askLine(), question.prompt, question.answer, question.references, question.note),
                keys,
                onAnswer = { correct ->
                    val answered = run.answer(correct)
                    val elapsedMs = (Date.now() - shownAt).toLong()
                    sender.add(PracticeAnswerRequest(answered.index, answered.attempt, correct, elapsedMs))
                },
                onContinue = { draw() },
                onEscape = { Shell.navigate(Routes.PRACTICE) },
            )
            this.card = card
            val right = question.correctChoice
            if (right != null) {
                card.showChoices(question.choices, right)
            } else {
                card.showChapterEntry(Session.studySet.books) { book, number ->
                    question.acceptedChapters.any { it.bookCode == book.name && it.chapter == number }
                }
            }
        }

        private fun PracticeQuestionDto.askLine(): String = when (kind) {
            PracticeKind.HEADING -> "Which chapter is this heading in?"
            PracticeKind.WHAT_HAPPENS -> "Which heading is this under?"
            PracticeKind.DETAIL, PracticeKind.FILL_BLANK -> kind.label
        }

        private fun answersChanged() {
            val failure = sender.failure
            val over = failure?.meansPracticeIsOver() == true
            PracticeDevice.unsentAnswers.keep(person.id, session.id, if (over) emptyList() else sender.waitingAnswers)
            if (!root.isShowing) return
            when {
                failure != null -> refused(failure)
                finishing -> finish()
                else -> showSaving()
            }
        }

        private fun showSaving() {
            saving?.textContent = when {
                sender.isOffline -> "No connection"
                sender.isSaving -> "Saving…"
                else -> ""
            }
        }

        /** The server won't take any more of these answers, so there is no use going on with them. */
        private fun refused(e: Throwable) {
            card?.cancel() // or a right answer's ✓ would replace the message with another question
            keys.handler = { false }
            practiceProblem(root, e) { start(root, person, chapter) }
        }

        private fun finish() {
            sender.failure?.let { return refused(it) }
            finishing = true
            keys.handler = { false }
            root.clear()
            if (sender.isSaving) {
                val message =
                    if (sender.isOffline) "No connection. Your last answers are kept on this device. They'll be saved when you're back online and open Practice."
                    else "Saving your last answers…"
                root.child("p", "text-muted text-center py-5", message) { setAttribute("role", "status") }
                return
            }
            val streak = sender.latest?.streak
            if (streak != null || chapter != null) return drawFinish(streak)
            // Finished before this page was opened, or there was nothing to ask.
            root.spinner()
            Shell.scope.launch {
                try {
                    val home = Session.api.practiceHome(person.id)
                    if (root.isShowing) drawFinish(home.streak)
                } catch (e: Throwable) {
                    if (root.isShowing) practiceProblem(root, e) { finish() }
                }
            }
        }

        private fun drawFinish(streak: Int?) {
            root.clear()
            root.child("div", "card section-card") {
                child("div", "card-body text-center py-4") {
                    when {
                        run.total > 0 -> {
                            child("h1", "page-title", if (chapter == null) "Done for today" else "${chapter.label()} practiced")
                            child("p", "fs-4 mb-2", "${run.firstTryRight} of ${run.total} right the first time")
                        }
                        chapter == null -> {
                            child("h1", "page-title", "All caught up")
                            child("p", "mb-2", "Nothing to review today. It still counts as a day of practice.")
                        }
                        else -> {
                            child("h1", "page-title", chapter.label())
                            child("p", "mb-2", "There's nothing to ask about this chapter yet.")
                        }
                    }
                    if (streak != null && streak > 0) child("p", "tbb-gold fw-semibold mb-3", "Streak: ${days(streak)}")
                    child("div", "d-grid gap-2 d-sm-flex justify-content-center") {
                        child("a", "btn btn-primary", "Back to practice") { setAttribute("href", "#${Routes.PRACTICE}") }
                        if (chapter != null && run.total > 0) {
                            child("button", "btn btn-outline-primary", "Practice it again") {
                                setAttribute("type", "button")
                                onClick { start(root, person, chapter) }
                            }
                        }
                        child("a", "btn btn-outline-primary", "Progress") { setAttribute("href", "#${Routes.PRACTICE_PROGRESS}") }
                    }
                }
            }
            (root.querySelector("a.btn-primary") as? HTMLElement)?.focus()
        }
    }
}
