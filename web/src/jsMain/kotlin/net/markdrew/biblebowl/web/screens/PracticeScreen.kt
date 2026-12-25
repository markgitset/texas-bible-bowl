package net.markdrew.biblebowl.web.screens

import kotlinx.browser.document
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.DailyState
import net.markdrew.biblebowl.api.PracticeHomeDto
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.client.ApiException
import net.markdrew.biblebowl.model.Book
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.web.PracticeDevice
import net.markdrew.biblebowl.web.Routes
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.errorLine
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.showBusy
import net.markdrew.biblebowl.web.spinner
import net.markdrew.biblebowl.web.ui.chip
import net.markdrew.biblebowl.web.ui.rovingGroup
import org.w3c.dom.HTMLElement

/** "Acts 9". */
fun ChapterRef.label(): String = "${book.briefName} $chapter"

/** The chapter this names, or null if the season's study set doesn't have it. */
fun ChapterDto.ref(): ChapterRef? =
    bookByCode(bookCode)?.let { book -> Session.studySet.chapterRefs.find { it.book == book && it.chapter == chapter } }

fun ChapterRef.toDto() = ChapterDto(book.name, chapter)

/** True while this element is still what the page shows, which a slow reply should check before drawing in it. */
val HTMLElement.isShowing: Boolean get() = document.body?.contains(this) == true

/**
 * Shows in [slot] why a practice request failed. When the reason is that this browser is no longer signed in, or the
 * person is gone, it goes where that can be put right instead; otherwise it offers to [retry].
 */
fun practiceProblem(slot: HTMLElement, e: Throwable, retry: () -> Unit) {
    val refusal = e as? ApiException
    when {
        refusal?.status == 401 -> {
            Session.signOut(redraw = false)
            Shell.redraw() // the sign-in form, since nobody is signed in now
        }
        refusal?.errorCode == "person_not_found" -> {
            PracticeDevice.forgetPerson()
            Shell.navigate(Routes.PRACTICE)
            Shell.redraw()
        }
        refusal?.errorCode == "through_needed" -> Shell.navigate(Routes.PRACTICE)
        refusal?.errorCode == "feature_disabled" -> {
            slot.clear()
            slot.child("p", "text-muted", "Practice isn't open right now — check back soon.")
        }
        else -> {
            slot.clear()
            slot.errorLine(e)
            slot.child("button", "btn btn-outline-primary btn-sm", "Try again") {
                setAttribute("type", "button")
                onClick(retry)
            }
        }
    }
}

/** Today's page for whoever is practicing: the daily review, how far they've studied, and the ways into the rest. */
object PracticeScreen {

    fun render(container: HTMLElement) {
        val person = PracticeDevice.person ?: return PracticePeopleScreen.render(container)
        load(container, person)
    }

    private fun load(container: HTMLElement, person: PracticePersonDto) {
        container.clear()
        container.spinner()
        Shell.scope.launch {
            val signedInAs = PracticeDevice.signIn
            // False once they have left, or someone else is practicing: then this reply is about the wrong person.
            fun isCurrent() = container.isShowing && PracticeDevice.signIn == signedInAs
            try {
                PracticeDevice.unsentAnswers.send(person.id) { session, answer ->
                    PracticeDevice.sendAnswer(signedInAs, person.id, session, answer)
                }
                val home = Session.api.practiceHome(person.id)
                if (!isCurrent()) return@launch
                PracticeDevice.practiceAs(home.person) // a merge or a correction may have changed them
                draw(container, home)
            } catch (e: Throwable) {
                if (isCurrent()) practiceProblem(container, e) { load(container, person) }
            }
        }
    }

