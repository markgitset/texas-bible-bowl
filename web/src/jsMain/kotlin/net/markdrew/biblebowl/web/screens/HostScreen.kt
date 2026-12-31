package net.markdrew.biblebowl.web.screens

import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import net.markdrew.biblebowl.api.GAME_SECONDS
import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameScope
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostHomeDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.MAX_GAME_QUESTIONS
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.RACE_TO_WIN
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.client.GameSetup
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.friendlyError
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.ui.chipRow
import net.markdrew.biblebowl.web.ui.keepingFocus
import net.markdrew.biblebowl.web.ui.optionSwitch
import net.markdrew.biblebowl.web.ui.wakingSpinner
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLSelectElement

private val SCOPES = listOf("This week" to GameScope.WEEK, "Cumulative" to GameScope.CUMULATIVE, "Entire study set" to GameScope.ALL)

private const val ABOUT_SPEED =
    "A right answer earns 1,000 points. A quick one earns up to 200 more, shrinking to 0 as time runs out. A wrong answer earns nothing."

private const val ABOUT_HEAD_STARTS =
    "Players who usually miss more begin with extra points, up to 200 a question, to make up about half the difference. " +
        "It comes from their past games, or their division if they're new. Guests get none unless you tap their name in the lobby."

private const val ABOUT_RACE =
    "Everyone goes at their own pace, through the same questions in the same order. A missed one comes back later. The first to get enough right in a row wins, and " +
        "then everyone else has one more minute. A miss sends a player back to the start."

private const val ABOUT_RACE_HEAD_STARTS =
    "Players who usually miss more begin with a few already right, and a miss takes them back to there instead of to 0. " +
        "It comes from their past games, or their division if they're new. Guests get none unless you tap their name in the lobby."

/** Goes to the sign-in form if that is why a host's request failed. True when it did. */
internal fun wentToSignIn(e: Throwable): Boolean {
    if ((e as? ApiException)?.status != 401) return false
    Session.signOut(redraw = false)
    Shell.redraw()
    return true
}

/** Where a live game starts: what it asks about, a look over the questions, and the way back to one already open. */
object HostScreen {

    fun render(container: HTMLElement) {
        container.child("h1", "page-title", "Host a live game")
        val body = container.child("div")
        load(body)
        container.child("p", "small text-muted mt-4") {
            append("Music in the game: “Carefree” and “Local Forecast – Elevator” by Kevin MacLeod (")
            child("a", text = "incompetech.com") { setAttribute("href", "https://incompetech.com") }
            append("), adapted under ")
            child("a", text = "CC BY 4.0") { setAttribute("href", "https://creativecommons.org/licenses/by/4.0/") }
            append(".")
        }
    }

    private fun load(body: HTMLElement) {
        body.clear()
        body.wakingSpinner()
        Shell.launchForPage {
            try {
                val home = Session.api.hostHome()
                val open = home.openCode?.let { Session.api.hostLook(it) }
                body.clear()
                if (open != null && (open.phase != GamePhase.SETUP || !Session.liveGamesOpen)) openGame(body, open) else Setup(body, home, open).draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (wentToSignIn(e)) return@launchForPage
                body.clear()
                if ((e as? ApiException)?.errorCode == "feature_disabled") {
                    body.child("p", "text-muted", "Live games aren't open yet.")
                    return@launchForPage
                }
                body.errorLine(e)
                body.button("Try again", "btn-outline-primary btn-sm") { load(body) }
            }
        }
    }

    private fun openGame(body: HTMLElement, view: HostViewDto) {
        body.child("div", "card section-card") {
            child("div", "card-body") {
                child("h2", "h4 card-title mt-0", "Game ${view.code} is still open")
                val playing = if (view.players.size == 1) "1 player is" else "${view.players.size} players are"
                val canResume = view.phase != GamePhase.SETUP
                child("p", text = "$playing in it. " + if (canResume) "You can go on with it from this computer, or end it." else "Live games are off now, so it can only be ended.")
                child("div", "d-flex flex-wrap gap-2") {
                    if (canResume) child("a", "btn btn-primary", "Resume") { setAttribute("href", "#${Routes.HOST_GAME}") }
                    button("End it", "btn-outline-danger") { end(this@child, view.code) { load(body) } }
                }
            }
        }
    }

    private fun end(row: HTMLElement, code: String, after: () -> Unit) {
        if (!window.confirm("End this game? Everyone's names and scores will be erased.")) return
        Shell.launchForPage {
            try {
                Session.api.closeGame(code)
                after()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if ((e as? ApiException)?.errorCode == "game_over") after() else if (!wentToSignIn(e)) row.errorLine(e)
            }
        }
    }

