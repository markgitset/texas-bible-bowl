package net.markdrew.biblebowl.web.screens

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.SetPinRequest
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.practiceProgressRoute
import net.markdrew.biblebowl.web.spinner
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLFormElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.asList

/**
 * Who is practicing. With an account signed in, it lists the account's people and adds children. On a device handed
 * to one person it first takes the PIN or the account password, and then only switches.
 */
object PracticePeopleScreen {

    fun render(container: HTMLElement) {
        container.child("h1", "page-title", "Who's practicing?")
        val body = container.child("div")
        if (PracticeDevice.isChildDevice) askSecret(body, usePassword = false) else load(body)
    }

    // --- the account -----------------------------------------------------------------------------

    private fun load(body: HTMLElement) {
        body.clear()
        body.spinner()
        Shell.scope.launch {
            try {
                val response = Session.api.practicePeople()
                if (body.isShowing) drawAccount(body, response)
            } catch (e: Throwable) {
                if (body.isShowing) practiceProblem(body, e) { load(body) }
            }
        }
    }

    private fun drawAccount(body: HTMLElement, response: PracticePeopleResponse) {
        body.clear()
        val people = response.people
        val children = people.filterNot { it.isSelf }
        if (children.isNotEmpty()) {
            body.child(
                "p", "text-muted",
                "Choosing a child hands them this device: it signs you out and opens only their practice, until " +
                    "someone enters your PIN.",
            )
        }
        people.forEach { person -> personCard(body, response, person) }
        if (Session.user?.adult == true) addForm(body)
        if (response.hasPin) {
            body.child("h2", "h5 mt-4", "Children's devices")
            val slot = body.child("div")
            fun closed() {
                slot.clear()
                slot.child("div", "d-flex flex-wrap gap-2") {
                    quiet("Change PIN") {
                        choosePin(slot, "Save PIN", onCancel = { closed() }) { closed(); slot.child("p", "small text-success mt-2 mb-0", "PIN changed.") }
                    }
                    quiet("Sign out all children's devices") {
                        val sure = window.confirm("Sign out every device you've handed to a child? Nobody's practice is lost.")
                        if (sure) attempt(slot, { Session.api.signOutPracticeDevices() }) {
                            slot.child("p", "small text-success mt-2 mb-0", "Signed out.")
                        }
                    }
                }
            }
            closed()
        }
    }

    private fun personCard(body: HTMLElement, response: PracticePeopleResponse, person: PracticePersonDto) {
        body.child("div", "card section-card mb-2") {
            child("div", "card-body py-3") {
                val name = shownName(person, response.people)
                lateinit var slot: HTMLElement
                child("div", "d-flex align-items-center justify-content-between gap-2") {
                    child("span", "fw-semibold fs-5 text-break", if (person.isSelf) "$name (you)" else name)
                    child("button", "btn btn-primary", "Practice") {
                        setAttribute("type", "button")
                        setAttribute("aria-label", "Practice as $name")
                        onClick { choose(slot, response, person) }
                    }
                }
                slot = child("div", "mt-2")
                child("div", "d-flex gap-3") {
                    child("a", "btn btn-link btn-sm p-0", "Progress") {
                        setAttribute("href", "#${practiceProgressRoute(person.id)}")
                        setAttribute("aria-label", "$name's progress")
                    }
                    minor("Erase practice", "Erase $name's practice") {
                        val sure = window.confirm(
                            "Erase everything $name has practiced? Their progress and streak start over. This can't be undone.",
                        )
                        if (sure) attempt(slot, { Session.api.erasePractice(person.id) }) {
                            slot.child("p", "small text-success mb-2", "Erased.")
                        }
                    }
                    if (!person.isSelf && !person.registered) {
                        minor("Remove", "Remove $name") {
                            val sure = window.confirm("Remove $name, and erase everything they've practiced? This can't be undone.")
                            if (sure) attempt(slot, { Session.api.removePracticePerson(person.id) }) { load(body) }
                        }
                    }
                }
            }
        }
    }

    /** First names only, unless two people share one. */
    private fun shownName(person: PracticePersonDto, people: List<PracticePersonDto>): String =
        if (people.count { it.firstName == person.firstName } > 1) person.name else person.firstName

