package net.markdrew.biblebowl.server.data

import org.jetbrains.exposed.v1.core.Table

/** Mirrors of the practice tables; `V8__practice.sql` explains them. */
object PracticeSettingsTable : Table("practice_settings") {
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    val studySet = varchar("study_set", 64)
    val throughChapter = varchar("through_chapter", 8).nullable()
    val retiredDay = integer("retired_day").nullable()
    override val primaryKey = PrimaryKey(personId, studySet)
}

object PracticeMemoryTable : Table("practice_memory") {
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    val studySet = varchar("study_set", 64)
    val itemKey = text("item_key")
    val level = integer("level")
    val dueDay = integer("due_day")
    override val primaryKey = PrimaryKey(personId, studySet, itemKey)
}

object PracticeSessionsTable : Table("practice_sessions") {
    val id = varchar("id", 36)
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    val studySet = varchar("study_set", 64)
    val day = integer("day")
    val chapter = varchar("chapter", 8).nullable()
    val questions = text("questions")
    val answers = text("answers")
    val completed = bool("completed").default(false)
    override val primaryKey = PrimaryKey(id)
}

object FindVerseRunsTable : Table("find_verse_runs") {
    val id = varchar("id", 36)
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    val studySet = varchar("study_set", 64)
    val day = integer("day")
    val total = integer("total")
    val right = integer("right_count")
    val elapsedMs = long("elapsed_ms")
    val savedOrder = long("saved_order").databaseGenerated()
    override val primaryKey = PrimaryKey(id)
}

/** `V9__practice_devices.sql` explains it. */
object PracticeDevicesTable : Table("practice_devices") {
    val id = varchar("id", 36)
    val userId = varchar("user_id", 36).references(UsersTable.id)
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    override val primaryKey = PrimaryKey(id)
}

/** `V10__live_games.sql` explains it. */
object GameSharesTable : Table("game_shares") {
    val personId = varchar("person_id", 36).references(PeopleTable.id)
    val share = integer("share")
    override val primaryKey = PrimaryKey(personId)
}

object QuestionStatsTable : Table("question_stats") {
    val studySet = varchar("study_set", 64)
    val questionKey = text("question_key")
    val division = varchar("division", 12)
    val asked = integer("asked").default(0)
    val right = integer("right_count").default(0)
    val totalMs = long("total_ms").default(0)
    val firstAsked = integer("first_asked").default(0)
    val firstRight = integer("first_right").default(0)
    val firstTotalMs = long("first_total_ms").default(0)
    override val primaryKey = PrimaryKey(studySet, questionKey, division)
}
