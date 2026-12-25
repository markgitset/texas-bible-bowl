package net.markdrew.biblebowl.web.screens

import kotlinx.browser.document
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.ScopeSelection
import net.markdrew.biblebowl.api.StudyScopeParams
import net.markdrew.biblebowl.api.resolveWithin
import net.markdrew.biblebowl.api.scopeQueryParams
import net.markdrew.biblebowl.generation.quiz.BankQuestion
import net.markdrew.biblebowl.generation.quiz.HeadingQuizMode
import net.markdrew.biblebowl.generation.quiz.PlaceQuestion
import net.markdrew.biblebowl.generation.quiz.QuizEngine
import net.markdrew.biblebowl.generation.quiz.QuizItem
import net.markdrew.biblebowl.generation.quiz.QuizKind
import net.markdrew.biblebowl.generation.quiz.QuizLength
import net.markdrew.biblebowl.generation.quiz.VerseQuizMode
import net.markdrew.biblebowl.generation.quiz.headingQuestions
import net.markdrew.biblebowl.generation.quiz.verseQuestions
import net.markdrew.biblebowl.model.Round
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.friendlyError
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.spinner
import net.markdrew.biblebowl.web.ui.CardQuestion
import net.markdrew.biblebowl.web.ui.QuestionCard
import net.markdrew.biblebowl.web.ui.ScreenKeys
import net.markdrew.biblebowl.web.ui.chapterChips
import net.markdrew.biblebowl.web.ui.chipRow
import net.markdrew.biblebowl.web.ui.kbd
import net.markdrew.biblebowl.web.ui.runProgress
import net.markdrew.biblebowl.web.ui.soundToggle
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement

/** One quiz kind's own choices and run — kept apart so drilling one never disturbs another. */
private class KindState {
    var round: Round? = null
    var headingMode = HeadingQuizMode.CHOICE
    var verseMode = VerseQuizMode.HEADING_CHOICE
    var length = QuizLength.TWENTY
    var engine: QuizEngine? = null
    var engineTyped = false
    /** The finished quiz whose missed questions are on show (so a new results screen starts hidden). */
    var missedShownFor: QuizEngine? = null
}

/**
 * Quiz mode: setup → stepper → results (with a retry of the misses), one page per [QuizKind] at
 * `#quiz/<section slug>`. All quiz logic lives in QuizEngine, and a question's controls and feedback in
 * [QuestionCard]. Built to be driven from the keyboard end to end, with shortcuts the screen advertises
 * with keycaps that touch devices hide.
 */
object QuizScreen {

    // Each kind's filters and any in-flight quiz are sticky for the session; the chapter span is
    // shared, so "I'm studying 1–5" carries from one quiz to the next.
    private val states = QuizKind.entries.associateWith { KindState() }
    private var kind = QuizKind.GENERAL
    private val state: KindState get() = states.getValue(kind)
    private var selection = ScopeSelection()
    private var error: String? = null

    private val keys = ScreenKeys()
    private var card: QuestionCard? = null

    private lateinit var root: HTMLElement

    fun render(container: HTMLElement, kind: QuizKind, params: Map<String, String> = emptyMap()) {
        if (this.kind != kind) error = null
        this.kind = kind
        // A scoped deep link (#quiz/verses?book=ACT&fromChapter=3&chapter=7) seeds the chapter span.
        // A single-book set's links omit the book, so it's filled back in for the chips to light.
        if (params.isNotEmpty()) {
            selection = ScopeSelection(
                book = params[StudyScopeParams.BOOK]?.let { bookByCode(it) }
                    ?: Session.studySet.books.singleOrNull(),
                chapter = params[StudyScopeParams.CHAPTER]?.toIntOrNull(),
                fromChapter = params[StudyScopeParams.FROM_CHAPTER]?.toIntOrNull(),
            )
        }
        root = container
        keys.listenOn(container)
        rerender()
    }

    private fun rerender() {
        // A pick re-renders the screen; put focus back on the chip that had it.
        val focusKey = (document.activeElement as? HTMLElement)?.getAttribute("data-kbd-id")
        root.clear()
        keys.handler = { false }
        val quiz = state.engine
        when {
            quiz == null -> {
                renderSetup()
                focusKey?.let { (root.querySelector("[data-kbd-id='$it']") as? HTMLElement)?.focus() }
            }
            quiz.isFinished -> renderResults(quiz)
            else -> renderStepper(quiz)
        }
    }

