package net.markdrew.biblebowl.server.data

import org.slf4j.LoggerFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Erases practice for books the app has moved on from (see [PracticeRepository.eraseRetired]), once a day. It never
 * throws: practicing matters more than cleaning up, and the next day tries again.
 */
class RetiredPractice(private val practice: PracticeRepository, private val currentStudySet: () -> String) {

    private val log = LoggerFactory.getLogger(RetiredPractice::class.java)
    private val lastDay = AtomicInteger(Int.MIN_VALUE)

    fun eraseOncePerDay(today: Int) {
        if (lastDay.getAndSet(today) == today) return
        runCatching { practice.eraseRetired(currentStudySet(), today) }
            .onSuccess { if (it > 0) log.info("Erased earlier books' practice for $it people") }
            .onFailure { log.error("Couldn't erase earlier books' practice", it) }
    }
}
