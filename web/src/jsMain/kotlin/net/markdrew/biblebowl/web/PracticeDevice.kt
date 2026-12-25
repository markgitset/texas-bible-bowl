package net.markdrew.biblebowl.web

import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.client.UnsentAnswers
import org.w3c.dom.StorageEvent
import kotlin.js.Date

/**
 * Who is practicing in this browser. Either an account is signed in and practices as itself, or an adult has handed
 * the browser to one person: then it holds a token that opens only that person's practice, and no account is signed in.
 */
object PracticeDevice {
    private const val TOKEN_KEY = "tbb.practiceToken"
    private const val PERSON_KEY = "tbb.practicePerson"
    private const val UNSENT_KEY = "tbb.unsentAnswers"
    private val json = Json { ignoreUnknownKeys = true }

    /** Null until someone is chosen. */
    var person: PracticePersonDto? = null
        private set

    /** True when this browser opens one person's practice and nothing else. */
    val isChildDevice: Boolean get() = Session.api.practiceToken != null

    /** The sign-in that practice requests go out with. A reply that comes back under another one is out of date. */
    val signIn: String? get() = Session.api.practiceToken ?: Session.api.token

    /** Answers still to be saved, from any page or an earlier visit. */
    val unsentAnswers = UnsentAnswers(
        read = { localStorage.getItem(UNSENT_KEY) },
        write = { if (it == null) localStorage.removeItem(UNSENT_KEY) else localStorage.setItem(UNSENT_KEY, it) },
        now = { Date.now().toLong() },
    )

    /** Sends one answer, unless this browser has gone to someone else since [signedInAs]. */
    suspend fun sendAnswer(signedInAs: String?, personId: String, sessionId: String, answer: PracticeAnswerRequest): PracticeAnswerResponse {
        if (signIn != signedInAs) throw CancellationException("someone else is practicing now")
        return Session.api.sendPracticeAnswer(personId, sessionId, answer)
    }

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
        // Back can bring a page back just as it was left, still signed in as whoever has since handed the browser over.
        window.addEventListener("pageshow", { event ->
            if (event.asDynamic().persisted == true && isOutOfDate()) window.location.reload()
        })
    }

    private fun isOutOfDate(): Boolean =
        localStorage.getItem(TOKEN_KEY) != Session.api.practiceToken || Session.savedToken != Session.api.token
}