    private fun endQuiz() {
        card?.cancel()
        state.engine = null
        rerender()
    }

    private fun syncParams() {
        Shell.replaceParams(scopeQueryParams(Session.studySet, selection))
    }

    // --- setup ---

    private fun renderSetup() {
        val state = state
        root.child("h1", "page-title", "${kind.title} quiz")

        when (kind) {
            QuizKind.GENERAL -> {
                root.child("p", "fw-semibold mb-1", "Round")
                root.chipRow(
                    listOf<Pair<String, Round?>>("All" to null) +
                        Round.crowdSourcedRounds.map { it.displayName to it },
                    state.round,
                    keyGroup = "round",
                ) { state.round = it; rerender() }
            }
            QuizKind.HEADINGS -> {
                root.child("p", "fw-semibold mb-1", "Mode")
                root.chipRow(HeadingQuizMode.entries.map { it.label to it }, state.headingMode, keyGroup = "mode") {
                    state.headingMode = it; rerender()
                }
            }
            QuizKind.VERSES -> {
                root.child("p", "fw-semibold mb-1", "Mode")
                root.chipRow(VerseQuizMode.entries.map { it.label to it }, state.verseMode, keyGroup = "mode") {
                    state.verseMode = it; rerender()
                }
            }
        }

        root.child("p", "fw-semibold mb-1", "Chapters")
        root.chapterChips(selection, range = true, keyGroup = "scope") {
            selection = it
            syncParams()
            rerender()
        }

        root.child("p", "fw-semibold mb-1", "Questions")
        root.chipRow(kind.lengths.map { it.label to it }, state.length, keyGroup = "length") {
            state.length = it; rerender()
        }

        val startButton = root.child("button", "btn btn-primary w-100 mt-2", "Start quiz") {
            setAttribute("type", "button")
            onClick { start() }
            kbd("Enter")
        }
        error?.let { root.errorLine(it) }
        root.child(
            "p", "tbb-kbd-hint form-text mt-2",
            "Keyboard: Tab between groups, ← → within one, Space picks, Enter starts. " +
                "In the quiz: A–E answer, Enter continues, Esc ends.",
        )
        startButton.focus()

        keys.handler = { e ->
            // Enter starts from anywhere on the setup — on a chip too (Space is what picks one).
            if (e.key == "Enter") { start(); true } else false
        }
    }

    private fun start() {
        root.clear()
        root.spinner()
        keys.handler = { false }
        error = null
        val kind = kind
        val state = state
        Shell.scope.launch {
            try {
                // Every kind asks for exactly the span the chips light, ends spelled out explicitly.
                val scope = selection.resolveWithin(Session.studySet)
                val book = scope.book?.name
                val from = scope.chapters?.start?.chapter
                val through = scope.chapters?.endInclusive?.chapter
                val multiBook = !Session.studySet.isSingleBook
                val pool = when (kind) {
                    QuizKind.GENERAL ->
                        Session.api.questions(book = book, fromChapter = from, chapter = through)
                            .filter { state.round == null || it.roundType == state.round }
                            .map(::BankQuestion)
                    // The whole set's headings, so a title that recurs outside the span is still known.
                    QuizKind.HEADINGS -> headingQuestions(
                        Session.api.headings(),
                        inScope = scope::covers,
                        multiBook = multiBook,
                        mode = state.headingMode,
                    )
                    QuizKind.VERSES -> coroutineScope {
                        val verses = async {
                            Session.api.verses(state.length.count, book = book, fromChapter = from, throughChapter = through)
                        }
                        val headings = async { Session.api.headings() }
                        verseQuestions(verses.await(), headings.await(), scope::covers, multiBook, state.verseMode)
                    }
                }
                val e = QuizEngine(
                    pool,
                    limit = state.length.count,
                    noneOfTheAbove = (kind == QuizKind.HEADINGS && state.headingMode == HeadingQuizMode.CHOICE_NOTA) ||
                        (kind == QuizKind.VERSES && state.verseMode == VerseQuizMode.HEADING_CHOICE_NOTA),
                )
                if (e.isEmpty) {
                    error = when (kind) {
                        QuizKind.GENERAL -> "No approved questions match — loosen the filters or contribute some!"
                        QuizKind.HEADINGS -> "Chapter headings aren't available right now — please try again later."
                        QuizKind.VERSES -> "Verses aren't available right now — please try again later."
                    }
                } else {
                    state.engine = e
                    state.engineTyped = (kind == QuizKind.HEADINGS && state.headingMode == HeadingQuizMode.TYPED) ||
                        (kind == QuizKind.VERSES && state.verseMode == VerseQuizMode.TYPED)
                }
            } catch (t: Throwable) {
                error = friendlyError(t)
            }
            // Still on this quiz? (A slow fetch can land after the user has moved to another.)
            if (this@QuizScreen.kind == kind) rerender()
        }
    }

