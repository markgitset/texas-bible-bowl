package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.PlayerViewDto

/**
 * True when a race had already gone on from this view to what is [shown]. The reply to an answer and a live connection
 * each bring views, and either can be the slower.
 */
fun PlayerViewDto.isOlderThan(shown: PlayerViewDto): Boolean {
    val race = race ?: return false
    if (asking != shown.asking) return asking < shown.asking
    if (step != shown.step) return step < shown.step
    return race.number < (shown.race?.number ?: 0)
}

/** How far along a race is. The lobby comes last because it is the one after the race; the one before has a lower [PlayerViewDto.asking]. */
private val PlayerViewDto.step: Int
    get() = when (phase) {
        GamePhase.COUNTDOWN -> 0
        GamePhase.RACING -> 1
        GamePhase.PODIUM -> 2
        else -> 3
    }

/** "1:05". */
fun raceTime(ms: Long): String = "${ms / 60_000}:${(ms / 1_000 % 60).toString().padStart(2, '0')}"
