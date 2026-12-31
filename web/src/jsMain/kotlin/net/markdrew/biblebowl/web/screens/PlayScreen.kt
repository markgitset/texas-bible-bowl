package net.markdrew.biblebowl.web.screens

import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameQuestionDto
import net.markdrew.biblebowl.api.JoinMember
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.PRACTICE_DEVICE_PERSON
import net.markdrew.biblebowl.api.PlayerFinishDto
import net.markdrew.biblebowl.api.PlayerRaceDto
import net.markdrew.biblebowl.api.PlayerResultDto
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.RACE_LAST_MINUTE_MS
import net.markdrew.biblebowl.api.RaceAnswerDto
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.client.isOlderThan
import net.markdrew.biblebowl.client.untilItLands
import net.markdrew.biblebowl.web.GameSeat
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.isOnPage
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.friendlyError
import net.markdrew.biblebowl.web.ui.CountDown
import net.markdrew.biblebowl.web.ui.GameClock
import net.markdrew.biblebowl.web.ui.NextIn
import net.markdrew.biblebowl.web.ui.ScreenKeys
import net.markdrew.biblebowl.web.ui.StreakTrack
import net.markdrew.biblebowl.web.ui.afterAnswer
import net.markdrew.biblebowl.web.ui.askLine
import net.markdrew.biblebowl.web.ui.chipRow
import net.markdrew.biblebowl.web.ui.choiceAnswered
import net.markdrew.biblebowl.web.ui.choiceColor
import net.markdrew.biblebowl.web.ui.choiceLetter
import net.markdrew.biblebowl.web.ui.choiceMark
import net.markdrew.biblebowl.web.ui.keepingFocus
import net.markdrew.biblebowl.web.ui.nowMs
import net.markdrew.biblebowl.web.ui.ordinal
import net.markdrew.biblebowl.web.ui.verdict
import net.markdrew.biblebowl.web.ui.points
import net.markdrew.biblebowl.web.ui.wakingSpinner
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement

private const val LONGEST_NAME = 20
private const val MOST_IN_A_TEAM = 10
/** How long a new question in a race ignores taps. */
private const val RACE_SETTLE_MS = 400
private const val LOCKED = "That game isn't letting anyone else in. Ask the host to unlock it."

/** Joining a live game with its code, then playing it. No account is needed. */
object PlayScreen {

    /** [code] comes from the big screen's QR code. */
    fun render(container: HTMLElement, code: String?) {
        val page = container.child("div", "tbb-play")
        val seat = GameSeat.saved()
        val given = code?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
        when {
            seat != null && seat.hasJoined && (given == null || given == seat.code) -> play(page, seat)
            given != null -> knock(page, given)
            else -> askCode(page)
        }
    }

    // --- joining ---------------------------------------------------------------------

    /** [keepsCode] when a try that failed may work later, so that loading the page again is another try. */
    private fun askCode(page: HTMLElement, problem: String? = null, typed: String = "", keepsCode: Boolean = false) {
        page.className = "tbb-play"
        page.clear()
        Shell.showSiteMenus()
        // Or a phone that loads the page again would go back to asking about an old game.
        if (!keepsCode) Shell.replaceParams(emptyList())
        page.child("h1", "page-title", "Join a game")
        page.child("form") {
            child("label", "form-label", "Game code, from the big screen") { setAttribute("for", "game-code") }
            val input = child("input", "form-control form-control-lg mb-3") as HTMLInputElement
            input.id = "game-code"
            input.setAttribute("inputmode", "numeric")
            input.setAttribute("autocomplete", "off")
            input.value = typed
            val status = child("div") { setAttribute("role", "alert") }
            problem?.let { status.errorLine(it) }
            child("button", "btn btn-primary btn-lg w-100", "Next") { setAttribute("type", "submit") }
            addEventListener("submit", { event ->
                event.preventDefault()
                val code = input.value.filter { it.isDigit() }
                if (code.length == 5) {
                    knock(page, code)
                } else {
                    status.clear()
                    status.errorLine("A game code has 5 digits.")
                }
            })
            window.setTimeout({ input.focus() }, 0)
        }
    }