    private fun choose(slot: HTMLElement, response: PracticePeopleResponse, person: PracticePersonDto) {
        fun handOver() = attempt(slot, { Session.api.practiceDevice(person.id) }) {
            PracticeDevice.handTo(it)
            openPractice()
        }
        when {
            person.isSelf -> { PracticeDevice.practiceAs(person); openPractice() }
            response.hasPin -> handOver()
            else -> choosePin(slot, "Hand over to ${person.firstName}", onCancel = { slot.clear() }) { slot.clear(); handOver() }
        }
    }

    /** Shows today's page, even when it is this very route that asked who's practicing. */
    private fun openPractice() {
        if (window.location.hash == "#${Routes.PRACTICE}") Shell.redraw() else Shell.navigate(Routes.PRACTICE)
    }

    private fun choosePin(slot: HTMLElement, action: String, onCancel: () -> Unit, onSaved: () -> Unit) {
        slot.clear()
        val form = slot.child("form", "border rounded p-3 mb-3") as HTMLFormElement
        form.child("p", "mb-2", "Choose a 4-digit PIN. It's how you'll switch to someone else on a child's device.")
        val pin = form.field("New PIN", "password").apply { pinInput() }
        form.buttons(action, onCancel)
        form.onSubmit({ Session.api.setPracticePin(SetPinRequest(pin.value)) }) { onSaved() }
        pin.focus()
    }

    private fun addForm(body: HTMLElement) {
        body.child("div", "card section-card mt-3") {
            child("div", "card-body") {
                child("h2", "h5 card-title mt-0", "Add a child")
                child(
                    "p", "text-muted small",
                    "The birthday sets their division. If a coach has registered them, use the same name and birthday, " +
                        "so the two are joined when you enter the coach's code.",
                )
                val form = child("form") as HTMLFormElement
                val name = form.field("Name", "text", "off").apply { maxLength = 120 }
                val birthdate = form.field("Birthday", "date", "off")
                form.buttons("Add")
                form.onSubmit({ Session.api.addPracticePerson(AddPracticePersonRequest(name.value, birthdate.value)) }) { load(body) }
            }
        }
    }

    // --- a child's device ---------------------------------------------------------------------------

    private fun askSecret(body: HTMLElement, usePassword: Boolean, notice: String? = null) {
        body.clear()
        val name = PracticeDevice.person?.firstName ?: "one person"
        body.child("p", "text-muted", "This device opens only $name's practice. An adult can switch it to someone else.")
        val form = body.child("form", "card section-card") as HTMLFormElement
        val fields = form.child("div", "card-body")
        notice?.let { fields.errorLine(it) }
        val secret: HTMLInputElement
        var newPin: HTMLInputElement? = null
        if (usePassword) {
            secret = fields.field("Account password", "password", "current-password")
            newPin = fields.field("New PIN, if you've forgotten yours (optional)", "password").apply { pinInput(); required = false }
        } else {
            secret = fields.field("PIN", "password").apply { pinInput() }
        }
        fields.buttons("Continue", onCancel = { Shell.navigate(Routes.PRACTICE) })
        fields.child("button", "btn btn-link btn-sm px-0 mt-2", if (usePassword) "Use the PIN instead" else "Use the password instead") {
            setAttribute("type", "button")
            onClick { askSecret(body, !usePassword) }
        }
        var response: PracticePeopleResponse? = null
        val proof = {
            if (usePassword) SwitchRequest(password = secret.value) else SwitchRequest(pin = secret.value)
        }
        form.onSubmit(
            { response = Session.api.practiceSwitchPeople(proof().copy(newPin = newPin?.value?.ifEmpty { null })) },
            onFailure = { e ->
                val locked = (e as? ApiException)?.errorCode == "pin_locked"
                if (locked) askSecret(body, usePassword = true, notice = e.message)
                locked
            },
        ) { drawSwitch(body, response!!, proof()) }
        secret.focus()
    }

    private fun drawSwitch(body: HTMLElement, response: PracticePeopleResponse, proof: SwitchRequest) {
        body.clear()
        val slot = body.child("div")
        response.people.forEach { person ->
            body.child("div", "d-grid mb-2") {
                child("button", "btn btn-outline-primary btn-lg text-start", shownName(person, response.people)) {
                    setAttribute("type", "button")
                    onClick {
                        val before = PracticeDevice.signIn
                        attempt(slot, {
                            val switched = Session.api.practiceSwitch(proof.copy(personId = person.id))
                            // Even if they have left this page: the token this device had no longer works.
                            if (PracticeDevice.signIn == before) {
                                PracticeDevice.handTo(switched)
                                openPractice()
                            }
                        }) {}
                    }
                }
            }
        }
        body.child("p", "text-muted small mt-3", "To add or remove someone, sign in to your account.")
        (body.querySelector("button") as? HTMLElement)?.focus()
    }

