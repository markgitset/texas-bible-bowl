package net.markdrew.biblebowl.web.ui

import kotlinx.browser.document
import kotlinx.browser.window
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.isOnPage
import net.markdrew.biblebowl.web.spinner
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import kotlin.math.ceil

/** What a live-game question of this kind is asking, shown above it. */
val PracticeKind.askLine: String
    get() = when (this) {
        PracticeKind.HEADING -> "Which chapter is this heading in?"
        PracticeKind.WHAT_HAPPENS -> "Which heading is this under?"
        PracticeKind.DETAIL -> "Which is right?"
        PracticeKind.FILL_BLANK -> "What goes in the blank?"
    }

/** "4,100". */
fun points(count: Int): String = count.toString().reversed().chunked(3).joinToString(",").reversed().replace("-,", "-")

/** "1st", "12th". */
fun ordinal(place: Int): String = "$place" + when {
    place % 100 in 11..13 -> "th"
    place % 10 == 1 -> "st"
    place % 10 == 2 -> "nd"
    place % 10 == 3 -> "rd"
    else -> "th"
}

/** A spinner that explains itself when the server turns out to have been asleep. */
fun Element.wakingSpinner() {
    val box = child("div")
    box.spinner()
    val note = box.child("p", "text-center") { setAttribute("role", "status") }
    window.setTimeout({ if (note.isOnPage) note.textContent = "Waking the server. This takes about 40 seconds." }, 3_000)
}

fun nowMs(): Double = window.performance.now()

/** A bar and a number that count down to the end of a question. */
class GameClock(parent: Element, private val totalMs: Int) {
    private val box = parent.child("div", "tbb-clock") { setAttribute("role", "timer") }
    private val bar = box.child("div", "tbb-clock-track").child("div", "tbb-clock-bar")
    private val number = box.child("div", "tbb-clock-number")
    private var endsAt = 0.0

    init {
        tick()
    }

    /** Every view says how long is left, by the server's clock. */
    fun set(remainingMs: Long) {
        endsAt = nowMs() + remainingMs
        draw()
    }

    private fun draw() {
        val left = (endsAt - nowMs()).coerceAtLeast(0.0)
        bar.style.width = "${(100 * left / totalMs).coerceAtMost(100.0)}%"
        val seconds = ceil(left / 1000).toInt()
        number.textContent = "$seconds"
        box.classList.toggle("tbb-clock-low", seconds <= 5)
    }

    private fun tick() {
        window.setTimeout({ if (box.isOnPage) { draw(); tick() } }, 100)
    }
}

/** Says how soon the game goes on by itself, and nothing while it waits for the host. */
class NextIn(parent: Element, private val what: String, classes: String) {
    private val line = parent.child("div", "tbb-next-in $classes") { setAttribute("role", "timer") }
    private var endsAt: Double? = null

    init {
        tick()
    }

    fun set(remainingMs: Long?) {
        endsAt = remainingMs?.let { nowMs() + it }
        draw()
    }

    private fun draw() {
        val seconds = endsAt?.let { ceil((it - nowMs()) / 1000).toInt().coerceAtLeast(0) }
        val text = if (seconds == null) "" else "$what in $seconds"
        if (line.textContent != text) line.textContent = text
    }

    private fun tick() {
        window.setTimeout({ if (line.isOnPage) { draw(); tick() } }, 100)
    }
}

/** Counts down with a number alone, as before a race. */
class CountDown(parent: Element, classes: String) {
    private val number = parent.child("div", classes) { setAttribute("role", "timer") }
    private var endsAt = 0.0

    init {
        tick()
    }

    fun set(remainingMs: Long) {
        endsAt = nowMs() + remainingMs
        draw()
    }

    private fun draw() {
        val text = "${ceil((endsAt - nowMs()) / 1000).toInt().coerceAtLeast(1)}"
        if (number.textContent != text) number.textContent = text
    }

    private fun tick() {
        window.setTimeout({ if (number.isOnPage) { draw(); tick() } }, 50)
    }
}

/** Someone's streak in a race: a square for each right answer it takes to win, with the head start a color of its own. */
class StreakTrack(parent: Element, toWin: Int) {
    private val track = parent.child("div", "tbb-track") { setAttribute("aria-hidden", "true") }
    private val squares = List(toWin) { track.child("span") }

    fun set(run: Int, start: Int) = squares.forEachIndexed { index, square ->
        square.className = when {
            index >= run -> ""
            index < start -> "tbb-track-start"
            else -> "tbb-track-right"
        }
    }
}

/** What comes after the answer to question [number] of [total]. */
fun afterAnswer(number: Int, total: Int): String = if (number == total) "The winners" else "Next question"

/** Makes this element's text as large as fits it, from [largest] down to [smallest], in the big screen's units. */
fun HTMLElement.fitText(largest: Double, smallest: Double) {
    var size = largest
    while (true) {
        style.fontSize = "calc(var(--u) * $size)"
        if (size <= smallest || (scrollHeight <= clientHeight + 1 && scrollWidth <= clientWidth + 1)) return
        size = (size - 0.2).coerceAtLeast(smallest)
    }
}

/** Runs [draw], which draws this element again, and puts the keyboard back on whatever had it, if that is still there. */
fun HTMLElement.keepingFocus(draw: () -> Unit) {
    val focused = (document.activeElement as? HTMLElement)?.takeIf { contains(it) }
    val selector = listOf("data-id", "data-kbd-id", "id").firstNotNullOfOrNull { name ->
        focused?.getAttribute(name)?.let { "[$name='$it']" }
    }
    draw()
    selector?.let { (querySelector(it) as? HTMLElement)?.focus() }
}

/** A few names in full; beyond that only how many more there are, so that a big tie fits. */
fun namesLine(names: List<String>, most: Int = 3): String =
    if (names.size <= most) names.joinToString(", ") else "${names.take(most - 1).joinToString(", ")} and ${names.size - most + 1} others"

/** A box over the page that keeps the keyboard inside it until it is closed, by its own buttons or Escape. */
fun openDialog(label: String, classes: String = "", fill: HTMLElement.(close: () -> Unit) -> Unit): HTMLElement {
    // On the full-screen element if there is one, or it would be behind it.
    val parent = document.asDynamic().fullscreenElement as? HTMLElement ?: document.body!!
    val dialog = parent.child("dialog", "tbb-dialog $classes") { setAttribute("aria-label", label) }
    dialog.addEventListener("close", { dialog.remove() })
    dialog.fill { dialog.asDynamic().close() }
    dialog.asDynamic().showModal() // only once it's on the page, since moving it would close it
    return dialog
}
