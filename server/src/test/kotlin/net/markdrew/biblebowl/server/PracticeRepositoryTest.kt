package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.data.InMemoryCongregationRepository
import net.markdrew.biblebowl.server.data.InMemoryPracticePins
import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import net.markdrew.biblebowl.server.data.InMemoryRegistrationRepository
import net.markdrew.biblebowl.server.data.InMemoryUserRepository

/** [PracticeRepositoryChecks] for the in-memory stores; `PostgresRepositoryTest` runs them on Postgres. */
class PracticeRepositoryTest : PracticeRepositoryChecks() {
    override fun practiceStores(): Stores {
        val practice = InMemoryPracticeRepository()
        val congregations = InMemoryCongregationRepository()
        val registrations = InMemoryRegistrationRepository(congregations, history = practice)
        return Stores(practice, InMemoryPracticePins(), InMemoryUserRepository(), congregations, registrations, registrations)
    }
}
