package net.markdrew.biblebowl.client

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse

/** A review can't be finished on a later day, so older answers would be refused. Two days allows for time zones. */
private const val KEEP_MS = 2 * 24 * 60 * 60 * 1000L

/**
 * Practice answers the server hasn't confirmed, kept on the device so that closing the page doesn't lose them. They
 * are kept by session, so nobody else's token can send them: the server finds a session only for whoever it belongs to.
 */
class UnsentAnswers(
    private val read: () -> String?,
    private val write: (String?) -> Unit,
    private val now: () -> Long,
) {
    /** Question and try numbers and right or wrong, but no names and no question text. */
    @Serializable
    private data class Entry(val personId: String, val sessionId: String, val savedAt: Long, val answers: List<PracticeAnswerRequest>)

    private fun entries(): List<Entry> =
        read()?.let { runCatching { json.decodeFromString<List<Entry>>(it) }.getOrNull() }.orEmpty().filter { now() - it.savedAt < KEEP_MS }

    fun of(sessionId: String): List<PracticeAnswerRequest> = entries().firstOrNull { it.sessionId == sessionId }?.answers.orEmpty()

    /** Replaces what is kept for [sessionId]. */
    fun keep(personId: String, sessionId: String, answers: List<PracticeAnswerRequest>) {
        val others = entries().filterNot { it.sessionId == sessionId }
        val all = if (answers.isEmpty()) others else others + Entry(personId, sessionId, now(), answers)
        write(all.ifEmpty { null }?.let { json.encodeToString(it) })
    }

    /** Sends what is kept for [personId]. What can't be sent now stays; what the server no longer wants is dropped. */
    suspend fun send(personId: String, send: suspend (sessionId: String, PracticeAnswerRequest) -> PracticeAnswerResponse) {
        for (entry in entries().filter { it.personId == personId }) {
            for (answer in entry.answers) {
                try {
                    send(entry.sessionId, answer)
                    keep(personId, entry.sessionId, of(entry.sessionId) - answer)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (!e.meansPracticeIsOver()) return
                    keep(personId, entry.sessionId, emptyList())
                    break
                }
            }
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** True when the server will never take answers for that session: it's finished with, or from an earlier day. */
fun Throwable.meansPracticeIsOver(): Boolean = this is ApiException && status in setOf(400, 404, 409)

/** The tries the server knows of, by question, with those it hasn't been told about yet. */
fun Map<Int, List<Boolean>>.withUnsent(answers: List<PracticeAnswerRequest>): Map<Int, List<Boolean>> =
    answers.fold(this) { tries, answer ->
        val known = tries[answer.index].orEmpty()
        if (answer.attempt == known.size) tries + (answer.index to known + answer.correct) else tries
    }
