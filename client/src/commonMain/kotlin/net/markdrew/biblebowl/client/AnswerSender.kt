package net.markdrew.biblebowl.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse

private val RETRY_WAITS_MS = listOf(2_000L, 5_000L, 15_000L, 30_000L)

/**
 * Saves practice answers without making anyone wait: [add] returns at once, and [send] is called for one answer at a
 * time, in order. A lost connection or a busy server is tried again for as long as it takes. A refusal stops
 * everything and is kept in [failure], because the answers after it would be refused too.
 */
class AnswerSender(
    private val scope: CoroutineScope,
    private val send: suspend (PracticeAnswerRequest) -> PracticeAnswerResponse,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** Called after each answer is added, saved or refused, and when the connection is lost. */
    private val onChange: () -> Unit = {},
) {
    private val waiting = ArrayDeque<PracticeAnswerRequest>()
    private var running = false

    /** Answers the server hasn't confirmed. */
    val unsent: Int get() = waiting.size
    val isSaving: Boolean get() = waiting.isNotEmpty()
    val waitingAnswers: List<PracticeAnswerRequest> get() = waiting.toList()

    /** True while the last thing sent didn't get through. */
    var isOffline = false
        private set

    var failure: Throwable? = null
        private set

    /** The server's reply to the last answer saved. */
    var latest: PracticeAnswerResponse? = null
        private set

    fun add(answer: PracticeAnswerRequest) {
        waiting += answer
        onChange()
        if (running || failure != null) return
        running = true
        scope.launch {
            try {
                sendAll()
            } finally {
                running = false
            }
        }
    }

    private suspend fun sendAll() {
        var lost = 0
        while (true) {
            val answer = waiting.firstOrNull() ?: return
            try {
                latest = send(answer)
                waiting.removeFirst()
                lost = 0
                isOffline = false
                onChange()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e.isRefusal()) {
                    failure = e
                    onChange()
                    return
                }
                if (!isOffline) {
                    isOffline = true
                    onChange()
                }
                pause(RETRY_WAITS_MS[minOf(lost++, RETRY_WAITS_MS.lastIndex)])
            }
        }
    }

    /** True when sending the same thing again would get the same answer. */
    private fun Throwable.isRefusal(): Boolean = this is ApiException && status != null && status in 400..499 && status != 408 && status != 429
}
