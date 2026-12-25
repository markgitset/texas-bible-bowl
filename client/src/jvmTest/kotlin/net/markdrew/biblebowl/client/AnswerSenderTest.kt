package net.markdrew.biblebowl.client

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AnswerSenderTest {

    private fun answer(index: Int) = PracticeAnswerRequest(index, 0, true, 1000)

    /** A server that answers [replies] in turn, then always succeeds. */
    private class Server(vararg replies: Throwable?) {
        private val replies = ArrayDeque(replies.toList())
        val received = mutableListOf<Int>()
        fun reply(answer: PracticeAnswerRequest): PracticeAnswerResponse {
            received += answer.index
            replies.removeFirstOrNull()?.let { throw it }
            return PracticeAnswerResponse(completed = false, streak = received.size)
        }
    }

    private fun sending(server: Server, waits: MutableList<Long> = mutableListOf(), test: suspend CoroutineScope.(AnswerSender) -> Unit) =
        runBlocking { withTimeout(5_000) { test(AnswerSender(this, { server.reply(it) }, pause = { waits += it })) } }

    private suspend fun AnswerSender.finish() { while (isSaving && failure == null) yield() }

    @Test
    fun sendsEveryAnswerInOrder() {
        val server = Server()
        sending(server) { sender ->
            repeat(3) { sender.add(answer(it)) }
            assertEquals(3, sender.unsent)
            sender.finish()
            assertEquals(3, sender.latest?.streak)
        }
        assertEquals(listOf(0, 1, 2), server.received)
    }

    @Test
    fun aLostConnectionIsTriedAgainWithoutLosingOrPassingAnything() {
        val lost = IOException("offline")
        val waits = mutableListOf<Long>()
        val server = Server(lost, lost, lost, lost, lost, null, ApiException("busy", 503), null, lost)
        sending(server, waits) { sender ->
            repeat(3) { sender.add(answer(it)) }
            sender.finish()
            assertNull(sender.failure)
        }
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 1, 1, 2, 2), server.received)
        assertEquals(listOf(2, 5, 15, 30, 30, 2, 2).map { it * 1000L }, waits, "each answer starts again from a short wait")
    }

    @Test
    fun tooManyRequestsIsWorthTryingAgain() {
        val server = Server(ApiException("slow down", 429))
        sending(server) { sender -> sender.add(answer(0)); sender.finish(); assertNull(sender.failure) }
        assertEquals(listOf(0, 0), server.received)
    }

    @Test
    fun aRefusalStopsEverything() {
        val refusal = ApiException("from an earlier day", 409, "session_expired")
        val server = Server(null, refusal)
        sending(server) { sender ->
            repeat(3) { sender.add(answer(it)) }
            sender.finish()
            assertSame(refusal, sender.failure)
            sender.add(answer(3))
            repeat(5) { yield() }
            assertEquals(3, sender.unsent)
        }
        assertEquals(listOf(0, 1), server.received)
    }

    @Test
    fun answersAddedWhileOneIsOnItsWayFollowIt() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val received = mutableListOf<Int>()
        var changes = 0
        val sender = AnswerSender(this, { gate.await(); received += it.index; PracticeAnswerResponse(false, 1) }, onChange = { changes++ })
        sender.add(answer(0))
        yield()
        sender.add(answer(1))
        gate.complete(Unit)
        withTimeout(5_000) { sender.finish() }
        assertEquals(listOf(0, 1), received)
        assertEquals(4, changes, "once for each added and each saved")
    }

    @Test
    fun saysWhenTheConnectionIsLostAndWhatIsWaiting() = runBlocking {
        val seen = mutableListOf<Pair<Boolean, List<Int>>>()
        val server = Server(IOException("offline"), IOException("offline"))
        lateinit var sender: AnswerSender
        sender = AnswerSender(this, { server.reply(it) }, pause = {}, onChange = { seen += sender.isOffline to sender.waitingAnswers.map { it.index } })
        sender.add(answer(0))
        withTimeout(5_000) { sender.finish() }
        assertEquals(listOf(false to listOf(0), true to listOf(0), false to emptyList()), seen)
    }
}
