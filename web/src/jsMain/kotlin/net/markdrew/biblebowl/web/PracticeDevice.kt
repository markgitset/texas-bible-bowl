package net.markdrew.biblebowl.web

import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import org.w3c.dom.StorageEvent

/**
 * Who is practicing in this browser. Either an account is signed in and practices as itself, or an adult has handed
 * the browser to one person: then it holds a token that opens only that person's practice, and no account is signed in.
 */
object PracticeDevice {
    private const val TOKEN_KEY = "tbb.practiceToken"
    private const val PERSON_KEY = "tbb.practicePerson"
    private val json = Json { ignoreUnknownKeys = true }

    /** Null until someone is chosen. */
    var person: PracticePersonDto? = null
        private set

    /** True when this browser opens one person's practice and nothing else. */
    val isChildDevice: Boolean get() = Session.api.practiceToken != null

    /** Set by [handTo] and shown once, on the page it leads to. */
    var justHandedOver = false

    /** Reads what an earlier visit left. */
    fun restore() {
        Session.api.practiceToken = localStorage.getItem(TOKEN_KEY)
        person = localStorage.getItem(PERSON_KEY)?.let { runCatching { json.decodeFromString<PracticePersonDto>(it) }.getOrNull() }
    }

    /** Gives this browser to one person, signing the account out of it. */
    fun handTo(res: PracticeDeviceResponse) {
        Session.signOut(redraw = false)
        localStorage.setItem(TOKEN_KEY, res.token)
        Session.api.practiceToken = res.token
        practiceAs(res.person)
        justHandedOver = true
    }

    /** Remembers who is practicing, by first name only. */
    fun practiceAs(person: PracticePersonDto) {
        this.person = person
        localStorage.setItem(PERSON_KEY, json.encodeToString(person.copy(name = person.firstName)))
    }

    /** For when the person chosen is no longer on the account, so that someone is chosen again. */
    fun forgetPerson() {
        person = null
        localStorage.removeItem(PERSON_KEY)
    }

    fun clear() {
        Session.api.practiceToken = null
        justHandedOver = false
        localStorage.removeItem(TOKEN_KEY)
        forgetPerson()
    }

    /** Another tab may hand the browser over while this one still has the account open: follow it at once. */
    fun followOtherTabs() {
        window.addEventListener("storage", { event ->
            val changed = event as StorageEvent
            if (changed.key == TOKEN_KEY && changed.newValue != Session.api.practiceToken) {
                val token = changed.newValue
                if (token != null) Session.api.signOut()
                restore()
                Session.onChange()
            }
        })
    }
}
