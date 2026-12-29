package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.data.InMemoryGameRepository

/** [GameRepositoryChecks] for the in-memory store. */
class GameRepositoryTest : GameRepositoryChecks() {
    override fun gameStore() = Store(user = { it }, games = ::InMemoryGameRepository)
}
