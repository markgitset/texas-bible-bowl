package net.markdrew.biblebowl.web.ui

import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.Node
import org.w3c.dom.events.KeyboardEvent

/** One screen's keyboard shortcuts: give each view its [handler] as it renders. */
class ScreenKeys {
    /** The keys the current view answers to; returns true for one it used. */
    var handler: (KeyboardEvent) -> Boolean = { false }

    private var root: HTMLElement? = null

    /**
     * Listens while [screen] is on the page. One document-level listener serves the screen for its lifetime,
     * dispatching to whatever view is showing. It stands down once the screen is no longer on the page, while a
     * modifier is held, and for keys aimed at anything outside it (the navbar's links and search keep theirs).
     */
    fun listenOn(screen: HTMLElement) {
        val first = root == null
        root = screen
        if (!first) return
        document.addEventListener("keydown", { e ->
            val ke = e as KeyboardEvent
            val root = root ?: return@addEventListener
            if (ke.defaultPrevented || ke.ctrlKey || ke.metaKey || ke.altKey) return@addEventListener
            if (document.body?.contains(root) != true) return@addEventListener
            val target = ke.target as? Node
            if (target != null && target != document.body && !root.contains(target)) return@addEventListener
            if (handler(ke)) ke.preventDefault()
        })
    }
}
