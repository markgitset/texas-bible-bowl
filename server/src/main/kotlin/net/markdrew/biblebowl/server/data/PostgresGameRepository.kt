package net.markdrew.biblebowl.server.data

import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.server.game.GameAnswer
import net.markdrew.biblebowl.server.game.GamePlayer
import net.markdrew.biblebowl.server.game.GameResult
import net.markdrew.biblebowl.server.game.GameState
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.eq
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.inList
import org.jetbrains.exposed.v1.core.SqlExpressionBuilder.less
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import java.util.UUID

/** Whose answer, and to which question. */
private data class AnswerKey(val question: Int, val playerId: String)

/**
 * Games in Postgres. A change holds the game's row, and an answer shares it: answers don't wait for one another, but a
 * change waits for those under way and later ones wait for it. So no question ends with an answer half saved.
 */
class PostgresGameRepository(private val db: Database, private val newCode: () -> String = ::newGameCode) : GameRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override fun create(state: GameState, now: Long): GameState? = transaction(db) {
        repeat(CODE_TRIES) {
            if (codeOfGameBy(state.hostUserId) != null) return@transaction null
            val coded = state.copy(code = newCode())
            // Inserts nothing when the code is taken, or when the host opened another game this very moment.
            val inserted = LiveGamesTable.insertIgnore {
                it[id] = UUID.randomUUID().toString()
                it[code] = coded.code
                it[hostUserId] = state.hostUserId
                it[version] = 0
                it[LiveGamesTable.state] = coded.toJson()
                it[lastActiveMs] = now
            }.insertedCount > 0
            if (inserted) return@transaction coded
        }
        error("No free game code after $CODE_TRIES tries")
    }

    /** Without answers, which have a table of their own. */
    private fun GameState.toJson(): String = json.encodeToString(copy(players = players.map { it.copy(answers = emptyMap()) }))

    private fun gameRow(code: String, lock: ForUpdateOption? = null): ResultRow? =
        LiveGamesTable.selectAll().where { LiveGamesTable.code eq code }.let { if (lock == null) it else it.forUpdate(lock) }.singleOrNull()

    /** The game in [row], with the answers of just the players that [wanted] picks, or of everyone. */
    private fun load(row: ResultRow, wanted: ((GamePlayer) -> Boolean)? = null): GameState {
        val state = json.decodeFromString<GameState>(row[LiveGamesTable.state])
        val ofGame: Op<Boolean> = LiveAnswersTable.gameId eq row[LiveGamesTable.id]
        val answers = LiveAnswersTable.selectAll()
            .where { if (wanted == null) ofGame else ofGame and (LiveAnswersTable.playerId inList state.players.filter(wanted).map { it.id }) }
            .groupBy({ it[LiveAnswersTable.playerId] }) {
                it[LiveAnswersTable.question] to GameAnswer(
                    it[LiveAnswersTable.choice], it[LiveAnswersTable.correct], it[LiveAnswersTable.elapsedMs], it[LiveAnswersTable.points],
                )
            }
        return state.copy(players = state.players.map { it.copy(answers = answers[it.id].orEmpty().toMap()) })
    }

    override fun byCode(code: String): GameState? = transaction(db) { gameRow(code)?.let { load(it) } }

    override fun codeOfGameBy(hostUserId: String): String? = transaction(db) {
        LiveGamesTable.select(LiveGamesTable.code).where { LiveGamesTable.hostUserId eq hostUserId }.singleOrNull()?.get(LiveGamesTable.code)
    }

    override fun change(code: String, now: Long, rule: (GameState) -> GameResult): GameResult? = transaction(db) {
        val row = gameRow(code, ForUpdateOption.ForUpdate) ?: return@transaction null
        val before = load(row)
        val result = rule(before)
        if (result is GameResult.Ok && result.state != before) {
            val id = row[LiveGamesTable.id]
            LiveGamesTable.update({ LiveGamesTable.id eq id }) {
                it[state] = result.state.toJson()
                it[version] = row[version] + 1
                it[lastActiveMs] = now
            }
            saveAnswers(id, before.answersByKey(), result.state.answersByKey())
        }
        result
    }

    private fun GameState.answersByKey(): Map<AnswerKey, GameAnswer> =
        players.flatMap { player -> player.answers.map { (question, answer) -> AnswerKey(question, player.id) to answer } }.toMap()

    private fun saveAnswers(game: String, before: Map<AnswerKey, GameAnswer>, after: Map<AnswerKey, GameAnswer>) {
        (before.keys - after.keys).groupBy({ it.question }, { it.playerId }).forEach { (question, players) ->
            LiveAnswersTable.deleteWhere { (gameId eq game) and (LiveAnswersTable.question eq question) and (playerId inList players) }
        }
        insertAnswers(game, after - before.keys)
    }

    private fun insertAnswers(game: String, answers: Map<AnswerKey, GameAnswer>) {
        LiveAnswersTable.batchInsert(answers.entries, ignore = true, shouldReturnGeneratedValues = false) { (key, answer) ->
            this[LiveAnswersTable.gameId] = game
            this[LiveAnswersTable.question] = key.question
            this[LiveAnswersTable.playerId] = key.playerId
            this[LiveAnswersTable.choice] = answer.choice
            this[LiveAnswersTable.correct] = answer.correct
            this[LiveAnswersTable.elapsedMs] = answer.elapsedMs
            this[LiveAnswersTable.points] = answer.points
        }
    }

    override fun answer(code: String, key: String, rule: (GameState) -> GameResult): GameResult? = transaction(db) {
        val row = gameRow(code, ForUpdateOption.PostgreSQL.ForShare()) ?: return@transaction null
        val before = load(row) { player -> player.key == key }
        val result = rule(before)
        // The same answer sent twice at once can get this far both times; the key lets only the first in.
        if (result is GameResult.Ok) insertAnswers(row[LiveGamesTable.id], result.state.answersByKey() - before.answersByKey().keys)
        result
    }

    override fun seen(code: String, playerIds: Set<String>, until: Long): Unit = transaction(db) {
        // Shared, so that the game can't be erased between finding it and noting who is there.
        val game = gameRow(code, ForUpdateOption.PostgreSQL.ForKeyShare())?.get(LiveGamesTable.id) ?: return@transaction
        // In order, so that two servers noting the same people can't each hold a row the other needs.
        LiveSeenTable.batchUpsert(
            playerIds.sorted(), shouldReturnGeneratedValues = false, onUpdate = { it[LiveSeenTable.seenUntilMs] = until },
            where = { LiveSeenTable.seenUntilMs less until },
        ) { player ->
            this[LiveSeenTable.gameId] = game
            this[LiveSeenTable.playerId] = player
            this[LiveSeenTable.seenUntilMs] = until
        }
    }

    override fun pulse(code: String): GamePulse? = transaction(db) {
        exec(PULSE, listOf(LiveGamesTable.code.columnType to code)) { rows ->
            if (!rows.next()) null
            else GamePulse(
                version = rows.getLong(1),
                answers = rows.getInt(2),
                seenUntil = rows.getString(3).orEmpty().split(' ').filter { it.isNotEmpty() }
                    .associate { it.substringBeforeLast('=') to it.substringAfterLast('=').toLong() },
            )
        }
    }

    override fun close(code: String): Unit = transaction(db) { LiveGamesTable.deleteWhere { LiveGamesTable.code eq code } }

    override fun closeIdle(before: Long): List<String> = transaction(db) {
        val idle = LiveGamesTable.select(LiveGamesTable.code).where { LiveGamesTable.lastActiveMs less before }.map { it[LiveGamesTable.code] }
        // Asked again, in case one has just come back to life.
        idle.filter { each -> LiveGamesTable.deleteWhere { (code eq each) and (lastActiveMs less before) } > 0 }
    }

    override fun host(userId: String): HostMemory? = transaction(db) {
        GameHostsTable.selectAll().where { GameHostsTable.userId eq userId }.singleOrNull()
            ?.let { json.decodeFromString<HostMemory>(it[GameHostsTable.memory]) }
    }

    override fun remember(userId: String, memory: HostMemory): Unit = transaction(db) {
        GameHostsTable.upsert {
            it[GameHostsTable.userId] = userId
            it[GameHostsTable.memory] = json.encodeToString(memory)
        }
    }

    private companion object {
        /** One round trip, because every server with a screen on the game asks this twice a second. */
        const val PULSE = """
            SELECT version,
                (SELECT count(*) FROM live_answers WHERE game_id = live_games.id),
                (SELECT string_agg(player_id || '=' || seen_until_ms, ' ') FROM live_seen WHERE game_id = live_games.id)
            FROM live_games WHERE code = ?"""
    }
}
