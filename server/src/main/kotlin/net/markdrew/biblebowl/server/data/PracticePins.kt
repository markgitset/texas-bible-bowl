package net.markdrew.biblebowl.server.data

import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.eq
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.isNotNull
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.less
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

/** Wrong PINs in a row before only the account password works. */
const val MAX_PIN_FAILURES = 5

/** The PIN an adult sets on their account to switch who is practicing. Only its hash is stored. */
interface PracticePins {
    fun hasPin(userId: String): Boolean
    /** Sets or replaces the PIN and forgets earlier failures. */
    fun set(userId: String, pinHash: String)
    /**
     * The stored hash to check a try against, or null when there's no PIN or it is locked. The try is counted as a
     * failure before it is checked, so sending many at once gains nothing; call [clearFailures] if it was right.
     */
    fun takeTry(userId: String): String?
    fun clearFailures(userId: String)
}

class InMemoryPracticePins : PracticePins {
    private data class Pin(val hash: String, val failures: Int = 0)

    private val lock = Any()
    private val pins = mutableMapOf<String, Pin>()

    override fun hasPin(userId: String): Boolean = synchronized(lock) { userId in pins }

    override fun set(userId: String, pinHash: String): Unit = synchronized(lock) { pins[userId] = Pin(pinHash) }

    override fun takeTry(userId: String): String? = synchronized(lock) {
        val pin = pins[userId]?.takeIf { it.failures < MAX_PIN_FAILURES } ?: return null
        pins[userId] = pin.copy(failures = pin.failures + 1)
        pin.hash
    }

    override fun clearFailures(userId: String): Unit =
        synchronized(lock) { pins[userId]?.let { pins[userId] = it.copy(failures = 0) } }
}

class PostgresPracticePins(private val db: Database) : PracticePins {

    override fun hasPin(userId: String): Boolean = transaction(db) { hash(userId) != null }

    private fun hash(userId: String): String? = UsersTable.select(UsersTable.practicePinHash)
        .where { UsersTable.id eq userId }.singleOrNull()?.get(UsersTable.practicePinHash)

    override fun set(userId: String, pinHash: String): Unit = transaction(db) {
        UsersTable.update({ UsersTable.id eq userId }) {
            it[practicePinHash] = pinHash
            it[practicePinFailures] = 0
        }
    }

    override fun takeTry(userId: String): String? = transaction(db) {
        val counted = UsersTable.update({
            (UsersTable.id eq userId) and UsersTable.practicePinHash.isNotNull() and
                (UsersTable.practicePinFailures less MAX_PIN_FAILURES)
        }) { it.update(practicePinFailures) { practicePinFailures + 1 } }
        if (counted > 0) hash(userId) else null
    }

    override fun clearFailures(userId: String): Unit = transaction(db) {
        UsersTable.update({ UsersTable.id eq userId }) { it[practicePinFailures] = 0 }
    }
}
