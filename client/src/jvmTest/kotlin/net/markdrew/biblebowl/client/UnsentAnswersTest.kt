package net.markdrew.biblebowl.client

import kotlinx.coroutines.runBlocking
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UnsentAnswersTest {

    private var saved: String? = null
    private var now = 0L
    private fun store() = UnsentAnswers(read = { saved }, write = { saved = it }, now = { now })
    private fun answer(index: Int, attempt: Int = 0, correct: Boolean = true) = PracticeAnswerRequest(index, attempt, correct, 1000)
    private val sent = mutableListOf<Pair<String, Int>>()

    private fun send(personId: String, failure: (Int) -> Throwable? = { null }) = runBlocking {
        store().send(personId) { session, answer ->
            sent += session to answer.index
            failure(answer.index)?.let { throw it }
            PracticeAnswerResponse(false, null)
        }
    }

    @Test
    fun answersOutliveThePageUntilTheyAreSaved() {
        store().keep("sam", "s1", listOf(answer(0), answer(1)))
        store().keep("sam", "s2", listOf(answer(5)))
        assertEquals(listOf(answer(0), answer(1)), store().of("s1"))
        store().keep("sam", "s1", listOf(answer(1)))
        assertEquals(listOf(answer(1)), store().of("s1"))
        store().keep("sam", "s1", emptyList())
        assertEquals(emptyList(), store().of("s1"))
        store().keep("sam", "s2", emptyList())
        assertNull(saved, "nothing is left behind")
    }

    @Test
    fun onlyOnePersonsAnswersAreSent() {
        store().keep("sam", "s1", listOf(answer(0), answer(1)))
        store().keep("ben", "b1", listOf(answer(7)))
        send("sam")
        assertEquals(listOf("s1" to 0, "s1" to 1), sent)
        assertEquals(emptyList(), store().of("s1"))
        assertEquals(listOf(answer(7)), store().of("b1"))
    }

    @Test
    fun aLostConnectionKeepsWhatHasNotArrived() {
        store().keep("sam", "s1", listOf(answer(0), answer(1), answer(2)))
        send("sam") { if (it == 1) IOException("offline") else null }
        assertEquals(listOf(answer(1), answer(2)), store().of("s1"))
        assertEquals(listOf("s1" to 0, "s1" to 1), sent)
    }

    @Test
    fun practiceThatIsOverIsForgottenAndTheNextStillSent() {
        store().keep("sam", "s1", listOf(answer(0), answer(1)))
        store().keep("sam", "s2", listOf(answer(5)))
        send("sam") { if (it == 0) ApiException("from an earlier day", 409, "session_expired") else null }
        assertEquals(listOf("s1" to 0, "s2" to 5), sent)
        assertNull(saved)
    }

    @Test
    fun beingSignedOutLosesNothing() {
        store().keep("sam", "s1", listOf(answer(0)))
        send("sam") { ApiException("Not authenticated", 401, "unauthorized") }
        assertEquals(listOf(answer(0)), store().of("s1"))
    }

    @Test
    fun oldAnswersAreForgotten() {
        store().keep("sam", "s1", listOf(answer(0)))
        now = 3 * 24 * 60 * 60 * 1000L
        assertEquals(emptyList(), store().of("s1"))
        store().keep("sam", "s2", listOf(answer(1)))
        store().keep("sam", "s2", emptyList())
        assertNull(saved)
    }

    @Test
    fun somethingUnreadableIsTreatedAsNothing() {
        saved = "not json"
        assertEquals(emptyList(), store().of("s1"))
    }

    @Test
    fun unsentAnswersCountWhenPracticeIsOpenedAgain() {
        val server = mapOf(0 to listOf(true), 1 to listOf(false))
        val unsent = listOf(answer(0), answer(1, 1), answer(2, 0, false), answer(2, 1))
        assertEquals(mapOf(0 to listOf(true), 1 to listOf(false, true), 2 to listOf(false, true)), server.withUnsent(unsent))
    }
}
