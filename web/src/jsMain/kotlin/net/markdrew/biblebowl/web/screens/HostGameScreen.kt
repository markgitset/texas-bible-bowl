package net.markdrew.biblebowl.web.screens

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import net.markdrew.biblebowl.api.GameAnswerDto
import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostPlayerDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.RACE_LAST_MINUTE_MS
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.client.gameTune
import net.markdrew.biblebowl.client.raceSpeed
import net.markdrew.biblebowl.client.raceTime
import net.markdrew.biblebowl.client.thinkingSpeed
import net.markdrew.biblebowl.client.untilItLands
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.friendlyError
import net.markdrew.biblebowl.web.isOnPage
import net.markdrew.biblebowl.web.ui.CountDown
import net.markdrew.biblebowl.web.ui.GameClock
import net.markdrew.biblebowl.web.ui.GameMusic
import net.markdrew.biblebowl.web.ui.NextIn
import net.markdrew.biblebowl.web.ui.afterAnswer
import net.markdrew.biblebowl.web.ui.ScreenKeys
import net.markdrew.biblebowl.web.ui.StreakTrack
import net.markdrew.biblebowl.web.ui.askLine
import net.markdrew.biblebowl.web.ui.chip
import net.markdrew.biblebowl.web.ui.choiceAnswered
import net.markdrew.biblebowl.web.ui.choiceColor
import net.markdrew.biblebowl.web.ui.choiceMark
import net.markdrew.biblebowl.web.ui.fitText
import net.markdrew.biblebowl.web.ui.keepingFocus
import net.markdrew.biblebowl.web.ui.namesLine
import net.markdrew.biblebowl.web.ui.nowMs
import net.markdrew.biblebowl.web.ui.openDialog
import net.markdrew.biblebowl.web.ui.ordinal
import net.markdrew.biblebowl.web.ui.verdict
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

/** The same for what erases the podium, which comes up just as everyone sees who won. */
private const val PODIUM_SETTLE_MS = 2_000

/** How long the big screen marks a miss. */
private const val MISS_SHOWS_MS = 1_500

