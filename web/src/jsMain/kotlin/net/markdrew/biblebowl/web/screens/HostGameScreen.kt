package net.markdrew.biblebowl.web.screens

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import net.markdrew.biblebowl.api.GameAnswerDto
import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostPlayerDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.client.untilItLands
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.friendlyError
import net.markdrew.biblebowl.web.isOnPage
import net.markdrew.biblebowl.web.ui.GameClock
import net.markdrew.biblebowl.web.ui.ScreenKeys
import net.markdrew.biblebowl.web.ui.askLine
import net.markdrew.biblebowl.web.ui.chip
import net.markdrew.biblebowl.web.ui.choiceColor
import net.markdrew.biblebowl.web.ui.choiceMark
import net.markdrew.biblebowl.web.ui.fitText
import net.markdrew.biblebowl.web.ui.nowMs
import net.markdrew.biblebowl.web.ui.openDialog
import net.markdrew.biblebowl.web.ui.ordinal
import net.markdrew.biblebowl.web.ui.points
import net.markdrew.biblebowl.web.ui.showQrCode
import net.markdrew.biblebowl.web.ui.wakingSpinner
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.events.Event
import org.w3c.dom.events.MouseEvent

/** How long after the screen changes its main button ignores a tap, which was probably meant for the screen before. */
private const val SETTLE_MS = 400

/**
 * The big screen: a live game from its lobby to its podium. It shows whatever the server last sent and keeps nothing of
 * its own, so it can be reloaded, or opened on another computer, at any moment.
 */
object HostGameScreen {
    fun render(container: HTMLElement) {
        container.wakingSpinner()
        Shell.launchForPage {
            try {
                val code = Session.api.hostHome().openCode
                if (code == null) {
                    window.location.replace("#${Routes.HOST}")
                } else {
                    BigScreen(container, code).run()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (wentToSignIn(e)) return@launchForPage
                container.clear()
                if ((e as? ApiException)?.errorCode == "game_over") {
                    container.child("p", "fs-5", "This game is over.")
                } else {
                    container.errorLine(e)
                }
                container.child("a", "btn btn-primary", "Host a game") { setAttribute("href", "#${Routes.HOST}") }
            }
        }
    }
}

private class BigScreen(private val container: HTMLElement, private val code: String) {
    private val keys = ScreenKeys()
    private lateinit var stage: HTMLElement
    private lateinit var scene: HTMLElement
    private lateinit var notice: HTMLElement
    private lateinit var controls: HTMLElement
    private lateinit var view: HostViewDto

    /** What the scene on screen was drawn for. */
    private var sceneKey: Any? = null
    private var sceneAt = 0.0
    /** Brings the scene on screen up to date with a new view. */
    private var refresh: (HostViewDto) -> Unit = {}
    private var isSending = false

    suspend fun run() {
        Session.api.hostView(code).run(::show, onOffline = { isOffline ->
            if (::notice.isInitialized) say(if (isOffline) "Connection lost. Trying again." else "")
        })
    }

    private fun build() {
        container.clear()
        Shell.hideSiteMenus()
        stage = container.child("div", "tbb-stage")
        notice = stage.child("div", "tbb-stage-notice") { setAttribute("role", "status") }
        scene = stage.child("div", "tbb-stage-scene")
        controls = stage.child("div", "tbb-stage-controls")
        keys.listenOn(stage)
        keys.handler = { e ->
            val isElsewhere = (e.target as? HTMLElement)?.tagName in listOf("BUTTON", "INPUT", "A")
            val isOurs = (e.key == " " || e.key == "Enter") && !isElsewhere
            if (isOurs && !e.repeat) mainAction()?.let { (_, press) -> press() }
            isOurs
        }
        // After a click, Space should go on with the game rather than press the same button again.
        stage.addEventListener("click", { event ->
            val isPointer = (event as MouseEvent).detail > 0
            if (isPointer) ((event.target as? Element)?.closest("button") as? HTMLElement)?.blur()
        }, true)
        keepAwake()
        val onResize: (Event) -> Unit = { if (stage.isOnPage) redraw() }
        window.addEventListener("resize", onResize)
    }

