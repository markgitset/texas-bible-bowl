package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.data.GameResultLine
import net.markdrew.biblebowl.server.data.HostMemory
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.texasToday
import org.slf4j.LoggerFactory
import java.time.Clock

private val log = LoggerFactory.getLogger(GameRecords::class.java)

/** What outlives a game: how its questions went for each signed-in player, and which ones its host has now asked. */
class GameRecords(private val games: GameRepository, private val practice: PracticeRepository, private val clock: Clock) {

    /**
     * Keeps whatever ended between [before] and [after]. Only the server whose change that was may call this, and only
     * once, since recording an answer twice would count it twice.
     */
    fun keep(before: GameState, after: GameState) {
        if (after.phase == before.phase) return
        if (after.phase == GamePhase.ANSWER) keepAnswers(after)
        if (after.phase == GamePhase.PODIUM) keepGame(after)
    }

    /** Not answering is left out, since it may only mean a dropped phone. */
    private fun keepAnswers(state: GameState) {
        val today = clock.texasToday().toEpochDay().toInt()
        val asked = state.questions[state.index].asked
        for (player in state.players) {
            val answer = player.answers[state.index] ?: continue
            // A team's miss is everyone's, but there's no telling who knew a right answer.
            if (player.isTeam && answer.correct) continue
            val line = GameResultLine(asked.itemKey, asked.questionKey, answer.correct, answer.elapsedMs)
            for (member in player.members) {
                val personId = member.personId ?: continue
                alone(state) {
                    practice.recordGameAnswer(personId, state.studySet, line, member.division, today, countInTotals = !player.isTeam)
                }
            }
        }
    }

    /**
     * Keeps an answer from a race as it is given. A miss always counts for the person who made it. Anything else, and the
     * question's totals, go only by a first try, since repeats are easier.
     */
    fun keepRaceAnswer(state: GameState, player: GamePlayer, answer: RaceAnswer) {
        val isFirst = state.isFirstTry(player, answer)
        if (answer.correct && (player.isTeam || !isFirst)) return
        val asked = state.questions[answer.question].asked
        val line = GameResultLine(asked.itemKey, asked.questionKey, answer.correct, answer.elapsedMs)
        val today = clock.texasToday().toEpochDay().toInt()
        for (member in player.members) {
            val personId = member.personId ?: continue
            alone(state) {
                practice.recordGameAnswer(personId, state.studySet, line, member.division, today, countInTotals = isFirst && !player.isTeam)
            }
        }
    }

    /** Keeps one person's part, so that failing at it doesn't lose everyone else's. Not tried again, or it might count twice. */
    private fun alone(state: GameState, keep: () -> Unit) {
        try {
            keep()
        } catch (e: Exception) {
            log.error("Couldn't keep part of how game ${state.code} went", e)
        }
    }

    private fun keepGame(state: GameState) {
        if (state.isReplay) return
        for (moved in state.newShares()) {
            alone(state) { practice.moveExpectedShare(moved.personId, from = moved.before.takeIf { moved.isKept }, to = moved.after) }
        }
        if (state.isRace) return
        val memory = games.host(state.hostUserId)?.takeIf { it.studySet == state.studySet }
            ?: HostMemory(state.studySet).afterSetting(state.settings)
        games.remember(state.hostUserId, memory.afterGame(state.questions.map { it.asked.itemKey }))
    }
}