/** A race's players go into another column for every so many. */
private const val LANES_IN_A_COLUMN = 12
private const val MOST_LANE_COLUMNS = 4
/** So that two players' lines don't fill the screen between them. */
private const val FEWEST_LANE_ROWS = 6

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
                Shell.showSiteMenus()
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
    private val music = GameMusic()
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
    /** Sizes the scene's text, once everything that takes room is there. */
    private var fit: () -> Unit = {}
    /** Names on screen that the host can change or remove. */
    private var namesKey: Any? = null
    /** How many places the podium had when it was last drawn. */
    private var placesShown = 0
    private var verses: HTMLElement? = null
    /** After a race's podium, the questions most missed are up instead. */
    private var showsMissed = false
    private var isSending = false

    /** Runs until the page is left or the game is over. */
    suspend fun run() {
        try {
            Session.api.hostView(code).run(::show, onOffline = { isOffline ->
                if (::notice.isInitialized) say(if (isOffline) "Connection lost. Trying again." else "")
            })
        } finally {
            window.removeEventListener("resize", onResize)
            document.removeEventListener("visibilitychange", onVisible)
            wakeLock?.release()
            music.close()
        }
    }

    private val onResize: (Event) -> Unit = { if (stage.isOnPage) redraw() }

    private fun build() {
        container.clear()
        Shell.hideSiteMenus()
        stage = container.child("div", "tbb-stage")
        notice = stage.child("div", "tbb-stage-notice") { setAttribute("role", "status") }
        scene = stage.child("div", "tbb-stage-scene")
        controls = stage.child("div", "tbb-stage-controls")
        keys.listenOn(stage)
        keys.handler = { e ->
            val isElsewhere = (e.target as? HTMLElement)?.tagName in listOf("BUTTON", "INPUT", "A") ||
                document.querySelector("dialog[open]") != null
            val isOurs = (e.key == " " || e.key == "Enter") && !isElsewhere
            if (isOurs && !e.repeat) mainAction()?.takeIf { it.byKey }?.press?.invoke()
            isOurs
        }
        // After a click, Space should go on with the game rather than press the same button again.
        stage.addEventListener("click", { event ->
            val isPointer = (event as MouseEvent).detail > 0
            if (isPointer) ((event.target as? Element)?.closest("button") as? HTMLElement)?.blur()
        }, true)
        document.addEventListener("visibilitychange", onVisible)
        keepAwake()
        window.addEventListener("resize", onResize)
        document.asDynamic().fonts?.ready?.then { if (stage.isOnPage) fit() }
    }

    private fun show(new: HostViewDto) {
        if (new.phase == GamePhase.SETUP) return window.location.replace("#${Routes.HOST}")
        if (!::stage.isInitialized) build()
        view = new
        when (new.phase) {
            GamePhase.RACING -> music.clock(new.remainingMs, ::raceSpeed)
            GamePhase.ANSWERING -> music.clock(new.remainingMs) { thinkingSpeed(it, new.settings.seconds) }
            else -> music.clock(null) { 1.0 }
        }
        music.play(gameTune(new.phase, new.awards != null, new.podium.size), new.podium.size)
        if (new.phase != GamePhase.PODIUM) showsMissed = false
        val key = listOf(new.phase, new.asking, new.podium.size, new.awards != null, showsMissed)
        val names = listOf(new.top, new.podium, new.awards)
        if (key != sceneKey || names != namesKey) {
            if (key != sceneKey) {
                sceneAt = nowMs()
                verses?.asDynamic()?.close()
            }
            sceneKey = key
            namesKey = names
            redraw()
        } else {
            refresh(new)
            drawControls()
        }
    }

    private fun redraw() {
        scene.clear()
        refresh = {}
        fit = {}
        stage.className = "tbb-stage" + if (view.phase == GamePhase.LOBBY || view.phase == GamePhase.COUNTDOWN || (view.phase == GamePhase.PODIUM && !showsMissed)) " tbb-stage-dark" else ""
        when (view.phase) {
            GamePhase.SETUP -> Unit
            GamePhase.COUNTDOWN -> countdown()
            GamePhase.RACING -> race()
            GamePhase.LOBBY -> lobby()
            GamePhase.READING, GamePhase.ANSWERING -> question()
            GamePhase.ANSWER -> answer(view.answer!!)
            GamePhase.INTERRUPTED -> interrupted()
            GamePhase.PODIUM -> if (showsMissed) mostMissed() else podium()
        }
        drawControls()
        refresh(view)
        fit()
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
                names.className = "tbb-lobby-names " + when {
                    view.players.size <= 12 -> "tbb-names-few"
                    view.players.size <= 24 -> "tbb-names-some"
                    else -> "tbb-names-many"
                }
                names.keepingFocus {
                    names.clear()
                    view.players.forEach { player -> names.nameButton(player) }
                }
            }
        }
    }

    private fun HTMLElement.nameButton(player: HostPlayerDto) {
        child("button", "tbb-name" + if (player.connected) "" else " tbb-name-away") {
            setAttribute("type", "button")
            setAttribute("data-id", player.id)
            child("span", "tbb-name-text", player.name)
            if (player.headStart > 0) child("span", "tbb-name-start", if (isRace) "from ${player.headStart}" else "+${points(player.headStart)}")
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
            child("div", "flex-grow-1 tbb-question-middle") { if (clock) made = GameClock(this, view.settings.seconds * 1000) }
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
        if (hasChoices) {
            val answered = scene.child("div", "tbb-answered")
            refresh = { view ->
                view.remainingMs?.let { clock?.set(it) }
                answered.textContent = "${view.players.count { it.answered }} of ${view.players.size} answered"
            }
        } else {
            val choicesIn = NextIn(scene, "Choices", "tbb-choices-in")
            refresh = { view -> choicesIn.set(view.remainingMs) }
        }
        // The choices keep their room; the question takes what is left.
        fit = {
            choices?.fitText(largest = 3.2, smallest = 1.5)
            prompt.fitText(largest = if (hasChoices) 4.4 else 5.4, smallest = 1.5)
        }
    }

    // --- the answer -----------------------------------------------------------------------------

    private fun answer(answer: GameAnswerDto) {
        val question = view.question ?: return
        scene.questionTop(clock = false)
        val next = NextIn(scene.querySelector(".tbb-question-middle")!!, afterAnswer(view.number, view.total), "text-end")
        refresh = { next.set(it.remainingMs) }
        val prompt = scene.child("h1", "tbb-prompt tbb-prompt-answered", question.prompt)
        val most = answer.counts.maxOrNull()?.coerceAtLeast(1) ?: 1
        lateinit var results: HTMLElement
        scene.child("div", "tbb-answer") {
            child("div", "tbb-answer-left") {
                results = child("ol", "tbb-results") {
                    question.choices.forEachIndexed { index, choice ->
                        val isRight = index == answer.correctChoice
                        val count = answer.counts.getOrElse(index) { 0 }
                        child("li", "tbb-result ${choiceAnswered(index, isRight)}") {
                            child("span", "tbb-result-bar") { style.width = "${100 * count / most}%" }
                            choiceMark(index)
                            child("span", "tbb-choice-text", choice) {
                                if (isRight) child("span", "visually-hidden", " (the right answer)")
                            }
                            child("span", "tbb-result-count", "$count")
                            child("span", "tbb-result-verdict") { if (isRight) verdict(isRight = true) }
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
        fit = {
            prompt.fitText(largest = 2.6, smallest = 1.5)
            results.fitText(largest = 2.6, smallest = 1.5)
        }
    }

    private fun interrupted() {
        scene.child("div", "tbb-stage-message") {
            child("h1", text = "That question was interrupted")
            child("p", text = "Nobody's answer to it was counted. Ask it again when everyone is ready.")
        }
    }

    private fun showVerses() {
        // They are for reading aloud, so the game waits.
        // Sent even while another command is on its way, and until it lands: the next question would close the verses.
        if (view.settings.auto && !view.held) launch { untilItLands { Session.api.commandGame(code, HostCommand.Hold) } }
        verses = openDialog("The verses", "tbb-dialog-stage") { close ->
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
        }.apply { addEventListener("close", { window.setTimeout({ returnFocusTo("verses") }, 0) }) }
    }

    /** What had the keyboard may have been drawn again while a dialog was open. */
    private fun returnFocusTo(id: String) {
        if (document.activeElement == null || document.activeElement == document.body) {
            (controls.querySelector("[data-id='$id']") as? HTMLElement)?.focus()
        }
    }

    // --- a race ----------------------------------------------------------------------------------

    private fun countdown() {
        lateinit var number: CountDown
        scene.child("div", "tbb-countdown") {
            child("h1", text = "First to ${view.settings.toWin} right in a row wins")
            number = CountDown(this, "tbb-countdown-number")
        }
        refresh = { view -> view.remainingMs?.let(number::set) }
    }

    /** One player's line in a race. */
    private inner class Lane(parent: HTMLElement) {
        private val line = parent.child("li", "tbb-lane")
        private val name = line.child("span", "tbb-name-text")
        private val track = StreakTrack(line, view.settings.toWin)
        private val number = line.child("span", "tbb-lane-number")
        private var run: Int? = null
        private var missedFor = 0

        fun set(player: HostPlayerDto) {
            val now = player.track ?: return
            name.textContent = player.name
            line.classList.toggle("tbb-lane-away", !player.connected)
            line.classList.toggle("tbb-lane-done", now.place != null)
            track.set(now.run, player.headStart)
            number.textContent = now.place?.let(::ordinal) ?: "${now.run}"
            val before = run
            run = now.run
            if (before != null && now.run < before) {
                line.classList.add("tbb-lane-missed")
                window.clearTimeout(missedFor)
                missedFor = window.setTimeout({ line.classList.remove("tbb-lane-missed") }, MISS_SHOWS_MS)
            }
        }
    }

    private fun race() {
        val head = scene.child("div", "tbb-race-top")
        val news = head.child("h1") { setAttribute("role", "status") }
        val clockBox = head.child("div", "tbb-race-clock")
        val join = scene.child("div", "tbb-race-join")
        val lanes = scene.child("ol", "tbb-lanes")
        val waiting = scene.child("div", "tbb-race-waiting")
        var clock: GameClock? = null
        var shown = mapOf<String, Lane>()
        fit = { news.fitText(largest = 2.8, smallest = 1.5) }
        refresh = { view ->
            val racers = view.players.filter { it.track != null }
            if (racers.map { it.id } != shown.keys.toList()) {
                lanes.clear()
                val columns = ((racers.size + LANES_IN_A_COLUMN - 1) / LANES_IN_A_COLUMN).coerceIn(1, MOST_LANE_COLUMNS)
                lanes.className = "tbb-lanes tbb-lanes-$columns"
                val rows = maxOf(FEWEST_LANE_ROWS, (racers.size + columns - 1) / columns)
                lanes.style.setProperty("--rows", "$rows")
                shown = racers.associate { it.id to Lane(lanes) }
            }
            racers.forEach { shown.getValue(it.id).set(it) }
            val winners = racers.filter { it.track?.place == 1 }.map { it.name }
            val text = when {
                winners.isNotEmpty() -> "${namesLine(winners)} ${if (winners.size == 1) "wins" else "win"}! Everyone else, keep going"
                view.remainingMs != null -> "Last minute! The longest streak wins"
                else -> "First to ${view.settings.toWin} right in a row wins"
            }
            val hadClock = clock != null
            view.remainingMs?.let { left -> (clock ?: GameClock(clockBox, RACE_LAST_MINUTE_MS.toInt()).also { clock = it }).set(left) }
            if (news.textContent != text || hadClock != (clock != null)) {
                news.textContent = text
                fit()
            }
            join.textContent = if (view.locked || view.remainingMs != null) "" else "Join at $address with code $code"
            val next = view.players.filter { it.track == null }.map { it.name }
            waiting.textContent = if (next.isEmpty()) "" else "In the next race: ${namesLine(next, most = 6)}"
        }
    }

    private fun mostMissed() {
        scene.child("h1", "tbb-missed-title", if (view.mostMissed.size == 1) "The most missed question" else "The most missed questions")
        val isOneKind = view.mostMissed.map { it.kind }.distinct().size == 1
        if (isOneKind) scene.child("div", "tbb-missed-ask", view.mostMissed.first().kind.askLine)
        val list = scene.child("ol", "tbb-missed") {
            view.mostMissed.forEach { question ->
                child("li") {
                    if (!isOneKind) child("div", "tbb-missed-ask", question.kind.askLine)
                    child("div", "tbb-missed-prompt", question.prompt)
                    child("div", "tbb-missed-answer") {
                        child("span", text = "✓ ") { setAttribute("aria-hidden", "true") }
                        child("strong", text = question.answer)
                        if (question.references.isNotEmpty()) child("span", "tbb-missed-where", question.references.joinToString("; "))
                    }
                }
            }
        }
        fit = { list.fitText(largest = 2.4, smallest = 1.5) }
    }

    // --- the podium -------------------------------------------------------------------------------

    private fun podium() {
        val revealed = view.podium.associateBy { it.place }
        val awards = view.awards
        val hasGrown = view.podium.size > placesShown
        placesShown = view.podium.size
        scene.child("h1", "tbb-podium-title", if (awards == null) "And the winners are" else "Well played")
        scene.child("div", "tbb-podium") {
            // Second stands to the left of first, as on any podium.
            for (place in listOf(2, 1, 3)) {
                val there = revealed[place]
                val isNew = hasGrown && there != null && there.place == view.podium.lastOrNull()?.place
                child("div", "tbb-podium-place tbb-podium-$place" + (if (isNew) " tbb-podium-new" else "") + if (there == null) " tbb-podium-empty" else "") {
                    if (there != null) {
                        child("div", "tbb-podium-names") {
                            val shown = if (there.names.size <= 4) there.names else there.names.take(3) + "and ${there.names.size - 3} others"
                            // Whoever shares a place has their own percent beside their name.
                            val percents = if (there.names.size == 1) emptyList() else if (there.names.size <= 4) there.percents else there.percents.take(3)
                            shown.forEachIndexed { index, name ->
                                val percent = percents.getOrNull(index)
                                if (percent == null) child("div", "tbb-name-text", name) else child("div", "tbb-podium-shared") {
                                    child("span", "tbb-name-text", name)
                                    child("span", text = "$percent%")
                                }
                            }
                        }
                        child("div", "tbb-podium-score", when (val time = there.timeMs) {
                            null -> if (isRace) "${there.score} in a row" else points(there.score)
                            else -> "${view.settings.toWin} in a row in ${raceTime(time)}"
                        }) {
                            there.percents.singleOrNull()?.let { child("div", text = "$it% right") }
                        }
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
            if (awards.comeback.isNotEmpty()) {
                child("div") {
                    child("strong", text = "Best comeback: ")
                    append(namesLine(awards.comeback))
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

    // --- the host's buttons ------------------------------------------------------------------------

    /** [byKey] is false for what can't be undone, so that Space, tapped once too often, doesn't erase the podium. */
    private class MainAction(val label: String, val byKey: Boolean, val press: () -> Unit)

    private fun startOver(label: String, command: HostCommand) = MainAction(label, byKey = false) {
        if (nowMs() - sceneAt > PODIUM_SETTLE_MS) send(command)
    }

    /** Null once live games are off, since a game can then be finished but not started over. */
    private fun newGame() = if (Session.liveGamesOpen) startOver("New game", HostCommand.NewGame) else null

    private val isRace: Boolean get() = view.settings.mode == GameMode.RACE

    private fun showMissed(shows: Boolean) {
        showsMissed = shows
        show(view)
    }

    /** What the main button does now, and Space and Enter too as a rule, or null when the game goes on by itself. */
    private fun mainAction(): MainAction? {
        fun next(label: String) = MainAction(label, byKey = true) {
            if (nowMs() - sceneAt > SETTLE_MS) send(HostCommand.Next(view.phase, view.asking), again = true)
        }
        return when (view.phase) {
            GamePhase.LOBBY -> if (view.players.isEmpty()) null else next("Start the game")
            GamePhase.ANSWERING -> next("Show the answer")
            GamePhase.ANSWER -> next(if (view.number == view.total) "Show the winners" else "Next question")
            GamePhase.INTERRUPTED -> next("Ask it again")
            GamePhase.PODIUM -> when {
                !isPodiumDone -> null
                isRace && view.mostMissed.isNotEmpty() && !showsMissed -> MainAction("The most missed questions", byKey = true) {
                    if (nowMs() - sceneAt > PODIUM_SETTLE_MS) showMissed(true)
                }
                isRace -> startOver("Race again", HostCommand.RaceAgain)
                view.canReplay -> startOver("Replay the missed ones", HostCommand.Replay)
                else -> newGame()
            }
            // Not by key, since the minute can't be taken back once it has begun.
            GamePhase.RACING -> if (view.remainingMs != null) null else MainAction("Last minute", byKey = false) {
                if (nowMs() - sceneAt > SETTLE_MS) send(HostCommand.LastMinute(view.asking))
            }
            GamePhase.SETUP, GamePhase.READING, GamePhase.COUNTDOWN -> null
        }
    }

    /** Nobody at all may have played. */
    private val isPodiumDone: Boolean get() = view.awards != null

    private var controlsShown: Any? = null

    private fun drawControls() {
        val main = mainAction()
        // Not in the lobby, where a button drawn again as people join would lose a press.
        val players = view.players.size.takeIf { view.phase != GamePhase.LOBBY }
        val now = listOf(
            sceneKey, main?.label, view.locked, view.held, view.settings.auto, players, document.asDynamic().fullscreenElement != null,
            music.isMuted,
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
                if (!isRace) tool(if (view.settings.auto) "Auto is on" else "Auto is off", "auto") { send(HostCommand.Auto(!view.settings.auto)) }
            }
            if (view.phase == GamePhase.ANSWER) {
                if (view.settings.auto && !view.held) tool("Wait here", "hold") { send(HostCommand.Hold) }
                tool("Show the verses", "verses") { showVerses() }
            }
            if (view.phase == GamePhase.PODIUM && isPodiumDone && (isRace || view.canReplay)) newGame()?.let { tool(it.label, "new", it.press) }
            if (showsMissed) tool("Back to the podium", "podium") { showMissed(false) }
            tool(if (music.isMuted) "Music is off" else "Music is on", "music") {
                music.mute(!music.isMuted)
                drawControls()
            }
            if (document.asDynamic().fullscreenEnabled == true) {
                val isFull = document.asDynamic().fullscreenElement != null
                tool(if (isFull) "Leave full screen" else "Full screen", "full") {
                    if (isFull) document.asDynamic().exitFullscreen() else stage.asDynamic().requestFullscreen()
                }
            }
            tool(if (view.phase == GamePhase.PODIUM) "Close" else "End the game", "end") { end() }
        }
        main?.let { controls.button(it.label, "tbb-main", "main", it.press) }
        // On the main button when the one that had it is gone, like "Wait here" once it is pressed.
        focused?.let { (controls.querySelector("[data-id='$it']") ?: controls.querySelector("[data-id='main']")) as? HTMLElement }?.focus()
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
            // A race's head starts stay as they are until it is over.
            if (view.settings.headStarts && view.phase != GamePhase.COUNTDOWN && view.phase != GamePhase.RACING) {
                child("div", "mb-1", when {
                    player.headStart == 0 -> "Head start: none"
                    isRace -> "Head start: ${player.headStart} right in a row"
                    else -> "Head start: ${points(player.headStart)} points"
                })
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

    private var wakeLock: dynamic = null

    /** The browser takes the lock back whenever the page is hidden. */
    private val onVisible: (Event) -> Unit = { keepAwake() }

    /** Asks the computer not to dim its screen during the game. Not every browser can. */
    private fun keepAwake() {
        if (document.asDynamic().visibilityState != "visible") return
        window.navigator.asDynamic().wakeLock?.request("screen")?.then(
            { lock: dynamic -> if (stage.isOnPage) wakeLock = lock else lock.release() }, { _: dynamic -> },
        )
    }
}