    private fun show(new: HostViewDto) {
        if (new.phase == GamePhase.SETUP) return window.location.replace("#${Routes.HOST}")
        if (!::stage.isInitialized) build()
        view = new
        val key = listOf(new.phase, new.asking, new.podium.size, new.awards != null)
        if (key != sceneKey) {
            sceneKey = key
            sceneAt = nowMs()
            redraw()
        } else {
            refresh(new)
            drawControls()
        }
    }

    private fun redraw() {
        scene.clear()
        refresh = {}
        stage.className = "tbb-stage" + if (view.phase == GamePhase.LOBBY || view.phase == GamePhase.PODIUM) " tbb-stage-dark" else ""
        when (view.phase) {
            GamePhase.SETUP -> Unit
            GamePhase.LOBBY -> lobby()
            GamePhase.READING, GamePhase.ANSWERING -> question()
            GamePhase.ANSWER -> answer(view.answer!!)
            GamePhase.INTERRUPTED -> interrupted()
            GamePhase.PODIUM -> podium()
        }
        drawControls() // before anything is fitted, since it takes some of the height
        refresh(view)
    }

    private fun say(message: String) {
        notice.textContent = message
    }

    // --- the lobby ---------------------------------------------------------------------

    private val address: String get() = window.location.host + "/play"

    private fun lobby() {
        scene.child("div", "tbb-lobby-top") {
            child("div") {
                child("div", "tbb-lobby-address") {
                    append("Go to ")
                    child("strong", text = address)
                }
                child("div", "tbb-lobby-code", code) { setAttribute("aria-label", "Game code ${code.toList().joinToString(" ")}") }
                child("div", text = "or point a phone's camera at the square")
            }
            child("div", "tbb-lobby-qr") {
                showQrCode(window.location.origin + window.location.pathname + "#${Routes.PLAY}?code=$code")
            }
        }
        val count = scene.child("h1", "tbb-lobby-count")
        val names = scene.child("div", "tbb-lobby-names")
        var shown: List<HostPlayerDto>? = null
        refresh = { view ->
            if (view.players != shown) {
                shown = view.players
                count.textContent = when (view.players.size) {
                    0 -> "Waiting for the first player"
                    1 -> "1 player"
                    else -> "${view.players.size} players"
                }
                names.clear()
                names.className = "tbb-lobby-names " + when {
                    view.players.size <= 12 -> "tbb-names-few"
                    view.players.size <= 24 -> "tbb-names-some"
                    else -> "tbb-names-many"
                }
                view.players.forEach { player -> names.nameButton(player) }
            }
        }
    }

    private fun HTMLElement.nameButton(player: HostPlayerDto) {
        child("button", "tbb-name" + if (player.connected) "" else " tbb-name-away") {
            setAttribute("type", "button")
            child("span", "tbb-name-text", player.name)
            if (player.headStart > 0) child("span", "tbb-name-start", "+${points(player.headStart)}")
            if (!player.connected) child("span", "tbb-name-gone", "away")
            title = if (player.connected) "Change or remove ${player.name}" else "${player.name} isn't connected"
            addEventListener("click", { playerDialog(player.id) })
        }
    }

    // --- a question -------------------------------------------------------------------------

    private fun HTMLElement.questionTop(clock: Boolean): GameClock? {
        var made: GameClock? = null
        child("div", "tbb-question-top") {
            child("div", text = (if (view.isReplay) "Replay: " else "") + "${view.number} of ${view.total}")
            child("div", "flex-grow-1") { if (clock) made = GameClock(this, view.settings.seconds * 1000) }
        }
        child("div", "tbb-ask") {
            child("span", text = view.question?.kind?.askLine.orEmpty())
            if (!view.locked) child("span", text = "Join at $address with code $code")
        }
        return made
    }

