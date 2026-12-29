package net.markdrew.biblebowl.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Staying in a game over a connection that comes and goes. */
class LiveViewTest {

    private class Done : Exception()

    /**
     * Plays [script], one step for each thing the device tries, and says what it did. A step names what's expected:
     * "live a b" is a connection that shows a and b and then drops, "refuse" one that can't be made, "ask a" a question
     * answered with a, "lost" one that isn't answered, and "over" one answered with a 404.
     */
    private fun play(vararg script: String): List<String> {
        val steps = ArrayDeque(script.toList())
        val log = mutableListOf<String>()
        fun step(vararg allowed: String): List<String> {
            val step = steps.removeFirstOrNull()?.split(' ') ?: throw Done()
            check(step[0] in allowed) { "Expected ${step[0]} but it tried ${allowed[0]}, after $log" }
            return step
        }
        val view = LiveView<String>(
            connect = { onView ->
                val step = try { step("live", "refuse") } catch (e: Done) { log += "end"; currentCoroutineContext().cancel(); throw e }
                if (step[0] == "refuse") throw IOException("refused")
                step.drop(1).forEach(onView)
            },
            poll = {
                val step = try { step("ask", "lost", "over") } catch (e: Done) { log += "end"; currentCoroutineContext().cancel(); throw e }
                when (step[0]) {
                    "lost" -> throw IOException("offline")
                    "over" -> throw ApiException("over", 404)
                    else -> step[1]
                }
            },
            pause = { log += "wait $it" },
        )
        runBlocking {
            withTimeout(5_000) {
                try {
                    kotlinx.coroutines.coroutineScope { view.run(onView = { log += it }, onOffline = { log += if (it) "offline" else "back" }) }
                } catch (e: CancellationException) {
                    if (log.lastOrNull() != "end") throw e
                }
            }
        }
        return log - "end"
    }

    @Test
    fun reconnectsAfterADrop() {
        assertEquals(listOf("a", "b", "b", "wait 1000", "c", "c", "wait 1000"), play("live a b", "ask b", "live c", "ask c"))
    }

    @Test
    fun asksOnceASecondWhenItCannotConnect() {
        val asks = Array(30) { "ask $it" }
        val expected = listOf("x", "wait 1000") + asks.flatMap { listOf(it.removePrefix("ask "), "wait 1000") } + listOf("live again")
        assertEquals(expected.dropLast(1) + "again", play("refuse", "ask x", "refuse", *asks, "live again"))
    }

    @Test
    fun saysWhenItIsOfflineAndConnectsAsSoonAsItIsBack() {
        assertEquals(
            listOf("a", "offline", "wait 1000", "wait 2000", "wait 4000", "wait 5000", "wait 5000", "back", "b", "c"),
            play("live a", "lost", "lost", "lost", "lost", "lost", "ask b", "live c"),
        )
    }

    @Test
    fun stopsWhenTheGameIsOver() {
        val log = mutableListOf<String>()
        val view = LiveView<String>(connect = { it("a") }, poll = { throw ApiException("over", 404, "game_over") }, pause = {})
        val thrown = runBlocking { assertFailsWith<ApiException> { view.run({ log += it }, { log += "offline $it" }) } }
        assertEquals("game_over", thrown.errorCode)
        assertEquals(listOf("a"), log)
    }

    @Test
    fun aBusyServerIsNotTheEnd() {
        var asked = 0
        val view = LiveView<String>(
            connect = {}, pause = {},
            poll = { throw if (asked++ < 3) ApiException("busy", if (asked == 2) 429 else 503) else ApiException("over", 404) },
        )
        runBlocking { assertFailsWith<ApiException> { view.run({}, {}) } }
        assertEquals(4, asked)
    }

    @Test
    fun anAnswerIsSentUntilItLandsOrIsRefused() {
        val waits = mutableListOf<Long>()
        fun send(vararg replies: Throwable?): String = runBlocking {
            val left = ArrayDeque(replies.toList())
            untilItLands(pause = { waits += it }) { left.removeFirst()?.let { throw it } ?: "landed" }
        }
        assertEquals("landed", send(IOException(), ApiException("busy", 503), null))
        assertEquals(listOf(500L, 1_000L), waits)
        assertFailsWith<ApiException> { send(IOException(), ApiException("too late", 409)) }
    }
}
