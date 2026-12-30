package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import kotlin.math.round

/** What the big screen plays. [loops] is false for one that ends by itself. */
enum class GameTune(val loops: Boolean) {
    LOBBY(true), THINKING(true), DRUMROLL(false), FANFARE(false);

    /** What follows once this one has ended, so that the music never stops. */
    val next: GameTune? get() = if (this == FANFARE) LOBBY else null
}

/** The tune for a moment of the game; null only when there's no game on screen. [places] is how many places the podium shows. */
fun gameTune(phase: GamePhase, winnersShown: Boolean, places: Int): GameTune? = when (phase) {
    GamePhase.SETUP -> null
    GamePhase.LOBBY -> GameTune.LOBBY
    GamePhase.READING, GamePhase.ANSWERING, GamePhase.ANSWER, GamePhase.INTERRUPTED -> GameTune.THINKING
    GamePhase.PODIUM -> when {
        !winnersShown -> GameTune.DRUMROLL
        places > 0 -> GameTune.FANFARE
        else -> GameTune.LOBBY
    }
}

private const val QUICKENS_FOR_MS = 10_000.0
private const val QUICKEST = 1.3
private const val STEPS_PER_WHOLE = 20 // a browser may stutter if the speed changes all the time

/** How fast to play the thinking tune: as recorded at first, then faster through the last ten seconds, or the last half. */
fun thinkingSpeed(remainingMs: Long, seconds: Int): Double {
    val stretch = minOf(QUICKENS_FOR_MS, seconds * 500.0)
    val speed = 1.0 + (QUICKEST - 1.0) * (1.0 - (remainingMs / stretch).coerceIn(0.0, 1.0))
    return round(speed * STEPS_PER_WHOLE) / STEPS_PER_WHOLE
}