    /** The settings, and the questions chosen by them once the host has asked to see them. */
    private class Setup(private val body: HTMLElement, home: HostHomeDto, private var game: HostViewDto?) {
        private val setup = GameSetup(home.chapters)
        private var settings: GameSettingsDto = (game?.settings?.mode ?: home.lastMode).let { mode ->
            setup.startingFrom(game?.settings ?: if (mode == GameMode.RACE) home.race else home.settings, mode)
        }

        /** The other kind of game's settings, for when the host changes to it. */
        private var others: GameSettingsDto =
            if (isRace) setup.startingFrom(home.settings, GameMode.QUESTIONS) else setup.startingFrom(home.race, GameMode.RACE)
        private val isRace: Boolean get() = settings.mode == GameMode.RACE

        /** Settings that the host has been told have too few questions, and may start anyway. */
        private var knownShort: GameSettingsDto? = null
        private var showsAnswers = false
        /** The settings of a race that the server found too few questions for. */
        private var tooFew: GameSettingsDto? = null
        private var isPreviewed = false
        private var isBusy = false

        /** The game, if it has questions chosen by the settings as they are now. A new game after another has none yet. */
        private val prepared: HostViewDto? get() = game?.takeIf { it.settings == settings && it.total > 0 }

        /** Everything after the settings, which changes with them. */
        private lateinit var foot: HTMLElement

        fun draw(problem: String? = null) = body.keepingFocus {
            val scroll = window.scrollY
            body.clear()
            game?.players?.size?.takeIf { it > 0 }?.let {
                body.child("p", "alert alert-info", if (it == 1) "1 player is waiting for the next game." else "$it players are waiting for the next game.")
            }
            body.child("div", "card section-card mb-3") {
                child("div", "card-body") {
                    child("h2", "h5 card-title mt-0", "Kind of game")
                    chipRow(listOf("Question by question" to GameMode.QUESTIONS, "Race" to GameMode.RACE), settings.mode, keyGroup = "mode", name = "Kind of game") {
                        if (it != settings.mode) changeKind()
                    }
                    if (isRace) child("p", "small text-muted mb-0", ABOUT_RACE)
                    child("h2", "h5 mt-4", "This week's reading")
                    readingPicker("week", settings.reading) {
                        settings = setup.withReading(settings, it)
                    }
                    child("h2", "h5 mt-4", "Ask about")
                    settings.kinds.forEachIndexed { index, kind -> kindLine(index, kind) }
                }
            }
            body.child("div", "card section-card mb-3") { child("div", "card-body") { if (isRace) howARaceRuns() else howItRuns() } }

            foot = body.child("div")
            drawFoot(problem)
            window.scrollTo(0.0, scroll)
        }

        /** This week's reading is the same whichever kind of game it is for. */
        private fun changeKind() {
            val before = settings
            settings = setup.withReading(others, before.reading)
            others = before
            draw()
        }

        private fun drawFoot(problem: String? = null) {
            foot.clear()
            val status = foot.child("div") { setAttribute("role", "status") }
            problem?.let { status.errorLine(it) }
            if (tooFew == settings && settings.kinds.any { it.kind == PracticeKind.WHAT_HAPPENS && !it.on }) {
                foot.button("Add “${PracticeKind.WHAT_HAPPENS.gameLabel}”", "btn-outline-primary mb-3", id = "add-events") {
                    settings = settings.copy(kinds = settings.kinds.map { if (it.kind == PracticeKind.WHAT_HAPPENS) it.copy(on = true) else it })
                    draw()
                }
            }
            shortfall()?.let { status.child("p", "fw-semibold", it) }
            foot.child("div", "d-flex flex-wrap gap-2 mb-4") {
                button("Preview questions", "btn-outline-primary", id = "preview") {
                    isPreviewed = true
                    act { prepare() }
                }
                button(if (shortfall() == null) "Start" else "Start with ${prepared?.total}", "btn-primary px-4", id = "start") { start() }
                if (game?.players.orEmpty().isNotEmpty()) {
                    button("End the game", "btn-link text-danger") { end(body, game!!.code) { load(body) } }
                }
            }
            if (isPreviewed) preview()
        }

        private fun shortfall(): String? {
            val total = prepared?.total ?: return null
            if (isRace || total >= settings.questions) return null
            return if (total == 1) "There is only 1 question about that." else "There are only $total questions about that."
        }