    private fun question() {
        val question = view.question ?: return
        val clock = scene.questionTop(clock = view.phase == GamePhase.ANSWERING)
        val hasChoices = question.choices.isNotEmpty()
        val prompt = scene.child("h1", "tbb-prompt" + if (hasChoices) "" else " tbb-prompt-alone", question.prompt)
        val choices = if (!hasChoices) null else scene.child("ol", "tbb-choices") {
            question.choices.forEachIndexed { index, choice ->
                child("li", "tbb-choice ${choiceColor(index)}") {
                    choiceMark(index)
                    child("span", "tbb-choice-text", choice)
                }
            }
        }
        val answered = scene.child("div", "tbb-answered")
        refresh = { view ->
            view.remainingMs?.let { clock?.set(it) }
            answered.textContent = if (!hasChoices) "Get ready" else "${view.players.count { it.answered }} of ${view.players.size} answered"
        }
        // The choices keep their room; the question takes what is left.
        choices?.fitText(largest = 3.2, smallest = 1.5)
        prompt.fitText(largest = if (hasChoices) 4.4 else 5.4, smallest = 1.6)
    }

    // --- the answer -----------------------------------------------------------------------------

    private fun answer(answer: GameAnswerDto) {
        val question = view.question ?: return
        scene.questionTop(clock = false)
        val prompt = scene.child("h1", "tbb-prompt tbb-prompt-answered", question.prompt)
        val most = answer.counts.maxOrNull()?.coerceAtLeast(1) ?: 1
        lateinit var results: HTMLElement
        scene.child("div", "tbb-answer") {
            child("div", "tbb-answer-left") {
                results = child("ol", "tbb-results") {
                    question.choices.forEachIndexed { index, choice ->
                        val isRight = index == answer.correctChoice
                        val count = answer.counts.getOrElse(index) { 0 }
                        child("li", "tbb-result ${choiceColor(index)}" + if (isRight) " tbb-result-right" else "") {
                            child("span", "tbb-result-bar") { style.width = "${100 * count / most}%" }
                            choiceMark(index)
                            child("span", "tbb-choice-text", choice) {
                                if (isRight) child("span", "visually-hidden", " (the right answer)")
                            }
                            if (isRight) child("span", "tbb-result-check", "✓") { setAttribute("aria-hidden", "true") }
                            child("span", "tbb-result-count", "$count")
                        }
                    }
                }
                child("p", "tbb-references") {
                    child("strong", text = answer.references.joinToString("; "))
                    answer.note?.let { append(" $it") }
                }
            }
            child("div", "tbb-top") {
                val top = view.top
                if (top == null) {
                    child("p", text = "Scores are hidden until the podium.")
                } else {
                    child("h2", text = "Top ${top.size}")
                    child("ol") {
                        top.forEach { standing ->
                            child("li") {
                                child("span", "tbb-top-place", "${standing.place}")
                                child("span", "tbb-name-text", standing.name)
                                child("span", "tbb-top-score", points(standing.score))
                            }
                        }
                    }
                }
            }
        }
        prompt.fitText(largest = 2.6, smallest = 1.5)
        results.fitText(largest = 2.6, smallest = 1.5)
    }

    private fun interrupted() {
        scene.child("div", "tbb-stage-message") {
            child("h1", text = "That question was interrupted")
            child("p", text = "Nobody's answer to it was counted. Ask it again when everyone is ready.")
        }
    }