    // --- stepper ---

    private fun renderStepper(quiz: QuizEngine) {
        // Left mid-feedback (navigated away before Continue): that item is done — move on rather
        // than offer it again.
        if (quiz.isCurrentAnswered) {
            quiz.next()
            if (quiz.isFinished) return renderResults(quiz)
        }
        val item = quiz.current ?: return

        root.runProgress(quiz.position - 1, quiz.total)
        root.child("div", "d-flex justify-content-between align-items-center mb-3") {
            child("span", "fw-semibold small", "${quiz.position} of ${quiz.total}")
            child("span", "fw-semibold small tbb-gold", "Score: ${quiz.scoreSoFar}")
            child("div", "d-flex gap-2") {
                soundToggle()
                // The quiz is sticky across navigation, so this is the way out short of finishing —
                // back to setup with the filters kept, to pick other chapters or another mode.
                child("button", "btn btn-sm btn-outline-secondary", "End quiz") {
                    setAttribute("type", "button")
                    onClick { endQuiz() }
                    kbd("Esc")
                }
            }
        }

        val place = item.question as? PlaceQuestion
        val position = quiz.position
        val card = QuestionCard(
            root,
            CardQuestion(
                askLine = kind.askLine(item),
                prompt = item.question.prompt,
                answer = if (item.noneIsCorrect) "${QuizEngine.NONE_OF_THE_ABOVE} — ${item.question.answer}" else item.question.answer,
                references = item.question.references,
                note = place?.repeatNote,
            ),
            keys,
            onAnswer = { quiz.answerSelf(it) },
            onContinue = { advance(quiz, position) },
            onEscape = { endQuiz() },
        )
        this.card = card
        when {
            item.isMultipleChoice -> card.showChoices(item.choices, item.correctIndex)
            state.engineTyped -> {
                val multiBook = !Session.studySet.isSingleBook
                // Only the books this quiz draws from; with just one there's nothing to pick.
                val books = quiz.items
                    .flatMap { (it.question as? PlaceQuestion)?.books.orEmpty() }
                    .distinct().sortedBy { it.ordinal }
                    .ifEmpty { Session.studySet.books }
                card.showChapterEntry(books) { book, chapter -> (item.question as PlaceQuestion).accepts(book, chapter, multiBook) }
            }
            else -> selfGraded(quiz, item, card.stage)
        }
    }

    /** Moves on from the question at [position], unless something else already has (a ✓ still showing when they left). */
    private fun advance(quiz: QuizEngine, position: Int) {
        if (state.engine !== quiz || quiz.position != position) return
        quiz.next()
        if (document.body?.contains(root) == true) rerender()
    }

