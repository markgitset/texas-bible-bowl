package net.markdrew.biblebowl.server.security

import java.time.Clock

private const val MOST_A_MINUTE = 60

/**
 * Slows down anyone guessing game codes. Only wrong ones count, because a whole class shares one internet address, and
 * can mistype a few dozen between them. Past the limit an address can't try any code, since telling a right one from a
 * wrong one is what a guesser is after.
 */
class WrongCodes(private val clock: Clock) {
    private val times = mutableMapOf<String, ArrayDeque<Long>>()

    fun isBlocked(address: String): Boolean = synchronized(times) {
        forgetOld()
        times[address].orEmpty().size >= MOST_A_MINUTE
    }

    fun add(address: String): Unit = synchronized(times) {
        forgetOld()
        val mine = times.getOrPut(address) { ArrayDeque() }
        if (mine.size < MOST_A_MINUTE) mine.addLast(clock.millis())
    }

    private fun forgetOld() {
        val old = clock.millis() - 60_000
        times.values.forEach { mine -> while (mine.isNotEmpty() && mine.first() <= old) mine.removeFirst() }
        times.values.removeIf { it.isEmpty() }
    }
}
