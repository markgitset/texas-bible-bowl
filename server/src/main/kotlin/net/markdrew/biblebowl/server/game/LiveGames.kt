package net.markdrew.biblebowl.server.game

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.markdrew.biblebowl.server.data.GamePulse
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.data.HOST_SCREEN
import org.slf4j.LoggerFactory
import java.time.Clock
import kotlin.coroutines.CoroutineContext

/** How often a server with a screen on a game asks whether another server has changed it. */
private const val PULSE_MS = 500L

/** How long a connected screen counts as there without being noted again, and how often it is noted. */
private const val SEEN_MS = 12_000L
private const val SEEN_AGAIN_MS = 4_000L

/** The same for a screen that asks once a second instead of staying connected. */
private const val POLLED_SEEN_MS = 5_000L

private const val IDLE_MS = 2 * 60 * 60_000L
private const val IDLE_CHECK_MS = 10 * 60_000L

/** A game as it stands, and whose screens are on it, by player id or [HOST_SCREEN]. */
class Look(val state: GameState, val connected: Set<String>)

/**
 * Runs live games. No server owns one: each server with a screen on a game keeps reading it from the database, moves it
 * on when time has made something due, and shows its own screens whatever changed. Any of them can stop at any moment.
 */
class LiveGames(
    private val games: GameRepository,
    private val records: GameRecords,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val log = LoggerFactory.getLogger(LiveGames::class.java)
    private val watches = mutableMapOf<String, Watch>()

    /** What a screen should show: the latest look, from this server's [reading]th, or nothing more once the game is over. */
    private class Shown(val look: Look?, val reading: Int, val isOver: Boolean = false)

    /** This server's screens on one game. Guarded by [watches]. */
    private class Watch {
        /** By screen, how many times it is open: a page opened again can arrive before the old one is known to be gone. */
        val screens = mutableMapOf<String, Int>()
        val shown = MutableStateFlow(Shown(null, reading = 0))
        /** How many times this server has begun to read the game. */
        var readings = 0
        /** Asks for a look now instead of at the next pulse. */
        val nudge = Channel<Unit>(Channel.CONFLATED)
        lateinit var job: Job
    }

    /**
     * The game as it changes, for as long as it is collected, which is how long [screen] counts as connected. A slow
     * screen misses the looks in between and gets the latest. Every look was read after this was called, so a player who
     * joined through another server a moment ago is in it. Ends when the game is over.
     */
    fun watch(code: String, screen: String): Flow<Look> = flow {
        val (watch, before) = enter(code, screen)
        var last: Look? = null
        try {
            emitAll(
                watch.shown.transformWhile { shown ->
                    if (shown.reading > before) shown.look?.takeIf { it !== last }?.let { last = it; emit(it) }
                    !shown.isOver
                },
            )
        } finally {
            leave(code, watch, screen)
        }
    }

    /** Also returns how many readings had begun by then. */
    private fun enter(code: String, screen: String): Pair<Watch, Int> = synchronized(watches) {
        val existing = watches[code]
        val watch = existing ?: Watch().also { watches[code] = it }
        watch.screens.merge(screen, 1, Int::plus)
        val before = watch.readings
        if (existing == null) watch.job = scope.launch { run(code, watch) } else watch.nudge.trySend(Unit)
        watch to before
    }

    private fun leave(code: String, watch: Watch, screen: String): Unit = synchronized(watches) {
        watch.screens.computeIfPresent(screen) { _, times -> (times - 1).takeIf { it > 0 } }
        if (watch.screens.isEmpty()) {
            watch.job.cancel()
            watches.remove(code, watch)
        }
    }

    private suspend fun run(code: String, watch: Watch) {
        val reader = Reader(code)
        while (true) {
            try {
                val (screens, reading) = synchronized(watches) { watch.screens.keys.toSet() to ++watch.readings }
                val look = reader.look(screens) ?: break
                watch.shown.value = Shown(look, reading)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The game is safe where it is, so carry on when the database does.
                log.warn("Couldn't read game $code", e)
            }
            withTimeoutOrNull(reader.untilNext()) { watch.nudge.receive() }
        }
        synchronized(watches) { watches.remove(code, watch) }
        watch.shown.value = Shown(look = null, watch.readings, isOver = true)
    }

    /** Follows one game, reading it whole only when something about it has moved. */
    private inner class Reader(private val code: String) {
        private var pulse: GamePulse? = null
        private var last: Look? = null
        private var noted = emptySet<String>()
        private var notedAt = 0L

        /** The game now, with [screens] connected here. The same object as last time if nothing changed; null when it's over. */
        suspend fun look(screens: Set<String>): Look? = withContext(io) {
            val now = clock.millis()
            if (!noted.containsAll(screens) || now - notedAt >= SEEN_AGAIN_MS) {
                games.seen(code, screens, now + SEEN_MS)
                noted = screens
                notedAt = now
            }
            val next = games.pulse(code) ?: return@withContext null
            val before = last
            val isSame = pulse.let { it != null && it.version == next.version && it.answers == next.answers }
            val stored = (if (isSame) before?.state else null) ?: games.byCode(code) ?: return@withContext null
            val state = moveOn(stored, next) ?: return@withContext null
            // Kept from before anything moved, so that whatever changed since is read next time.
            pulse = next
            val connected = next.seenAfter(now)
            if (before != null && before.state == state && before.connected == connected) before
            else Look(state, connected).also { last = it }
        }

        /** Until the next pulse, or sooner when the phase ends sooner. */
        fun untilNext(): Long = last?.state?.phaseEndsAt?.let { it - clock.millis() }?.takeIf { it in 1..PULSE_MS } ?: PULSE_MS
    }

    /** [state], moved on if time or the answers have made something due; null when the game is over. */
    private fun moveOn(state: GameState, pulse: GamePulse): GameState? {
        fun GameState.due() = tick(clock.millis(), pulse.seenAfter(phaseStartedAt), HOST_SCREEN in pulse.seenAfter(clock.millis()))
        if (state.due() == state) return state
        // Worked out again inside, because another server may have just done the same.
        return (apply(state.code) { GameResult.Ok(it.due()) } as GameResult.Ok?)?.state
    }

    private fun apply(code: String, rule: (GameState) -> GameResult): GameResult? {
        var before: GameState? = null
        val result = games.change(code, clock.millis()) { state ->
            before = state
            rule(state)
        }
        val was = before
        // Behind everyone's back, so that nobody waits to see the answer while fifty people's misses are saved.
        if (was != null && result is GameResult.Ok && result.state.phase != was.phase) scope.launch(io) {
            try {
                records.keep(was, result.state)
            } catch (e: Exception) {
                log.error("Couldn't keep how game $code went", e)
            }
        }
        return result
    }

    private fun nudge(code: String): Unit = synchronized(watches) { watches[code]?.nudge?.trySend(Unit) }

    /**
     * One look. The screen that [screenOf] names, if any, counts as there for a few seconds, for one that can't stay
     * connected. A game goes on even when every screen is like that. Null when there's no such game.
     */
    suspend fun look(code: String, screenOf: (GameState) -> String? = { null }): Look? = withContext(io) {
        val stored = games.byCode(code) ?: return@withContext null
        val now = clock.millis()
        screenOf(stored)?.let { games.seen(code, setOf(it), now + POLLED_SEEN_MS) }
        val pulse = games.pulse(code) ?: return@withContext null
        val state = moveOn(stored, pulse) ?: return@withContext null
        Look(state, pulse.seenAfter(now))
    }

    /** Applies [rule], and shows this server's screens at once. Null when there's no such game. */
    suspend fun change(code: String, rule: (GameState) -> GameResult): GameResult? =
        withContext(io) { apply(code, rule) }.also { nudge(code) }

    /** Takes an answer from the device whose secret is [key]. Null when there's no such game. */
    suspend fun answer(code: String, key: String, asking: Int, choice: Int, elapsedMs: Long): GameResult? = withContext(io) {
        games.answer(code, key) { state ->
            state.answer(state.players.find { it.key == key }?.id.orEmpty(), asking, choice, elapsedMs, clock.millis())
        }
    }.also { nudge(code) }

    suspend fun close(code: String) {
        withContext(io) { games.close(code) }
        nudge(code)
    }

    /** Erases games left open, now and for as long as the server runs. */
    suspend fun closeIdleGames() {
        while (true) {
            try {
                withContext(io) { games.closeIdle(clock.millis() - IDLE_MS) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Couldn't look for idle games", e)
            }
            delay(IDLE_CHECK_MS)
        }
    }
}