    /** Short-answer bank items: reveal, then grade yourself. */
    private fun selfGraded(quiz: QuizEngine, item: QuizItem, stage: HTMLElement) {
        val slot = stage.child("div")
        fun grade(gotIt: Boolean) {
            val position = quiz.position
            quiz.answerSelf(gotIt); advance(quiz, position)
        }
        fun reveal() {
            slot.clear()
            slot.child("div", "card section-card mb-3") {
                child("div", "card-body") {
                    child("p", "fw-semibold fs-5 mb-1", item.question.answer) {
                        setAttribute("style", "color:var(--tbb-navy);")
                    }
                    if (item.question.references.isNotEmpty()) {
                        child("p", "small mb-0", item.question.references.joinToString("; "))
                    }
                }
            }
            slot.child("div", "d-flex gap-2") {
                child("button", "btn btn-primary flex-fill", "I got it") {
                    setAttribute("type", "button")
                    onClick { grade(true) }
                    kbd("Y")
                }
                child("button", "btn btn-outline-primary flex-fill", "I missed it") {
                    setAttribute("type", "button")
                    onClick { grade(false) }
                    kbd("N")
                }
            }
            stage.focus()
            keys.handler = { e ->
                when (e.key.lowercase()) {
                    "y", "1" -> { grade(true); true }
                    "n", "2" -> { grade(false); true }
                    "escape" -> { endQuiz(); true }
                    else -> false
                }
            }
        }
        slot.child("button", "btn btn-primary w-100", "Reveal answer") {
            setAttribute("type", "button")
            onClick { reveal() }
            kbd("Enter")
        }
        stage.focus()
        keys.handler = { e ->
            when (e.key) {
                "Enter" -> { reveal(); true }
                "Escape" -> { endQuiz(); true }
                else -> false
            }
        }
    }

    // --- results ---

    private fun renderResults(quiz: QuizEngine) {
        val result = quiz.result()
        root.child("div", "text-center") {
            child("h2", "mt-3", "Quiz complete!")
            child("div", "display-4 fw-bold", "${result.score} / ${result.total}") {
                setAttribute("style", "color:var(--tbb-navy);")
            }
        }
        val missed = result.missed
        val state = state
        val showMissed = state.missedShownFor === quiz && missed.isNotEmpty()
        fun retry() { state.engine = quiz.retryMissed(); rerender() }
        fun newQuiz() { state.engine = null; rerender() }
        fun toggleMissed() {
            state.missedShownFor = if (showMissed) null else quiz
            rerender()
            (root.querySelector("[data-tbb-review]") as? HTMLElement)?.focus()
        }

        val buttons = root.child("div", "d-grid gap-2 mt-3")
        val retryButton = if (missed.isEmpty()) null else {
            buttons.child("button", "btn btn-primary", "Retry the ${missed.size} missed") {
                setAttribute("type", "button")
                onClick { retry() }
                kbd("R")
            }
        }
        if (missed.isNotEmpty()) {
            buttons.child("button", "btn btn-outline-primary", if (showMissed) "Hide missed" else "Review missed") {
                setAttribute("type", "button")
                setAttribute("data-tbb-review", "")
                setAttribute("aria-expanded", "$showMissed")
                onClick { toggleMissed() }
                kbd("V")
            }
        }
        val newButton = buttons.child(
            "button", if (retryButton == null) "btn btn-primary" else "btn btn-outline-primary", "New quiz",
        ) {
            setAttribute("type", "button")
            onClick { newQuiz() }
            kbd("N")
        }
        (retryButton ?: newButton).focus()

        if (showMissed) {
            root.child("p", "fw-semibold mt-4 mb-2", "Missed questions")
            missed.forEach { item ->
                root.child("div", "card section-card mb-2") {
                    child("div", "card-body py-2") {
                        child("p", "mb-1", item.question.prompt)
                        child("p", "fw-semibold mb-0", item.question.answer) {
                            setAttribute("style", "color:var(--tbb-navy);")
                        }
                        if (item.question.references.isNotEmpty()) {
                            child("p", "small text-muted mb-0", item.question.references.joinToString("; "))
                        }
                        (item.question as? PlaceQuestion)?.repeatNote?.let { child("p", "small text-muted mb-0", it) }
                    }
                }
            }
        }

        keys.handler = { e ->
            when (e.key.lowercase()) {
                // A focused button (Review missed, New quiz) answers Enter itself.
                "enter" -> if (document.activeElement is HTMLButtonElement) false else {
                    if (missed.isNotEmpty()) retry() else newQuiz(); true
                }
                "r" -> if (missed.isNotEmpty()) { retry(); true } else false
                "v" -> if (missed.isNotEmpty()) { toggleMissed(); true } else false
                "n" -> { newQuiz(); true }
                else -> false
            }
        }
    }
}
