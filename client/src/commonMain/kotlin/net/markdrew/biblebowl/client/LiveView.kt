package net.markdrew.biblebowl.client

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val ASK_EVERY_MS = 1_000L

/** How long to go on asking before trying a live connection again, for a device that can't seem to make one. */
private const val ASKS_BETWEEN_CONNECTIONS = 30

private val OFFLINE_WAITS_MS = listOf(1_000L, 2_000L, 4_000L, 5_000L)
private val RESEND_WAITS_MS = listOf(500L, 1_000L)

/**
 * What a screen in a live game shows, kept up to date for as long as it takes. A live connection shows each view as it
 * changes; when one drops or can't be made, the same view is asked for instead. Only the answer to that decides that a
 * game is over, because a connection can end for any number of reasons.
 */
class LiveView<V>(
    /** Shows views until the connection drops, by returning or by throwing. */
    private val connect: suspend (onView: (V) -> Unit) -> Unit,
    /** Gets the view as it is now. */
    private val poll: suspend () -> V,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /**
     * Runs until cancelled, or until the server says that there's nothing to show, which throws its [ApiException].
     * [onOffline] is told when the server can't be reached at all, and when it can again.
     */
    suspend fun run(onView: (V) -> Unit, onOffline: (Boolean) -> Unit): Nothing {
        var unmade = 0
        var lost = 0
        fun show(view: V) {
            if (lost > 0) onOffline(false)
            lost = 0
            onView(view)
        }
        while (true) {
            var made = false
            tryTo { connect { made = true; show(it) } }
            unmade = if (made) 0 else unmade + 1
            var asks = if (unmade < 2) 1 else ASKS_BETWEEN_CONNECTIONS
            while (asks > 0 || lost > 0) {
                val wasLost = lost > 0
                if (!tryTo { show(poll()) } && lost++ == 0) onOffline(true)
                if (wasLost && lost == 0) {
                    unmade = 0
                    break
                }
                pause(if (lost == 0) ASK_EVERY_MS else OFFLINE_WAITS_MS[minOf(lost, OFFLINE_WAITS_MS.size) - 1])
                asks--
            }
        }
    }
}

/** Sends something again and again until the server takes it. Throws only when the server refuses it. */
suspend fun <T> untilItLands(pause: suspend (Long) -> Unit = { delay(it) }, send: suspend () -> T): T {
    var tries = 0
    while (true) {
        var sent: Result<T>? = null
        if (tryTo { sent = Result.success(send()) }) return sent!!.getOrThrow()
        pause(RESEND_WAITS_MS[minOf(tries++, RESEND_WAITS_MS.lastIndex)])
    }
}

/** False when [action] failed in a way that may pass. Throws when the server refused, or when this was cancelled. */
private suspend fun tryTo(action: suspend () -> Unit): Boolean = try {
    action()
    true
} catch (e: Throwable) {
    // A connection that breaks can look like a cancellation too, so ask whether it was ours.
    currentCoroutineContext().ensureActive()
    if (e.isRefusal()) throw e
    false
}

/** True when sending the same thing again would get the same answer. */
internal fun Throwable.isRefusal(): Boolean =
    this is ApiException && status != null && status in 400..499 && status != 408 && status != 429