    private fun showVerses() {
        openDialog("The verses", "tbb-dialog-stage") { close ->
            val body = child("div", "tbb-passage")
            body.wakingSpinner()
            child("div", "text-end") { button("Close", "btn-primary btn-lg") { close() } }
            Shell.launchForPage {
                try {
                    val passage = Session.api.gamePassage(code)
                    body.clear()
                    passage.verses.forEach { verse ->
                        body.child("p") {
                            child("strong", "me-2", verse.reference)
                            append(verse.text)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    body.clear()
                    body.errorLine(e)
                }
            }
        }
    }

    // --- the podium -------------------------------------------------------------------------------

    private fun podium() {
        val revealed = view.podium.associateBy { it.place }
        val awards = view.awards
        scene.child("h1", "tbb-podium-title", if (awards == null) "And the winners are" else "Well played")
        scene.child("div", "tbb-podium") {
            // Second stands to the left of first, as on any podium.
            for (place in listOf(2, 1, 3)) {
                val there = revealed[place]
                val isNew = there != null && there.place == view.podium.lastOrNull()?.place
                child("div", "tbb-podium-place tbb-podium-$place" + (if (isNew) " tbb-podium-new" else "") + if (there == null) " tbb-podium-empty" else "") {
                    if (there != null) {
                        child("div", "tbb-podium-names") { there.names.forEach { child("div", "tbb-name-text", it) } }
                        child("div", "tbb-podium-score", points(there.score))
                    }
                    child("div", "tbb-podium-step", if (there == null) "" else ordinal(place))
                }
            }
        }
        if (awards != null) scene.awards(awards)
    }

    private fun HTMLElement.awards(awards: GameAwardsDto) {
        child("div", "tbb-awards") {
            if (awards.mostRight.isNotEmpty()) {
                child("div") {
                    child("strong", text = "Most right: ")
                    append("${namesLine(awards.mostRight)}, with ${awards.right}")
                }
            }
            if (awards.longestRun.isNotEmpty() && awards.run > 1) {
                child("div") {
                    child("strong", text = "Longest run: ")
                    append("${namesLine(awards.longestRun)}, with ${awards.run} in a row")
                }
            }
        }
    }

    /** A few names in full; beyond that only how many more there are, so that a big tie fits on the screen. */
    private fun namesLine(names: List<String>): String =
        if (names.size <= 3) names.joinToString(", ") else "${names.take(2).joinToString(", ")} and ${names.size - 2} others"

    // --- the host's buttons ------------------------------------------------------------------------

    /** What the main button, Space and Enter do now, or null when the game goes on by itself. */
    private fun mainAction(): Pair<String, () -> Unit>? {
        fun next(label: String) = label to {
            val (phase, asking) = view.phase to view.asking
            if (nowMs() - sceneAt > SETTLE_MS) send(HostCommand.Next(phase, asking), again = true)
        }
        return when (view.phase) {
            GamePhase.LOBBY -> if (view.players.isEmpty()) null else next("Start the game")
            GamePhase.ANSWERING -> next("Show the answer")
            GamePhase.ANSWER -> next(if (view.number == view.total) "Show the winners" else "Next question")
            GamePhase.INTERRUPTED -> next("Ask it again")
            GamePhase.PODIUM -> when {
                !isPodiumDone -> null
                view.canReplay -> "Replay the missed ones" to { send(HostCommand.Replay) }
                else -> newGame
            }
            GamePhase.SETUP, GamePhase.READING -> null
        }
    }

    /** Nobody at all may have played. */
    private val isPodiumDone: Boolean get() = view.awards != null
    private val newGame: Pair<String, () -> Unit> = "New game" to { send(HostCommand.NewGame) }

    private var controlsShown: Any? = null

    private fun drawControls() {
        val main = mainAction()
        val now = listOf(
            sceneKey, main?.first, view.locked, view.held, view.settings.auto, view.players.size, document.asDynamic().fullscreenElement != null,
        )
        // Left alone when nothing about them changed, so that they keep the keyboard.
        if (now == controlsShown && controls.hasChildNodes()) return
        val focused = (document.activeElement as? HTMLElement)?.takeIf { controls.contains(it) }?.getAttribute("data-id")
        controlsShown = now
        controls.clear()
        controls.child("div", "tbb-controls-left") {
            fun tool(label: String, id: String, press: () -> Unit) = button(label, "tbb-tool", id, press)
            if (view.phase != GamePhase.LOBBY) {
                tool(if (view.players.size == 1) "1 player" else "${view.players.size} players", "players") { playersDialog() }
            }
            if (view.phase != GamePhase.PODIUM) {
                tool(if (view.locked) "Let others join" else "Lock the game", "lock") { send(HostCommand.Lock(!view.locked)) }
                tool(if (view.settings.auto) "Auto is on" else "Auto is off", "auto") { send(HostCommand.Auto(!view.settings.auto)) }
            }
            if (view.phase == GamePhase.ANSWER) {
                if (view.settings.auto && !view.held) tool("Wait here", "hold") { send(HostCommand.Hold) }
                tool("Show the verses", "verses") { showVerses() }
            }
            if (view.phase == GamePhase.PODIUM && isPodiumDone && view.canReplay) tool(newGame.first, "new") { newGame.second() }
            if (document.asDynamic().fullscreenEnabled == true) {
                val isFull = document.asDynamic().fullscreenElement != null
                tool(if (isFull) "Leave full screen" else "Full screen", "full") {
                    if (isFull) document.asDynamic().exitFullscreen() else stage.asDynamic().requestFullscreen()
                }
            }
            tool(if (view.phase == GamePhase.PODIUM) "Close" else "End the game", "end") { end() }
        }
        main?.let { (label, press) -> controls.button(label, "tbb-main", "main", press) }
        focused?.let { (controls.querySelector("[data-id='$it']") as? HTMLElement)?.focus() }
    }

    private fun end() {
        val isDone = view.phase == GamePhase.PODIUM && isPodiumDone
        if (!isDone && !window.confirm("End this game now? Everyone's names and scores will be erased.")) return
        launch {
            Session.api.closeGame(code)
            Shell.navigate(Routes.HOST)
        }
    }

    /** [again] keeps trying through a dropped connection, for something it does no harm to send twice. */
    private fun send(command: HostCommand, again: Boolean = false) {
        if (isSending) return
        isSending = true
        launch(finally = { isSending = false }) {
            if (again) untilItLands { Session.api.commandGame(code, command) } else Session.api.commandGame(code, command)
        }
    }

    private fun launch(finally: () -> Unit = {}, action: suspend () -> Unit) = Shell.launchForPage {
        try {
            action()
            say("")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A tap that came just after the game had moved on needs no comment.
            if (!wentToSignIn(e) && (e as? ApiException)?.errorCode != "not_now") say(friendlyError(e))
        } finally {
            finally()
        }
    }

    // --- players ---------------------------------------------------------------------------------------

    private fun playersDialog() {
        openDialog("Players") { close ->
            child("h2", "h4", "Players")
            child("div", "d-flex flex-wrap gap-2 mb-3") {
                view.players.forEach { player ->
                    button(player.name + if (player.connected) "" else " (not connected)", "btn-outline-primary btn-sm") {
                        close()
                        playerDialog(player.id)
                    }
                }
            }
            button("Close", "btn-primary") { close() }
        }
    }

    private fun playerDialog(id: String) {
        val player = view.players.find { it.id == id } ?: return
        openDialog(player.name) { close ->
            val status = child("div") { setAttribute("role", "alert") }
            fun change(command: HostCommand) {
                Shell.launchForPage {
                    try {
                        Session.api.commandGame(code, command)
                        close()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        status.clear()
                        status.errorLine(e)
                    }
                }
            }
            child("h2", "h4", player.name)
            if (player.isTeam) child("p", text = "Team of ${player.members.joinToString(", ")}")
            child("form", "d-flex gap-2 mb-3") {
                val input = child("input", "form-control") as HTMLInputElement
                input.value = player.name
                input.maxLength = 20
                input.setAttribute("aria-label", "Name")
                button("Rename", "btn-primary") { change(HostCommand.Rename(id, input.value)) }
                addEventListener("submit", { it.preventDefault(); change(HostCommand.Rename(id, input.value)) })
            }
            if (view.settings.headStarts) {
                child("div", "mb-1", if (player.headStart == 0) "Head start: none" else "Head start: ${points(player.headStart)} points")
                child("div", "d-flex flex-wrap gap-1 mb-3") {
                    val usual = if (player.signedIn) "Worked out for them" else null
                    val sizes = listOf(null to usual, HeadStartSize.NONE to "None", HeadStartSize.SMALL to "Small", HeadStartSize.MEDIUM to "Medium", HeadStartSize.LARGE to "Large")
                    sizes.forEach { (size, label) ->
                        val isChosen = player.size == size || (size == HeadStartSize.NONE && player.size == null && usual == null)
                        if (label != null) chip(label, isChosen) { change(HostCommand.HeadStart(id, size)) }
                    }
                }
            }
            child("div", "d-flex justify-content-between gap-2") {
                button("Remove from the game", "btn-outline-danger") { change(HostCommand.Remove(id)) }
                button("Close", "btn-outline-primary") { close() }
            }
        }
    }

    /** Asks the computer not to dim its screen during the game. Not every browser can. */
    private fun keepAwake() {
        val stage = stage
        fun ask() {
            if (!stage.isOnPage || document.asDynamic().visibilityState != "visible") return
            js("navigator.wakeLock && navigator.wakeLock.request('screen').catch(function () {})")
        }
        // The browser lets go of it whenever the page is hidden.
        document.addEventListener("visibilitychange", { ask() })
        ask()
    }
}
