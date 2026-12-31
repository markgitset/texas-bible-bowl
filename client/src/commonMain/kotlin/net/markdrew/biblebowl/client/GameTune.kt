package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import kotlin.math.round

/** What the big screen plays. [lastsMs] is how long one can be heard for that doesn't repeat, a little less than its file. */
enum class GameTune(val lastsMs: Int?) {
    LOBBY(null), THINKING(null), DRUMROLL(3_000), FANFARE(4_300);

    val loops: Boolean get() = lastsMs == null

    /** What follows one that doesn't repeat, so that the music never stops. The drums reach theirs only when a place is late. */
    val next: GameTune? get() = if (loops) null else LOBBY
}

/** The tune for a moment of the game; null only when there's no game on screen. [places] is how many places the podium shows. */
fun gameTune(phase: GamePhase, winnersShown: Boolean, places: Int): GameTune? = when (phase) {
    GamePhase.SETUP -> null
    GamePhase.LOBBY -> GameTune.LOBBY
    GamePhase.READING, GamePhase.ANSWERING, GamePhase.ANSWER, GamePhase.INTERRUPTED, GamePhase.COUNTDOWN, GamePhase.RACING -> GameTune.THINKING
    GamePhase.PODIUM -> when {
        !winnersShown -> GameTune.DRUMROLL
        places > 0 -> GameTune.FANFARE
        else -> GameTune.LOBBY
    }
}

private const val QUICKENS_FOR_MS = 10_000.0
private const val QUICKEST = 1.3
private const val LAST_MINUTE_SPEED = 1.1
private const val STEPS_PER_WHOLE = 20 // a browser may stutter if the speed changes all the time

/** How fast to play the thinking tune: as recorded at first, then faster through the last ten seconds, or the last half. */
fun thinkingSpeed(remainingMs: Long, seconds: Int): Double {
    return speed(remainingMs, minOf(QUICKENS_FOR_MS, seconds * 500.0), from = 1.0)
}

/** The same for a race: as recorded until its last minute, which [remainingMs] counts down, and quicker still at the end. */
fun raceSpeed(remainingMs: Long?): Double = if (remainingMs == null) 1.0 else speed(remainingMs, QUICKENS_FOR_MS, from = LAST_MINUTE_SPEED)

private fun speed(remainingMs: Long, stretch: Double, from: Double): Double {
    val speed = from + (QUICKEST - from) * (1.0 - (remainingMs / stretch).coerceIn(0.0, 1.0))
    return round(speed * STEPS_PER_WHOLE) / STEPS_PER_WHOLE
}