    private fun draw(container: HTMLElement, home: PracticeHomeDto) {
        container.clear()
        val name = home.person.firstName
        container.child("h1", "page-title", if (home.person.isSelf) "Your practice" else "$name's practice")
        if (PracticeDevice.justHandedOver) {
            PracticeDevice.justHandedOver = false
            container.child(
                "div", "alert alert-info",
                "This device now opens only $name's practice. Your PIN switches to someone else.",
            ) { setAttribute("role", "status") }
        }

        val through = home.through?.ref()
        if (through == null) {
            chooseThrough(container, home, current = null)
        } else {
            todayCard(container, home, through)
            val slot = container.child("div", "mb-4")
            fun closed() {
                slot.clear()
                slot.child("span", text = "Studied through ")
                slot.child("strong", text = through.label())
                slot.child("button", "btn btn-link btn-sm align-baseline", "Change") {
                    setAttribute("type", "button")
                    onClick { slot.clear(); chooseThrough(slot, home, through) }
                }
            }
            closed()
            container.child("div", "d-grid gap-2 d-sm-flex mb-4") {
                link("Progress and chapters", Routes.PRACTICE_PROGRESS)
                link("Find the Verse", Routes.PRACTICE_FIND_THE_VERSE)
            }
        }

        container.child("hr")
        container.child("div", "d-flex flex-wrap gap-3 small") {
            child("a", text = "Switch person") { setAttribute("href", "#${Routes.PRACTICE_PEOPLE}") }
            if (PracticeDevice.isChildDevice) {
                child("a", text = "Sign in to your own account") { setAttribute("href", "#${Routes.SIGN_IN}") }
            }
        }
    }

    private fun HTMLElement.link(label: String, route: String) {
        child("a", "btn btn-outline-primary", label) { setAttribute("href", "#$route") }
    }

    private fun todayCard(container: HTMLElement, home: PracticeHomeDto, through: ChapterRef) {
        container.child("div", "card section-card mb-3") {
            child("div", "card-body") {
                val (title, detail, button) = when {
                    home.daily == DailyState.NOT_STARTED -> Triple(
                        "Today's review", "Up to 20 questions from ${span(through)}.", "Start",
                    )
                    home.daily == DailyState.IN_PROGRESS -> Triple(
                        "Today's review", "${home.answered} of ${home.total} answered.", "Continue",
                    )
                    home.total == 0 -> Triple("All caught up", "Nothing to review today. It still counts as a day of practice.", null)
                    else -> Triple("Done for today", "Come back tomorrow, or practice any chapter as much as you like.", null)
                }
                child("h2", "h4 card-title mt-0", title)
                child("p", "mb-2", detail)
                child(
                    "p", "tbb-gold fw-semibold mb-3",
                    if (home.streak == 0) "Practice today to start a streak." else "Streak: ${days(home.streak)}",
                )
                if (button != null) {
                    child("a", "btn btn-primary w-100", button) { setAttribute("href", "#${Routes.PRACTICE_REVIEW}") }
                }
            }
        }
    }

    /** "Acts 1–9": every chapter of the season up to [through]. */
    private fun span(through: ChapterRef): String {
        val first = Session.studySet.chapterRefs.first()
        return when {
            first == through -> through.label()
            first.book == through.book -> "${first.label()}–${through.chapter}"
            else -> "${first.label()} – ${through.label()}"
        }
    }

    /** Asks for the last chapter studied, and saves it when one is tapped. */
    private fun chooseThrough(slot: HTMLElement, home: PracticeHomeDto, current: ChapterRef?) {
        val chapters = Session.studySet.chapterRefs
        slot.child("div", "card section-card mb-4") {
            child("div", "card-body") {
                child("h2", "h5 card-title mt-0", "What's the last chapter ${if (home.person.isSelf) "you've" else "${home.person.firstName} has"} studied?")
                child("p", "text-muted small", "Reviews ask only about chapters up to that one. Move it along as you go.")
                val status = child("div")
                chapters.groupBy { it.book }.forEach { (book: Book, inBook) ->
                    if (!Session.studySet.isSingleBook) child("p", "fw-semibold small mb-1", book.briefName)
                    child("div", "d-flex flex-wrap gap-1 mb-2") {
                        inBook.forEach { ref ->
                            chip("${ref.chapter}", current != null && ref <= current) { save(this, status, home, ref) }
                        }
                        rovingGroup("through-${book.name}")
                    }
                }
            }
        }
    }

    private fun save(chips: HTMLElement, status: HTMLElement, home: PracticeHomeDto, through: ChapterRef) {
        chips.showBusy()
        status.clear()
        Shell.scope.launch {
            try {
                Session.api.setStudiedThrough(home.person.id, through.toDto())
                if (status.isShowing) Shell.redraw()
            } catch (e: Throwable) {
                if (status.isShowing) practiceProblem(status, e) { save(chips, status, home, through) }
            }
        }
    }
}

fun days(count: Int): String = if (count == 1) "1 day" else "$count days"
