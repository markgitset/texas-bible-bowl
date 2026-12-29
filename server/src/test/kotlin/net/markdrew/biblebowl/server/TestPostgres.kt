package net.markdrew.biblebowl.server

import net.markdrew.biblebowl.server.data.DatabaseFactory
import net.markdrew.biblebowl.server.data.DbSettings
import java.sql.Connection
import java.sql.DriverManager

/** The one real Postgres that the integration tests share. */
internal object TestPostgres {

    val available: Boolean by lazy {
        runCatching {
            DriverManager.getConnection(
                "jdbc:postgresql://localhost:5432/biblebowl", "biblebowl", "biblebowl-dev",
            ).close()
        }.isSuccess
    }

    // One pool for every Postgres test: every DatabaseFactory.connect() builds a fresh Hikari pool
    // (5 eager connections) that nothing ever closes, so per-test connects leak pools until
    // Postgres's connection cap — CI died with "FATAL: sorry, too many clients already".
    val db by lazy { DatabaseFactory.connect() }

    // Everything on this machine shares the one dev Postgres at :5432, so two overlapping
    // `:server:test` runs (e.g. parallel worktree sessions) interleave their per-test
    // cleanTables sweeps with each other's test bodies — the FK-violation/deadlock bursts of
    // issue #147. A session-level advisory lock serializes whole suite runs instead: the
    // first cleanTables blocks until any other run's JVM releases it (in [unlock], or by
    // exiting). Held on a dedicated connection so pool churn can't drop it early.
    private const val SUITE_LOCK_KEY = 0x7BB7E57L // "TBB TEST"
    private var suiteLockConnection: Connection? = null

    fun lock() {
        if (suiteLockConnection != null) return
        val settings = DbSettings.fromEnv()
        suiteLockConnection = DriverManager.getConnection(
            settings.jdbcUrl, settings.user, settings.password,
        ).also { conn ->
            conn.createStatement().use { statement ->
                val locked = statement.executeQuery("SELECT pg_try_advisory_lock($SUITE_LOCK_KEY)")
                    .use { it.next() && it.getBoolean(1) }
                if (!locked) {
                    println("Another run of the Postgres tests holds the suite lock — waiting for it to finish")
                    statement.execute("SELECT pg_advisory_lock($SUITE_LOCK_KEY)")
                }
            }
        }
    }

    /** Lets another run go on. The next [lock] takes the lock again. */
    fun unlock() {
        suiteLockConnection?.close() // closing the session releases the advisory lock
        suiteLockConnection = null
    }
}
