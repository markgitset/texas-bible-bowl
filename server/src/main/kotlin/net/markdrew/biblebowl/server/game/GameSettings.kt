package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.model.ChapterRef
import net.markdrew.biblebowl.model.VerseRange
import net.markdrew.biblebowl.model.VerseRef
import net.markdrew.biblebowl.model.bookByCode
import net.markdrew.biblebowl.server.study.practice.PracticeCatalog
import kotlin.random.Random

fun VerseRef.toDto() = VerseDto(book.name, chapter, verse)

private fun VerseDto.toVerseRef(): VerseRef? = bookByCode(bookCode)?.let { VerseRef(ChapterRef(it, chapter), verse) }

/** Null when a book doesn't exist, or it ends before it begins. */
private fun ReadingDto.toVerseRange(): VerseRange? {
    val start = from.toVerseRef() ?: return null
    val end = to.toVerseRef() ?: return null
    return if (start <= end) start..end else null
}

/** What each kind that's on may ask about; null when any of those readings makes no sense. */
private fun GameSettingsDto.readings(): Map<PracticeKind, VerseRange>? =
    kinds.filter { it.on }.associate { it.kind to (it.reading.toVerseRange() ?: return null) }

/** Questions for a game with these [settings], as many as there are up to the number asked for; null when a reading makes no sense. */
fun PracticeCatalog.chooseGame(settings: GameSettingsDto, recent: Set<String>, random: Random): List<GameQuestion>? {
    val readings = settings.readings() ?: return null
    val available = readings.mapValues { (kind, reading) -> keysIn(kind, reading) }
    val kindOf = available.flatMap { (kind, keys) -> keys.map { it to kind } }.toMap()
    val made = mutableMapOf<String, GameQuestion?>()
    val seed = random.nextLong()
    while (true) {
        // The wrong choices are drawn anew each time, so now and then a question comes out with too few and another has to do.
        val usable = available.mapValues { (_, keys) -> keys.filter { it !in made || made[it] != null } }
        val keys = chooseKeys(usable, settings.questions, recent, Random(seed))
        for (key in keys) if (key !in made) made[key] = gameQuestion(key, readings.getValue(kindOf.getValue(key)), random)
        if (keys.all { made[it] != null }) return keys.map { made.getValue(it)!! }
    }
}

/** Another question of the same kind as the one [at] that index, preferably not a [recent] one; null when there is none. */
fun PracticeCatalog.another(state: GameState, at: Int, recent: Set<String>, random: Random): GameQuestion? {
    val kind = state.questions[at].asked.kind
    val reading = state.settings.readings()?.get(kind) ?: return null
    val used = state.questions.map { it.asked.itemKey }.toSet()
    val (asked, fresh) = (keysIn(kind, reading) - used).partition { it in recent }
    return (fresh.shuffled(random) + asked.shuffled(random)).firstNotNullOfOrNull { gameQuestion(it, reading, random) }
}