        private fun HTMLElement.kindLine(index: Int, line: GameKindDto) {
            child("div", "border-top py-3") {
                child("div", "form-check mb-0") {
                    val box = child("input", "form-check-input") as HTMLInputElement
                    box.type = "checkbox"
                    box.id = "kind-$index"
                    box.setAttribute("data-id", "kind-$index")
                    box.setAttribute("aria-describedby", "kind-$index-about")
                    box.checked = line.on
                    box.addEventListener("change", {
                        settings = settings.copy(kinds = settings.kinds.mapIndexed { i, old -> if (i == index) old.copy(on = box.checked) else old })
                        draw()
                    })
                    child("label", "form-check-label fw-semibold", line.kind.gameLabel) { setAttribute("for", box.id) }
                    child("div", "small text-muted", line.kind.gameAbout) { id = "kind-$index-about" }
                    if (line.on) {
                        child("div", "d-flex flex-wrap align-items-baseline column-gap-3 mt-2") {
                            chipRow(SCOPES, line.scope, keyGroup = "scope-$index", name = "What ${line.kind.gameLabel} asks about") {
                                settings = setup.withScope(settings, line.kind, it)
                                draw()
                            }
                            child("span", text = setup.label(line.reading))
                        }
                    }
                }
            }
        }

        /** From one verse to another. */
        private fun HTMLElement.readingPicker(id: String, reading: ReadingDto, onChange: (ReadingDto) -> Unit) {
            fun HTMLElement.pick(end: String, at: VerseDto, change: (VerseDto) -> ReadingDto) {
                child("div", "d-flex align-items-center gap-1") {
                    fun picked(verse: VerseDto) {
                        onChange(change(verse))
                        draw()
                    }
                    child("span", "me-1", if (end == "from") "From" else "to")
                    select("$id-$end-chapter", "Chapter it ${if (end == "from") "begins" else "ends"} in", setup.chapters.map { it.chapterLabel() }, setup.chapters.indexOf(setup.lastVerse(at))) {
                        // A new chapter begins at its beginning and ends at its end.
                        picked(setup.chapters[it].let { last -> if (end == "from") last.copy(verse = 1) else last })
                    }
                    append(":")
                    select("$id-$end-verse", "Verse it ${if (end == "from") "begins" else "ends"} at", (1..setup.lastVerse(at).verse).map { "$it" }, at.verse - 1) {
                        picked(at.copy(verse = it + 1))
                    }
                }
            }
            child("div", "d-flex flex-wrap align-items-center gap-2") {
                pick("from", reading.from) { setup.startingAt(reading, it) }
                pick("to", reading.to) { setup.endingAt(reading, it) }
            }
        }

        private fun VerseDto.chapterLabel() = "${bookByCode(bookCode)?.briefName ?: bookCode} $chapter"

        private fun HTMLElement.select(id: String, label: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
            val select = child("select", "form-select w-auto") {
                setAttribute("aria-label", label)
                setAttribute("data-id", id)
                options.forEach { child("option", text = it) }
            } as HTMLSelectElement
            select.selectedIndex = selected
            select.addEventListener("change", { onPick(select.selectedIndex) })
        }

        private fun HTMLElement.numberBox(id: String, label: String, range: IntRange, get: () -> Int, set: (Int) -> Unit) {
            child("div", "d-flex align-items-center gap-2 mb-3") {
                child("label", text = label) { setAttribute("for", id) }
                val input = child("input", "form-control") as HTMLInputElement
                input.id = id
                input.type = "number"
                input.min = "${range.first}"
                input.max = "${range.last}"
                input.style.width = "5.5rem"
                input.value = "${get()}"
                input.addEventListener("input", {
                    // "1" is on the way to "12", so it isn't yet a number out of range.
                    val typed = input.value.toIntOrNull()?.coerceAtMost(range.last)?.takeIf { it in range }
                    if (typed != null && typed != get()) {
                        set(typed)
                        drawFoot()
                    }
                })
                // Leaving the box draws only the box, or a tap on Start would find that its button had been replaced.
                input.addEventListener("change", { input.value = "${get()}" })
            }
        }

        private fun HTMLElement.howARaceRuns() {
            numberBox("race-to-win", "Right in a row to win", RACE_TO_WIN, { settings.toWin }) { settings = settings.copy(toWin = it) }
            optionSwitch("Head starts for players who find it harder", settings.headStarts, ABOUT_RACE_HEAD_STARTS) { settings = settings.copy(headStarts = it); draw() }
        }

