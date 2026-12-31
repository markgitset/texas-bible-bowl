package net.markdrew.biblebowl.server.data

import org.jetbrains.exposed.v1.core.Table

/** Mirrors of the live game tables; `V10__live_games.sql` and `V11__races.sql` explain them. */
object LiveGamesTable : Table("live_games") {
    val id = varchar("id", 36)
    val code = varchar("code", 5)
    val hostUserId = varchar("host_user_id", 36).references(UsersTable.id)
    val version = long("version")
    val state = text("state")
    val lastActiveMs = long("last_active_ms")
    override val primaryKey = PrimaryKey(id)
}

object LiveAnswersTable : Table("live_answers") {
    val gameId = varchar("game_id", 36).references(LiveGamesTable.id)
    val question = integer("question")
    val playerId = varchar("player_id", 36)
    val choice = integer("choice")
    val correct = bool("correct")
    val elapsedMs = long("elapsed_ms")
    val points = integer("points")
    override val primaryKey = PrimaryKey(gameId, question, playerId)
}

object RaceAnswersTable : Table("race_answers") {
    val gameId = varchar("game_id", 36).references(LiveGamesTable.id)
    val playerId = varchar("player_id", 36)
    val number = integer("number")
    val question = integer("question")
    val choice = integer("choice")
    val correct = bool("correct")
    val elapsedMs = long("elapsed_ms")
    val answeredAtMs = long("answered_at_ms")
    val run = integer("run")
    val best = integer("best")
    val next = integer("next")
    override val primaryKey = PrimaryKey(gameId, playerId, number)
}

object LiveSeenTable : Table("live_seen") {
    val gameId = varchar("game_id", 36).references(LiveGamesTable.id)
    val playerId = varchar("player_id", 36)
    val seenUntilMs = long("seen_until_ms")
    override val primaryKey = PrimaryKey(gameId, playerId)
}

object GameHostsTable : Table("game_hosts") {
    val userId = varchar("user_id", 36).references(UsersTable.id)
    val memory = text("memory")
    override val primaryKey = PrimaryKey(userId)
}