    /** Sees whether [code] is an open game before asking for a name. */
    private fun knock(page: HTMLElement, code: String) {
        GameSeat.saved()?.takeIf { it.hasJoined && it.code == code }?.let { return play(page, it) }
        page.clear()
        page.wakingSpinner()
        Shell.launchForPage {
            try {
                val door = Session.api.gameDoor(code)
                val people = peopleHere()
                // Someone who is in the game already may have come to this device from another.
                if (door.locked && people.isEmpty()) askCode(page, LOCKED, code, keepsCode = true) else JoinForm(page, code, people).draw()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                askCode(page, friendlyError(e), code, keepsCode = (e as? ApiException)?.errorCode != "no_such_game")
            }
        }
    }

    /** Who this device can play as without being a guest. */
    private class Person(val id: String, val name: String)

    private suspend fun peopleHere(): List<Person> {
        if (PracticeDevice.isChildDevice) {
            return listOfNotNull(PracticeDevice.person?.let { Person(PRACTICE_DEVICE_PERSON, it.firstName) })
        }
        if (Session.user == null || !Session.practiceOpen) return emptyList()
        return try {
            val people = Session.api.practicePeople().people.map { Person(it.id, it.firstName) }
            people.sortedByDescending { it.id == PracticeDevice.person?.id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList() // anyone can still play as a guest
        }
    }

    private class JoinForm(private val page: HTMLElement, private val code: String, private val people: List<Person>) {
        private var isTeam = false
        private var name = ""
        /** Who is playing alone; null for a guest. */
        private var person: Person? = people.firstOrNull().also { name = it?.name.orEmpty().take(LONGEST_NAME) }
        private var teamName = ""
        private val teamPeople = mutableSetOf<Person>()
        private var guests = mutableListOf("", "")
        private var isJoining = false

        fun draw(problem: String? = null, focus: String? = null) {
            page.keepingFocus { drawForm(problem) }
            focus?.let { (page.querySelector("#$it") as? HTMLElement)?.focus() }
        }

        private fun drawForm(problem: String?) {
            page.clear()
            page.child("h1", "page-title", "Join game $code")
            page.child("form") {
                chipRow(listOf("Just me" to false, "A team on this device" to true), isTeam, keyGroup = "team") {
                    isTeam = it
                    draw()
                }
                if (isTeam) team() else alone()
                child("p", "form-text", "Everyone in the room will see this. Please don't use last names.")
                val status = child("div") { setAttribute("role", "alert") }
                problem?.let { status.errorLine(it) }
                child("button", "btn btn-primary btn-lg w-100", "Join") {
                    setAttribute("type", "submit")
                    (this as HTMLButtonElement).disabled = isJoining
                }
                addEventListener("submit", { it.preventDefault(); join() })
            }
        }

        private fun HTMLElement.alone() {
            if (people.isNotEmpty()) {
                child("div", "mt-3 mb-1", "Who's playing?")
                chipRow(people.map { it.name to it } + ("Someone else" to null), person, keyGroup = "who") {
                    person = it
                    name = it?.name.orEmpty().take(LONGEST_NAME)
                    draw(focus = "player-name")
                }
            }
            nameBox("player-name", "First name", name) { name = it }
            if (person != null) child("p", "form-text", "What ${person!!.name} misses will come back in their daily review.")
        }

        private fun HTMLElement.team() {
            nameBox("team-name", "Team name", teamName) { teamName = it }
            child("fieldset", "mt-3") {
                child("legend", "fs-6 mb-2", "First names of everyone on it")
                people.forEachIndexed { index, each ->
                    child("div", "form-check") {
                        val box = child("input", "form-check-input") as HTMLInputElement
                        box.type = "checkbox"
                        box.id = "member-$index"
                        box.checked = each in teamPeople
                        box.addEventListener("change", { if (box.checked) teamPeople += each else teamPeople -= each })
                        child("label", "form-check-label", each.name) { setAttribute("for", box.id) }
                    }
                }
                guests.forEachIndexed { index, guest ->
                    child("input", "form-control mb-2") {
                        this as HTMLInputElement
                        id = "guest-$index"
                        value = guest
                        maxLength = LONGEST_NAME
                        setAttribute("autocomplete", "off")
                        setAttribute("aria-label", "First name of teammate ${index + 1}")
                        addEventListener("input", { guests[index] = value })
                    }
                }
                if (guests.size + people.size < MOST_IN_A_TEAM) {
                    button("Add another", "btn-link btn-sm p-0") {
                        guests += ""
                        draw(focus = "guest-${guests.lastIndex}")
                    }
                }
            }
        }

        private fun HTMLElement.nameBox(id: String, label: String, value: String, onType: (String) -> Unit) {
            child("label", "form-label mt-3", label) { setAttribute("for", id) }
            val input = child("input", "form-control form-control-lg") as HTMLInputElement
            input.id = id
            input.value = value
            input.maxLength = LONGEST_NAME
            input.setAttribute("autocomplete", "off")
            input.addEventListener("input", { onType(input.value) })
        }

        private fun join() {
            if (isJoining) return
            val members = if (!isTeam) listOf(JoinMember(name.trim(), person?.id)) else {
                teamPeople.map { JoinMember(it.name.take(LONGEST_NAME), it.id) } + guests.map { it.trim() }.filter { it.isNotEmpty() }.map { JoinMember(it) }
            }
            val called = (if (isTeam) teamName else name).trim()
            if (called.isEmpty()) {
                return draw(if (isTeam) "Give the team a name." else "Type a first name.", if (isTeam) "team-name" else "player-name")
            }
            if (members.isEmpty()) return draw("Add at least one person to the team.", "guest-0")
            isJoining = true
            draw()
            Shell.launchForPage {
                try {
                    val seat = GameSeat.at(code)
                    Session.api.joinGame(code, JoinRequest(seat.key, called, isTeam, members))
                    val joined = seat.copy(hasJoined = true).also { it.save() }
                    Shell.replaceParams(listOf("code" to code))
                    play(page, joined)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    isJoining = false
                    when ((e as? ApiException)?.errorCode) {
                        "no_such_game" -> askCode(page, "That game is over.")
                        "unauthorized" -> {
                            // Their sign-in has run out. They can still play, as a guest.
                            Session.signOut(redraw = false)
                            JoinForm(page, code, emptyList()).draw("You've been signed out. You can join as a guest, or sign in first.")
                        }
                        else -> draw(friendlyError(e), if (isTeam) "team-name" else "player-name")
                    }
                }
            }
        }
    }

    // --- playing ------------------------------------------------------------------------

    private fun play(page: HTMLElement, seat: GameSeat) {
        page.clear()
        page.wakingSpinner()
        Shell.launchForPage {
            val phone = Phone(page, seat)
            try {
                Session.api.playerView(seat.code, seat.key).run(phone::show, phone::connection)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                GameSeat.forget()
                phone.stopKeys()
                if (!phone.hasFinished) askCode(page, "You're no longer in that game. It may be over, or the host may have removed you.")
            }
        }
    }

    private class Phone(private val page: HTMLElement, private val seat: GameSeat) {
        private val keys = ScreenKeys()
        private lateinit var top: HTMLElement
        private lateinit var offline: HTMLElement
        private lateinit var scene: HTMLElement
        /** What a screen reader says as the screen changes. */
        private lateinit var spoken: HTMLElement
        private var sceneKey: Any? = null
        private var refresh: (PlayerViewDto) -> Unit = {}

        /** What was tapped here for a question, by its number, whether or not the server has heard yet. */
        private var tapped: Pair<Int, Int>? = null

        /** The question that the server wouldn't take this phone's answer to. */
        private var tooLateFor: Int? = null

        /** The latest view of a race, which a slower message may be older than. */
        private var shown: PlayerViewDto? = null
        /** The race's last minute, which stays up from one question to the next. */
        private lateinit var clockBox: HTMLElement
        private var clock: GameClock? = null
        /** The race that [clock] is for, by its [PlayerViewDto.asking]. */
        private var clockFor: Int? = null

        var hasFinished = false
            private set

        private fun build() {
            page.clear()
            page.className = "tbb-play tbb-play-on"
            Shell.hideSiteMenus()
            top = page.child("div", "tbb-play-top")
            offline = page.child("div") { setAttribute("role", "status") }
            clockBox = page.child("div")
            scene = page.child("div")
            spoken = page.child("div", "visually-hidden") { setAttribute("aria-live", "polite") }
            page.child("div", "tbb-play-leave") {
                child("a", "small text-muted", "Leave this page") { setAttribute("href", "#${Routes.STUDY}") }
                button("Join a different game", "btn-link btn-sm p-0 text-muted") { joinAnother() }
            }
            keys.listenOn(page)
        }

        private fun joinAnother() {
            if (shown?.isOver != true && !hasFinished && !window.confirm("Leave this game? You won't be able to come back to ${if (shown?.race == null) "your points" else "your place in it"}.")) return
            GameSeat.forget()
            Shell.replaceParams(emptyList())
            Session.onChange() // draws this page again
        }

        /** Or whatever is drawn here next would lose what is typed into it. */
        fun stopKeys() {
            keys.handler = { false }
        }

        fun connection(isOffline: Boolean) {
            if (!::offline.isInitialized) return
            offline.clear()
            if (isOffline) offline.child("p", "alert alert-warning py-2", "No connection. Trying again.")
        }

        fun show(view: PlayerViewDto) {
            if (shown?.let(view::isOlderThan) == true) return
            shown = view
            if (!::scene.isInitialized) build()
            hasFinished = view.finish != null
            top.clear()
            top.child("span", "text-truncate", view.name)
            val race = view.race
            top.child("span", text = if (race == null) "${points(view.score)} points" else if (view.phase == GamePhase.PODIUM) "" else "${race.run} of ${race.toWin}")
            showLastMinute(view)
            val lobby = if (view.phase == GamePhase.LOBBY) view.name to view.headStart else null
            val key = listOf(
                view.phase, view.asking, view.finish, view.phase == GamePhase.ANSWER && view.result != null, lobby,
                race != null && view.isOver, race?.number, race?.place, race?.isWaiting,
            )
            if (key != sceneKey) {
                sceneKey = key
                refresh = {}
                keys.handler = { false }
                scene.clear()
                draw(view)
            }
            refresh(view)
        }

        private fun draw(view: PlayerViewDto) {
            val question = view.question
            val finish = view.finish
            when (view.phase) {
                GamePhase.COUNTDOWN -> view.race?.let(::countdown)
                GamePhase.RACING -> view.race?.let { racing(view, it) }
                GamePhase.SETUP -> message("Stay here for another game", "The host is choosing the questions.")
                GamePhase.LOBBY -> message(
                    "You're in, ${view.name}",
                    view.race?.let(::raceRules) ?: if (view.headStart > 0) "You begin with a head start of ${points(view.headStart)} points. Watch the big screen." else "Watch the big screen. The game will start soon.",
                )
                GamePhase.READING -> if (question != null) reading(view, question)
                GamePhase.ANSWERING -> if (question != null) answering(view, question)
                GamePhase.ANSWER -> {
                    window.scrollTo(0.0, 0.0) // they may have scrolled down to a choice
                    val next = NextIn(scene, afterAnswer(view.number, view.total), "text-center fs-5 mb-2")
                    view.result?.let { result(view, question, it) } ?: message("You're in, ${view.name}", if (view.number == view.total) "Here come the winners." else "The next question is coming.")
                    refresh = { next.set(it.remainingMs) }
                }
                GamePhase.INTERRUPTED -> message("Hold on", "That question was interrupted. The host will ask it again.")
                GamePhase.PODIUM -> if (finish != null) finished(finish) else if (view.race != null && view.isOver) noPlace(view) else message("Watch the big screen", "Here come the winners.")
            }
        }

        private fun message(title: String, detail: String) {
            scene.child("div", "tbb-play-result") {
                child("h1", "h3", title)
                child("p", "mb-0", detail)
            }
            spoken.textContent = "$title. $detail"
        }

        private fun prompt(view: PlayerViewDto, question: GameQuestionDto): HTMLElement {
            scene.child("div", "small text-muted", "${view.number} of ${view.total}. ${question.kind.askLine}")
            return scene.child("h1", "tbb-play-prompt", question.prompt) { tabIndex = -1 }
        }

        private fun reading(view: PlayerViewDto, question: GameQuestionDto) {
            prompt(view, question)
            val choicesIn = NextIn(scene, "Choices", "text-muted")
            refresh = { choicesIn.set(it.remainingMs) }
            spoken.textContent = "${question.kind.askLine} ${question.prompt}"
        }

        private fun answering(view: PlayerViewDto, question: GameQuestionDto) {
            val asking = view.asking
            val clock = GameClock(scene, totalMs = (view.remainingMs ?: 0).toInt().coerceAtLeast(1))
            val prompt = prompt(view, question)
            val status = scene.child("p", "fw-semibold mt-3") { setAttribute("role", "status") }
            val buttons = mutableListOf<HTMLButtonElement>()
            val choices = scene.child("div", "tbb-play-choices")
            scene.insertBefore(choices, status)

            fun mark(chosen: Int) {
                buttons.forEachIndexed { index, button ->
                    button.disabled = true
                    button.classList.toggle("tbb-chosen", index == chosen)
                }
                keys.handler = { false }
                status.textContent = "Your answer is ${choiceLetter(chosen)}. Waiting for the others."
            }

            val shownAt = nowMs()
            fun choose(index: Int) {
                if (tapped?.first == asking) return
                tapped = asking to index
                val elapsed = (nowMs() - shownAt).toLong()
                mark(index)
                send(asking, index, elapsed, status)
            }
            question.choices.forEachIndexed { index, choice ->
                buttons += choices.child("button", "tbb-play-choice ${choiceColor(index)}") {
                    setAttribute("type", "button")
                    choiceMark(index)
                    child("span", "tbb-choice-text", choice)
                    addEventListener("click", { choose(index) })
                } as HTMLButtonElement
            }
            keys.handler = { e ->
                val index = if (e.key.length == 1) maxOf("abcde".indexOf(e.key.lowercase()), "12345".indexOf(e.key)) else -1
                (index in question.choices.indices).also { if (it) choose(index) }
            }
            prompt.focus()
            refresh = { now ->
                now.remainingMs?.let(clock::set)
                (now.chosen ?: tapped?.takeIf { it.first == asking && tooLateFor != asking }?.second)?.let { mark(it) }
            }
        }

        private fun send(asking: Int, choice: Int, elapsedMs: Long, status: HTMLElement) = Shell.launchForPage {
            try {
                untilItLands { Session.api.answerGame(seat.code, seat.key, GameAnswerRequest(asking, choice, elapsedMs)) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ApiException) {
                // The next view says how the question went, or that the game is over.
                tooLateFor = asking
                status.textContent = "That answer came too late to count."
            }
        }

        /** The question again with its choices where they were, so that the right one is found by looking, not by reading. */
        private fun answered(prompt: String, choices: List<String>, correctChoice: Int, chosen: Int?) {
            scene.child("div", "tbb-play-prompt tbb-play-asked", prompt)
            scene.child("ol", "tbb-play-choices tbb-play-answered") {
                choices.forEachIndexed { index, choice ->
                    val isRight = index == correctChoice
                    val isTheirs = index == chosen
                    child("li", "tbb-play-choice ${choiceAnswered(index, isRight)}") {
                        choiceMark(index)
                        child("span", "tbb-choice-text", choice) {
                            val note = listOfNotNull("the right answer".takeIf { isRight }, "your answer".takeIf { isTheirs })
                            if (note.isNotEmpty()) child("span", "visually-hidden", " (${note.joinToString(", ")})")
                        }
                        if (isRight || isTheirs) verdict(isRight)
                    }
                }
            }
        }

        private fun result(view: PlayerViewDto, question: GameQuestionDto?, result: PlayerResultDto) {
            val right = result.right
            val title = when (right) {
                true -> "Right! +${points(result.points)}"
                false -> "✗ Not this time"
                null -> "No answer in time"
            }
            val ahead = view.ahead
            val standing = when (val place = view.place) {
                null -> "Your place is hidden until the podium."
                else -> "You're in ${ordinal(place)} place" + if (ahead == null) "." else ", ${points(ahead.points)} behind ${ahead.name}."
            }
            scene.child("div", "tbb-play-result tbb-play-verdict" + when (right) { true -> " tbb-play-right"; false -> " tbb-play-wrong"; null -> "" }) {
                child("h1", "h3", title)
                if (right != true) child("p", "fs-5 fw-semibold mb-0", "The answer is ${choiceLetter(result.correctChoice)}")
                child("p", "mb-0", standing)
            }
            if (question != null) answered(question.prompt, question.choices, result.correctChoice, view.chosen)
            spoken.textContent = "${title.removePrefix("✗ ")}. " + (if (right == true) "" else "The answer is ${choiceLetter(result.correctChoice)}, ${result.answer}. ") + standing
        }

        // --- a race ---------------------------------------------------------------------

        private fun raceRules(race: PlayerRaceDto) = "The first to get ${race.toWin} right in a row wins. " +
            if (race.run == 0) "A miss takes you back to 0." else "You start at ${race.run}, and a miss takes you back to ${race.run}."

        private fun countdown(race: PlayerRaceDto) {
            message("Get ready", raceRules(race))
            val number = CountDown(scene, "tbb-play-countdown")
            refresh = { now -> now.remainingMs?.let(number::set) }
        }

        private fun showLastMinute(view: PlayerViewDto) {
            val isRacing = view.phase == GamePhase.RACING
            clockBox.className = if (isRacing) "tbb-play-minute" else ""
            val left = view.remainingMs.takeIf { isRacing }
            if (left == null) {
                // A reply on its way when the minute began doesn't know about it.
                if (isRacing && clockFor == view.asking) return
                clockFor = null
                clock = null
                clockBox.clear()
                return
            }
            clockFor = view.asking
            (clock ?: GameClock(clockBox, RACE_LAST_MINUTE_MS.toInt()).also { clock = it }).set(left)
        }

        private fun racing(view: PlayerViewDto, race: PlayerRaceDto) {
            val place = race.place
            val question = view.question
            val last = race.last
            when {
                race.isWaiting -> message("You're in the next race", "This one is in its last minute.")
                place != null -> {
                    scene.track(race)
                    scene.child("div", "tbb-play-result tbb-play-right") {
                        child("h1", "h2", if (place == 1) "You win!" else "You made it! You're ${ordinal(place)}")
                        child("p", "mb-0", "That's ${race.toWin} right in a row. Watch the big screen for the podium.")
                    }
                    spoken.textContent = "You got ${race.toWin} right in a row. You're ${ordinal(place)}."
                }
                question == null -> Unit
                last?.right == false && race.pauseMs > 0 -> missed(race, last) {
                    scene.clear()
                    asking(view, race, question, after = null)
                }
                else -> asking(view, race, question, after = last?.takeIf { it.right })
            }
        }

        private fun HTMLElement.track(race: PlayerRaceDto) = StreakTrack(this, race.toWin).set(race.run, shown?.headStart ?: 0)

        private fun missed(race: PlayerRaceDto, last: RaceAnswerDto, then: () -> Unit) {
            window.scrollTo(0.0, 0.0) // they may have scrolled down to a choice
            scene.track(race)
            // The letter alone, unless the server is still on a version that doesn't send the choices.
            val miss = last.miss
            val letter = miss?.let { choiceLetter(it.correctChoice) }
            scene.child("div", "tbb-play-result tbb-play-verdict tbb-play-wrong") {
                child("h1", "h3", "✗ Back to ${race.run}")
                child("p", "fs-5 fw-semibold mb-0", "The answer is ${letter ?: last.answer.orEmpty()}")
            }
            if (miss != null) answered(last.prompt, miss.choices, miss.correctChoice, miss.chosen)
            spoken.textContent = "Back to ${race.run}. The answer is ${listOfNotNull(letter, last.answer).joinToString(", ")}."
            val key = sceneKey
            window.setTimeout({ if (scene.isOnPage && sceneKey == key) then() }, race.pauseMs.toInt())
        }

        /** Shows the player's own question. [after] is the one before, when it was right. */
        private fun asking(view: PlayerViewDto, race: PlayerRaceDto, question: GameQuestionDto, after: RaceAnswerDto?) {
            window.scrollTo(0.0, 0.0)
            scene.track(race)
            scene.child("div", "tbb-play-check", if (after == null) "" else "✓ Right!")
            scene.child("div", "small text-muted", question.kind.askLine)
            scene.child("h1", "tbb-play-prompt", question.prompt)
            val buttons = mutableListOf<HTMLButtonElement>()
            val choices = scene.child("div", "tbb-play-choices")
            val status = scene.child("p", "fw-semibold mt-3") { setAttribute("role", "status") }
            val shownAt = nowMs()
            var isSent = false
            var isRefused = false

            fun askAgain(why: String) {
                isSent = false
                isRefused = false
                buttons.forEach { it.disabled = false; it.classList.remove("tbb-chosen") }
                status.textContent = why
            }
            // The minute starts over if no server was there when it should have ended, and then the race is still on.
            refresh = { now -> if (isRefused && (now.remainingMs ?: 0) > 0) askAgain("The race is still on. Tap your answer again.") }

            fun choose(index: Int) {
                val elapsed = (nowMs() - shownAt).toLong()
                // The second half of a double tap was meant for the question before.
                if (isSent || elapsed < RACE_SETTLE_MS) return
                isSent = true
                buttons.forEachIndexed { each, button ->
                    button.disabled = true
                    button.classList.toggle("tbb-chosen", each == index)
                }
                Shell.launchForPage {
                    try {
                        show(untilItLands { Session.api.answerRace(seat.code, seat.key, RaceAnswerRequest(view.asking, race.number, index, elapsed)) })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        if (e.errorCode == "too_early") {
                            askAgain("That was too soon. Tap it again.")
                        } else {
                            // The next view says that the race is over, or that they are no longer in it.
                            isRefused = true
                            status.textContent = "That answer came too late to count."
                        }
                    }
                }
            }
            question.choices.forEachIndexed { index, choice ->
                buttons += choices.child("button", "tbb-play-choice ${choiceColor(index)}") {
                    setAttribute("type", "button")
                    choiceMark(index)
                    child("span", "tbb-choice-text", choice)
                    addEventListener("click", { choose(index) })
                } as HTMLButtonElement
            }
            keys.handler = { e ->
                val index = if (e.key.length == 1) maxOf("abcde".indexOf(e.key.lowercase()), "12345".indexOf(e.key)) else -1
                (index in question.choices.indices).also { if (it) choose(index) }
            }
            spoken.textContent = (if (after == null) "" else "Right. ") + "${race.run} of ${race.toWin}. ${question.kind.askLine} ${question.prompt}"
        }

        private fun noPlace(view: PlayerViewDto) =
            if (view.race?.isWaiting == true) message("You're in the next race", "Stay here. The host will start it.")
            else message("That's the end of the race", "You didn't get one right this time, so you have no place. Stay here for another try.")

        private fun finished(finish: PlayerFinishDto) {
            message("You finished ${ordinal(finish.place)}", "You got ${finish.right} of ${finish.asked} right.")
        }
    }
}