        private fun HTMLElement.howItRuns() {
            numberBox("game-questions", "Questions", 1..MAX_GAME_QUESTIONS, { settings.questions }) { settings = settings.copy(questions = it) }
            child("div", "mb-1", "Time to answer")
            chipRow(GAME_SECONDS.map { "$it seconds" to it }, settings.seconds, keyGroup = "seconds", name = "Time to answer") {
                settings = settings.copy(seconds = it)
                draw()
            }
            child("div", "mb-1 mt-3", "After each answer")
            chipRow(listOf("Wait for me" to false, "Go on by itself" to true), settings.auto, keyGroup = "auto", name = "After each answer") {
                settings = settings.copy(auto = it)
                draw()
            }
            child("div", "mt-3") {
                optionSwitch("Extra points for speed", settings.speedBonus, ABOUT_SPEED) { settings = settings.copy(speedBonus = it); draw() }
                optionSwitch("Head starts for players who find it harder", settings.headStarts, ABOUT_HEAD_STARTS) { settings = settings.copy(headStarts = it); draw() }
            }
        }

        // --- the questions ---------------------------------------------------------------

        private fun preview() {
            val shown = prepared
            if (shown == null) {
                if (game != null) foot.child("p", "text-muted", "The settings have changed. Preview again to see the new questions.")
                return
            }
            foot.child("div", "d-flex flex-wrap align-items-center justify-content-between gap-2") {
                child("h2", "h5 mb-0", if (shown.total == 1) "1 question" else "${shown.total} questions")
                // The host may be about to put this screen in front of everyone.
                button(if (showsAnswers) "Hide answers" else "Show answers", "btn-outline-primary btn-sm", id = "answers") {
                    showsAnswers = !showsAnswers
                    draw()
                }
            }
            foot.child("ol", "list-group list-group-flush mb-4") {
                shown.preview.forEachIndexed { index, question ->
                    child("li", "list-group-item px-0 d-flex gap-3 align-items-start") {
                        child("div", "flex-grow-1") {
                            child("div", "small text-muted", "${index + 1}. ${question.kind.gameLabel}")
                            child("div", text = question.prompt)
                            if (showsAnswers) {
                                child("div", "small") {
                                    child("strong", text = question.answer)
                                    if (question.references.isNotEmpty()) append(" (${question.references.joinToString("; ")})")
                                }
                            }
                        }
                        if (!isRace) button("Swap", "btn-outline-secondary btn-sm", id = "swap-$index") {
                            act {
                                Session.api.commandGame(shown.code, HostCommand.Swap(index))
                                game = Session.api.hostLook(shown.code)
                            }
                        }.setAttribute("aria-label", "Swap question ${index + 1} for another")
                    }
                }
            }
        }

        // --- talking to the server --------------------------------------------------------

        /** Sees that the server has a game with these settings, choosing questions only when they changed. */
        private suspend fun prepare() {
            val now = game
            game = when {
                now == null -> Session.api.createGame(settings)
                prepared == null -> Session.api.changeGame(now.code, settings)
                else -> now
            }
        }

        private fun start() = act {
            prepare()
            if (shortfall() != null && knownShort != settings) {
                knownShort = settings // and say so before going on
            } else {
                Session.api.commandGame(game!!.code, HostCommand.OpenLobby)
                Shell.navigate(Routes.HOST_GAME)
            }
        }

        private fun act(action: suspend () -> Unit) {
            if (isBusy) return
            isBusy = true
            Shell.launchForPage {
                var problem: String? = null
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (wentToSignIn(e)) return@launchForPage
                    when ((e as? ApiException)?.errorCode) {
                        // Opened, started or ended from another computer or tab since this page was drawn.
                        "game_open", "game_over", "not_now" -> return@launchForPage load(body)
                        "too_few" -> {
                            tooFew = settings
                            problem = friendlyError(e)
                        }
                        else -> problem = friendlyError(e)
                    }
                } finally {
                    isBusy = false
                }
                draw(problem)
            }
        }
    }
}

/** What a host knows each kind of question as. */
internal val PracticeKind.gameLabel: String
    get() = when (this) {
        PracticeKind.HEADING -> "Chapter headings"
        PracticeKind.WHAT_HAPPENS -> "What happens"
        PracticeKind.DETAIL -> "Study guide questions"
        PracticeKind.FILL_BLANK -> "Fill in the blank"
    }

private val PracticeKind.gameAbout: String
    get() = when (this) {
        PracticeKind.HEADING -> "Given a chapter heading, select the chapter in which it begins."
        PracticeKind.WHAT_HAPPENS -> "Given a description of an event, select the chapter heading in which it occurs."
        PracticeKind.DETAIL -> "A multiple choice question from the study guide."
        PracticeKind.FILL_BLANK -> "Given a quotation, select the missing word."
    }

/** A plain button. [id] lets a page that is drawn again put the keyboard back where it was. */
internal fun HTMLElement.button(label: String, classes: String, id: String? = null, onPress: () -> Unit): HTMLElement =
    child("button", "btn $classes", label) {
        setAttribute("type", "button")
        id?.let { setAttribute("data-id", it) }
        onClick(onPress)
    }
