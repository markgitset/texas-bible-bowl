package net.markdrew.biblebowl.generation.review

/**
 * How many days [practicedDays] (epoch days) have gone on without a real break, as of [today]. One missed day in
 * a Sunday-to-Saturday week is forgiven, though not counted; a second ends the streak. Today isn't missed
 * until it's over.
 */
fun practiceStreak(practicedDays: Set<Int>, today: Int): Int {
    val earliest = practicedDays.minOrNull() ?: return 0
    val weeksWithAMiss = mutableSetOf<Int>()
    var streak = 0
    for (day in today downTo earliest) {
        when {
            day in practicedDays -> streak++
            day == today -> {}
            !weeksWithAMiss.add(weekOf(day)) -> return streak
        }
    }
    return streak
}

/** A number that changes every Sunday. Epoch day 0 was a Thursday. */
private fun weekOf(day: Int): Int = (day + 4).floorDiv(7)
