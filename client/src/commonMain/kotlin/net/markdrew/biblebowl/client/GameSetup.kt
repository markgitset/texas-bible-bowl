package net.markdrew.biblebowl.client

import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GameScope
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.VerseDto
import net.markdrew.biblebowl.api.usualScope
import net.markdrew.biblebowl.model.bookByCode

/** Headings and what happens are about whole chapters, however much of the last one was read. */
val PracticeKind.asksWholeChapters: Boolean get() = this == PracticeKind.HEADING || this == PracticeKind.WHAT_HAPPENS

/** Choosing what a live game asks about, from a season's [chapters], each given by its last verse. */
class GameSetup(val chapters: List<VerseDto>) {

    fun firstGame(): GameSettingsDto {
        val reading = ReadingDto(chapters.first().copy(verse = 1), chapters.first())
        return GameSettingsDto(
            reading, PracticeKind.entries.map { GameKindDto(it, on = it != PracticeKind.FILL_BLANK, versesFor(it, it.usualScope, reading)) },
        )
    }

    /** A first game's settings, but asking only about chapter headings. */
    private fun firstRace(): GameSettingsDto = firstGame().let { game ->
        game.copy(mode = GameMode.RACE, kinds = game.kinds.map { it.copy(on = it.kind == PracticeKind.HEADING) })
    }

    /** [saved] settings brought up to date, or those of a first game of this [mode]. This week's reading starts over when it isn't in this study set. */
    fun startingFrom(saved: GameSettingsDto?, mode: GameMode = GameMode.QUESTIONS): GameSettingsDto {
        val first = if (mode == GameMode.RACE) firstRace() else firstGame()
        if (saved == null) return first
        val isInSet = listOf(saved.reading.from, saved.reading.to).all { indexOf(it) >= 0 }
        return withReading(saved, if (isInSet) saved.reading else first.reading)
    }

    /** [settings] for this week's [reading], which each kind's own verses follow by its scope. */
    fun withReading(settings: GameSettingsDto, reading: ReadingDto): GameSettingsDto =
        settings.copy(reading = reading, kinds = settings.kinds.map { it.copy(reading = versesFor(it.kind, it.scope, reading)) })

    fun withScope(settings: GameSettingsDto, kind: PracticeKind, scope: GameScope): GameSettingsDto = settings.copy(
        kinds = settings.kinds.map { if (it.kind == kind) it.copy(scope = scope, reading = versesFor(kind, scope, settings.reading)) else it },
    )

    private fun versesFor(kind: PracticeKind, scope: GameScope, week: ReadingDto): ReadingDto {
        val first = chapters.first().copy(verse = 1)
        val verses = when (scope) {
            GameScope.WEEK -> week
            GameScope.CUMULATIVE -> week.copy(from = first)
            GameScope.ALL -> ReadingDto(first, chapters.last())
        }
        return if (kind.asksWholeChapters) ReadingDto(verses.from.copy(verse = 1), lastVerse(verses.to)) else verses
    }

    fun startingAt(reading: ReadingDto, from: VerseDto): ReadingDto =
        if (isBefore(reading.to, from)) ReadingDto(from, lastVerse(from)) else reading.copy(from = from)

    fun endingAt(reading: ReadingDto, to: VerseDto): ReadingDto =
        if (isBefore(to, reading.from)) ReadingDto(to.copy(verse = 1), to) else reading.copy(to = to)

    /** "Acts 9:1–31", or "Acts 9" when that is all of it. */
    fun label(reading: ReadingDto): String {
        val (from, to) = reading
        val isWhole = from.verse == 1 && to == lastVerse(to)
        fun VerseDto.short() = if (isWhole) "$chapter" else "$chapter:$verse"
        fun VerseDto.full() = "${bookByCode(bookCode)?.briefName ?: bookCode} ${short()}"
        return when {
            from.bookCode != to.bookCode -> "${from.full()} – ${to.full()}"
            from.chapter != to.chapter -> "${from.full()}–${to.short()}"
            isWhole || from == to -> from.full()
            else -> "${from.full()}–${to.verse}"
        }
    }

    fun lastVerse(of: VerseDto): VerseDto = chapters.first { it.isSameChapter(of) }

    private fun isBefore(a: VerseDto, b: VerseDto): Boolean =
        if (a.isSameChapter(b)) a.verse < b.verse else indexOf(a) < indexOf(b)

    private fun indexOf(verse: VerseDto) = chapters.indexOfFirst { it.isSameChapter(verse) }

    private fun VerseDto.isSameChapter(other: VerseDto) = bookCode == other.bookCode && chapter == other.chapter
}
