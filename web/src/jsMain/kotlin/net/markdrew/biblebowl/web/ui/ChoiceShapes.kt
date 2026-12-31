package net.markdrew.biblebowl.web.ui

import net.markdrew.biblebowl.web.child
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement

/** A live game's choices, told apart by letter, shape and color, the same on the big screen as on every phone. */
private val SHAPES = listOf(
    // star, fish, crown, boat, key
    "M12 1.6l3.2 6.7 7.3.9-5.4 5 1.4 7.3-6.5-3.6-6.5 3.6 1.4-7.3-5.4-5 7.3-.9z",
    "M1.5 12C4.6 6.4 11.4 4.8 16.4 9.4L22.5 4.8v14.4l-6.1-4.6C11.4 19.2 4.6 17.6 1.5 12zM7.3 9.7a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 0 0 0-2.8z",
    "M1.8 6l5.3 4.2L12 3l4.9 7.2L22.2 6l-2.6 13.5H4.4z",
    "M11 1.8v11.4H3.8zM13 5l6.6 8.2H13zM1.6 15.2h20.8L18.9 21.6H5.1z",
    "M7.2 6.4a5.6 5.6 0 1 0 5.3 7.4h2.9v3.4h3.2v-3.4h3.6v-3.6h-9.7a5.6 5.6 0 0 0-5.3-3.8zM7.2 10.1a1.9 1.9 0 1 1 0 3.8 1.9 1.9 0 0 1 0-3.8z",
)

fun choiceLetter(index: Int): String = "${'A' + index}"

/** The class that gives a choice its color. */
fun choiceColor(index: Int): String = "tbb-choice-$index"

/** How a choice looks once the answer is out: the right one keeps its color, and the others fade. */
fun choiceAnswered(index: Int, isRight: Boolean): String = choiceColor(index) + if (isRight) "" else " tbb-choice-faded"

/** A big check on the right choice, or a cross on the one someone chose instead. */
fun Element.verdict(isRight: Boolean): HTMLElement = child("span", "tbb-verdict " + if (isRight) "tbb-verdict-right" else "tbb-verdict-wrong") {
    innerHTML = """<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="none" stroke="currentColor" stroke-width="4.5" stroke-linecap="round" stroke-linejoin="round" d="${
        if (isRight) "M5 13l4.6 4.8L19 7" else "M6.5 6.5l11 11M17.5 6.5l-11 11"
    }"/></svg>"""
}

/** The letter and shape of one choice. */
fun Element.choiceMark(index: Int): HTMLElement = child("span", "tbb-choice-mark") {
    // Fixed drawings from this file, never anyone's text.
    innerHTML = """<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" fill-rule="evenodd" d="${SHAPES[index % SHAPES.size]}"/></svg>"""
    child("span", text = choiceLetter(index))
}