    // --- form helpers --------------------------------------------------------------------------------

    private var nextId = 0

    private fun HTMLElement.field(label: String, type: String, autocomplete: String = "off"): HTMLInputElement {
        val id = "practice-field-${nextId++}"
        lateinit var input: HTMLInputElement
        child("div", "mb-3") {
            child("label", "form-label", label) { setAttribute("for", id) }
            input = child("input", "form-control") as HTMLInputElement
            input.id = id
            input.type = type
            input.required = true
            input.setAttribute("autocomplete", autocomplete)
        }
        return input
    }

    private fun HTMLInputElement.pinInput() {
        setAttribute("inputmode", "numeric")
        setAttribute("pattern", "[0-9]{4}")
        setAttribute("title", "4 digits")
        maxLength = 4
    }

    private fun HTMLElement.buttons(submit: String, onCancel: (() -> Unit)? = null) {
        child("div", "d-flex gap-2") {
            child("button", "btn btn-primary", submit) { setAttribute("type", "submit") }
            if (onCancel != null) {
                child("button", "btn btn-outline-secondary", "Cancel") {
                    setAttribute("type", "button")
                    onClick(onCancel)
                }
            }
        }
    }

    /** A link-like button for what's seldom wanted; [description] says whose it is to someone who can't see the card. */
    private fun HTMLElement.minor(label: String, description: String, action: () -> Unit) {
        child("button", "btn btn-link btn-sm p-0 text-muted", label) {
            setAttribute("type", "button")
            setAttribute("aria-label", description)
            onClick(action)
        }
    }

    private fun HTMLElement.quiet(label: String, action: () -> Unit) {
        child("button", "btn btn-sm btn-outline-secondary", label) {
            setAttribute("type", "button")
            onClick(action)
        }
    }

    /** Runs [action] on submit, with the button off meanwhile. [onFailure] returns true for a failure it has dealt with. */
    private fun HTMLFormElement.onSubmit(
        action: suspend () -> Unit,
        onFailure: (Throwable) -> Boolean = { false },
        onDone: () -> Unit,
    ) {
        val form = this
        val status = child("div", "mt-2")
        val submit = querySelector("button[type=submit]") as HTMLButtonElement
        addEventListener("submit", { event ->
            event.preventDefault()
            if (submit.disabled) return@addEventListener
            submit.disabled = true
            status.clear()
            Shell.scope.launch {
                try {
                    action()
                    if (form.isShowing) onDone()
                } catch (e: Throwable) {
                    submit.disabled = false
                    if (form.isShowing && !onFailure(e)) report(status, e)
                }
            }
        })
    }

    /**
     * Runs [action], then [onDone], or shows in [slot] what went wrong. The page's buttons are off meanwhile, so that
     * a second choice can't overtake the first. If they leave the page first, nothing more happens.
     */
    private fun <T> attempt(slot: HTMLElement, action: suspend () -> T, onDone: (T) -> Unit) {
        slot.querySelectorAll("p").let { notes -> for (i in 0 until notes.length) (notes.item(i) as HTMLElement).remove() }
        val focused = document.activeElement as? HTMLElement
        val buttons = document.querySelectorAll("#app button:not([disabled])").asList().map { it as HTMLButtonElement }
        buttons.forEach { it.disabled = true }
        val waiting = slot.child("div", "spinner-border spinner-border-sm") {
            setAttribute("role", "status")
            setAttribute("aria-label", "Working")
        }
        fun release() {
            waiting.remove()
            buttons.forEach { it.disabled = false }
            focused?.focus()
        }
        Shell.scope.launch {
            try {
                val result = action()
                release()
                if (slot.isShowing) onDone(result)
            } catch (e: Throwable) {
                release()
                if (slot.isShowing) report(slot, e)
            }
        }
    }

    /** A plain message, except when the browser turns out to be signed out. */
    private fun report(slot: HTMLElement, e: Throwable) {
        if ((e as? ApiException)?.status == 401) practiceProblem(slot, e) {} else slot.errorLine(e)
    }
}
