package net.markdrew.biblebowl.server.routes

import com.auth0.jwt.exceptions.JWTVerificationException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.GameDoorDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostHomeDto
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.LIVE_BEAT_MS
import net.markdrew.biblebowl.api.LiveClose
import net.markdrew.biblebowl.api.PLAYER_KEY_HEADER
import net.markdrew.biblebowl.api.PassageDto
import net.markdrew.biblebowl.api.PassageVerseDto
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.api.division
import net.markdrew.biblebowl.model.FULL_BOOK_FORMAT
import net.markdrew.biblebowl.model.StandardStudySet
import net.markdrew.biblebowl.model.StudySet
import net.markdrew.biblebowl.model.toVerseRef
import net.markdrew.biblebowl.server.clientIp
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.data.HOST_SCREEN
import net.markdrew.biblebowl.server.data.HostMemory
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.UserRecord
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.game.GameMember
import net.markdrew.biblebowl.server.game.GamePlayer
import net.markdrew.biblebowl.server.game.GameQuestion
import net.markdrew.biblebowl.server.game.GameResult
import net.markdrew.biblebowl.server.game.GameState
import net.markdrew.biblebowl.server.game.LiveGames
import net.markdrew.biblebowl.server.game.Look
import net.markdrew.biblebowl.server.game.another
import net.markdrew.biblebowl.server.game.chooseGame
import net.markdrew.biblebowl.server.game.hold
import net.markdrew.biblebowl.server.game.hostView
import net.markdrew.biblebowl.server.game.isRace
import net.markdrew.biblebowl.server.game.join
import net.markdrew.biblebowl.server.game.lastMinute
import net.markdrew.biblebowl.server.game.lock
import net.markdrew.biblebowl.server.game.newGame
import net.markdrew.biblebowl.server.game.next
import net.markdrew.biblebowl.server.game.openLobby
import net.markdrew.biblebowl.server.game.playerView
import net.markdrew.biblebowl.server.game.problem
import net.markdrew.biblebowl.server.game.raceAgain
import net.markdrew.biblebowl.server.game.remove
import net.markdrew.biblebowl.server.game.rename
import net.markdrew.biblebowl.server.game.replay
import net.markdrew.biblebowl.server.game.setAuto
import net.markdrew.biblebowl.server.game.setHeadStart
import net.markdrew.biblebowl.server.game.startingShare
import net.markdrew.biblebowl.server.game.swap
import net.markdrew.biblebowl.server.game.toDto
import net.markdrew.biblebowl.server.game.withQuestions
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.security.PRACTICE_AUTH
import net.markdrew.biblebowl.server.security.WrongCodes
import net.markdrew.biblebowl.server.security.currentUser
import net.markdrew.biblebowl.server.security.findPracticeCaller
import net.markdrew.biblebowl.server.security.isAdmin
import net.markdrew.biblebowl.server.security.mayPractice
import net.markdrew.biblebowl.server.security.person
import net.markdrew.biblebowl.server.security.personNotFound
import net.markdrew.biblebowl.server.security.requireFeatureEnabled
import net.markdrew.biblebowl.server.study.StudyDataRegistry
import net.markdrew.biblebowl.server.study.practice.PracticeCatalog
import net.markdrew.biblebowl.server.study.practice.PracticeCatalogs
import java.time.Clock
import java.util.UUID
import kotlin.random.Random

/** How long a live connection may take to say who it is. */
private const val FIRST_MESSAGE_MS = 5_000L

private val KEY_LENGTHS = 16..100

private val json = Json { encodeDefaults = true }

private val gameOver = GameResult.Refused("game_over", "That game is over")
private val noSuchGame = ApiError("no_such_game", "No open game has that code")

/** The same whether or not the code is real, so that this can't be used to find one. */
private val notInGame = ApiError("not_in_game", "This device isn't in an open game with that code")
private val noQuestions =
    ApiError("no_questions", "There's nothing to ask about that reading. Choose more verses or another kind of question.")

/**
 * Live games. A host uses their account's token. A player's device uses a key it made up when it joined, whoever is
 * holding it. Changes are ordinary requests, and a live connection only sends views; a device that can't keep one open
 * asks for the same view once a second. Nothing here logs a name.
 */
fun Route.gameRoutes(
    users: UserRepository,
    seasons: SeasonRepository,
    people: PeopleRepository,
    practice: PracticeRepository,
    games: GameRepository,
    live: LiveGames,
    study: StudyDataRegistry?,
    catalogs: PracticeCatalogs,
    jwt: JwtService,
    clock: Clock,
) {
    val wrongCodes = WrongCodes(clock)

    /**
     * The caller, if they may host; otherwise responds and returns null. With [openGame], for a request about a game that
     * must turn out to be theirs, a game opened before the setting went off can still be finished.
     */
    suspend fun RoutingContext.host(openGame: Boolean = false): UserRecord? {
        val user = currentUser(users) ?: return null
        if (!openGame && !requireFeatureEnabled(user, seasons.current().liveGameAccess != FeatureAccess.OFF, "Live games")) return null
        if (!user.adult) {
            call.respond(HttpStatusCode.Forbidden, ApiError("adults_only", "Only an adult's account can host"))
            return null
        }
        return user
    }

    suspend fun RoutingContext.catalog(set: StudySet): PracticeCatalog? = practiceCatalog(study, catalogs, set)

    /** What this host chose and asked before about this [set]. */
    fun memory(user: UserRecord, set: StudySet): HostMemory? = games.host(user.id)?.takeIf { it.studySet == set.simpleName }

    fun recent(user: UserRecord, set: StudySet): Set<String> = memory(user, set)?.recent.orEmpty().flatten().toSet()

    /** Questions for [settings], or responds and returns null. */
    suspend fun RoutingContext.choose(user: UserRecord, set: StudySet, settings: GameSettingsDto): List<GameQuestion>? {
        settings.problem()?.let {
            call.refuse(it)
            return null
        }
        val questions = (catalog(set) ?: return null).chooseGame(settings, recent(user, set), Random.Default)
        if (questions == null) {
            call.respond(HttpStatusCode.BadRequest, ApiError("bad_reading", "Choose verses that begin before they end"))
        } else if (questions.isEmpty()) {
            call.respond(HttpStatusCode.BadRequest, noQuestions)
        } else {
            return questions
        }
        return null
    }

    fun rememberSettings(user: UserRecord, set: StudySet, settings: GameSettingsDto) =
        games.remember(user.id, (memory(user, set) ?: HostMemory(set.simpleName)).afterSetting(settings))

    /** Applies [rule] if the game is [user]'s. */
    suspend fun ApplicationCall.changeAs(user: UserRecord, rule: (GameState) -> GameResult): GameResult =
        live.change(code) { if (it.hostUserId == user.id) rule(it) else gameOver } ?: gameOver

    suspend fun ApplicationCall.lookAs(user: UserRecord, screen: String? = null): Look? =
        live.look(code) { state -> screen.takeIf { state.hostUserId == user.id } }?.takeIf { it.state.hostUserId == user.id }

    suspend fun ApplicationCall.respondView(state: GameState, connected: Set<String> = emptySet()) =
        respond(state.hostView(clock.millis(), connected))

    authenticate {
        get("/games/mine") {
            val user = host(openGame = true) ?: return@get
            val open = games.codeOfGameBy(user.id)
            // A game that is open when the setting goes off can still be found, to be finished.
            if (open == null && host() == null) return@get
            val set = seasons.currentStudySet()
            val catalog = catalog(set) ?: return@get
            val memory = memory(user, set) ?: HostMemory(set.simpleName)
            call.respond(HostHomeDto(open, memory.settings, catalog.lastVerses.map { it.toDto() }, memory.race, memory.lastMode))
        }

        post("/games") {
            val user = host() ?: return@post
            val settings = call.receive<GameSettingsDto>()
            val set = seasons.currentStudySet()
            val questions = choose(user, set, settings) ?: return@post
            val empty = GameState(code = "", hostUserId = user.id, studySet = set.simpleName, settings = settings)
            when (val made = empty.withQuestions(questions, settings)) {
                is GameResult.Refused -> call.refuse(made)
                is GameResult.Ok -> {
                    val game = games.create(made.state, clock.millis())
                        ?: return@post call.refuse(GameResult.Refused("game_open", "You already have a game open"))
                    rememberSettings(user, set, settings)
                    call.respondView(game)
                }
            }
        }

        put("/games/{code}/settings") {
            val user = host() ?: return@put
            val settings = call.receive<GameSettingsDto>()
            val set = call.lookAs(user)?.state?.set() ?: return@put call.refuse(gameOver)
            val questions = choose(user, set, settings) ?: return@put
            when (val result = call.changeAs(user) { it.withQuestions(questions, settings) }) {
                is GameResult.Refused -> call.refuse(result)
                is GameResult.Ok -> {
                    rememberSettings(user, set, settings)
                    call.respondView(result.state)
                }
            }
        }

        post("/games/{code}/host") {
            val user = host(openGame = true) ?: return@post
            val command = call.receive<HostCommand>()
            if (command == HostCommand.NewGame && host() == null) return@post
            if (command is HostCommand.Swap) {
                val state = call.lookAs(user)?.state ?: return@post call.refuse(gameOver)
                val catalog = catalog(state.set()) ?: return@post
                if (state.isRace) return@post call.refuse(GameResult.Refused("not_now", "A race uses every question there is"))
                if (command.index !in state.questions.indices) {
                    return@post call.refuse(GameResult.Refused("no_such_question", "There's no such question"))
                }
                val another = catalog.another(state, command.index, recent(user, state.set()), Random.Default)
                    ?: return@post call.refuse(GameResult.Refused("nothing_else", "There are no more questions of that kind"))
                return@post call.respondTo(call.changeAs(user) { it.swap(command.index, another) })
            }
            val now = clock.millis()
            call.respondTo(
                call.changeAs(user) { game ->
                    when (command) {
                        is HostCommand.Swap -> error("handled above")
                        HostCommand.OpenLobby -> game.openLobby()
                        is HostCommand.Next -> game.next(command.phase, command.asking, now)
                        is HostCommand.Auto -> game.setAuto(command.on, now)
                        HostCommand.Hold -> game.hold()
                        is HostCommand.Lock -> game.lock(command.on)
                        is HostCommand.Rename -> game.rename(command.id, command.name)
                        is HostCommand.Remove -> game.remove(command.id)
                        is HostCommand.HeadStart -> game.setHeadStart(command.id, command.size)
                        HostCommand.Replay -> game.replay(now)
                        HostCommand.RaceAgain -> game.raceAgain()
                        is HostCommand.LastMinute -> game.lastMinute(command.asking, now)
                        HostCommand.NewGame -> game.newGame()
                    }
                },
            )
        }

        get("/games/{code}/host") {
            val user = host(openGame = true) ?: return@get
            val look = call.lookAs(user, HOST_SCREEN) ?: return@get call.refuse(gameOver)
            call.respondView(look.state, look.connected)
        }

        get("/games/{code}/passage") {
            val user = host(openGame = true) ?: return@get
            val state = call.lookAs(user)?.state ?: return@get call.refuse(gameOver)
            if (state.phase != GamePhase.ANSWER) {
                return@get call.refuse(GameResult.Refused("not_now", "The verses can be shown once the question has ended"))
            }
            val verses = (catalog(state.set()) ?: return@get).passage(state.questions[state.index].at.toVerseRef())
            call.respond(PassageDto(verses.map { PassageVerseDto(it.ref.format(FULL_BOOK_FORMAT), it.text) }))
        }

        delete("/games/{code}") {
            val user = host(openGame = true) ?: return@delete
            call.lookAs(user) ?: return@delete call.refuse(gameOver)
            live.close(call.code)
            call.respond(HttpStatusCode.NoContent)
        }
    }

    // --- players ------------------------------------------------------------------

    /** True, having responded, when this address has tried too many wrong codes. */
    suspend fun ApplicationCall.isGuessing(): Boolean = wrongCodes.isBlocked(clientIp()).also {
        if (it) respond(HttpStatusCode.TooManyRequests, ApiError("slow_down", "Too many wrong codes. Wait a minute, then try again."))
    }

    suspend fun ApplicationCall.respondWrongCode() {
        wrongCodes.add(clientIp())
        respond(HttpStatusCode.NotFound, noSuchGame)
    }

    get("/games/{code}") {
        if (call.isGuessing()) return@get
        val state = live.look(call.code)?.state ?: return@get call.respondWrongCode()
        call.respond(GameDoorDto(state.code, state.locked))
    }

    /** Who is on a device that is joining, or responds and returns null when one of them isn't the caller's to add. */
    suspend fun RoutingContext.members(request: JoinRequest): List<GameMember>? {
        if (request.members.all { it.personId == null }) return request.members.map { GameMember(it.name) }
        val caller = findPracticeCaller(users, seasons, people, practice)
        if (caller == null) {
            call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized", "Not authenticated"))
            return null
        }
        return request.members.map { member ->
            val asked = member.personId
            if (asked == null || !caller.mayPractice) return@map GameMember(member.name)
            val person = caller.person(asked, people)
            if (person == null) {
                call.respond(HttpStatusCode.NotFound, personNotFound())
                return null
            }
            val division = person.division(caller.season)
            val kept = practice.expectedShare(person.id)
            GameMember(member.name, person.id, kept ?: startingShare(division), division, isShareKept = kept != null)
        }
    }

    authenticate(null, PRACTICE_AUTH, optional = true) {
        post("/games/{code}/players") {
            if (call.isGuessing()) return@post
            val request = call.receive<JoinRequest>()
            if (request.key.length !in KEY_LENGTHS) {
                return@post call.respond(HttpStatusCode.BadRequest, ApiError("bad_key", "The key must be $KEY_LENGTHS characters long"))
            }
            request.problem()?.let { return@post call.refuse(it) }
            val player = GamePlayer(
                id = UUID.randomUUID().toString(), key = request.key, name = request.name, isTeam = request.isTeam,
                members = members(request) ?: return@post,
            )
            when (val result = live.change(call.code) { it.join(player) }) {
                null -> call.respondWrongCode()
                is GameResult.Refused -> call.refuse(result)
                is GameResult.Ok -> call.respond(result.state.viewFor(request.key, clock.millis())!!)
            }
        }
    }

    get("/games/{code}/player") {
        val key = call.request.headers[PLAYER_KEY_HEADER].orEmpty()
        val view = live.look(call.code) { it.playerWith(key)?.id }?.state?.viewFor(key, clock.millis())
        if (view == null) call.respond(HttpStatusCode.NotFound, notInGame) else call.respond(view)
    }

    post("/games/{code}/answers") {
        val key = call.request.headers[PLAYER_KEY_HEADER].orEmpty()
        val answer = call.receive<GameAnswerRequest>()
        val result = live.answer(call.code, key, answer.asking, answer.choice, answer.elapsedMs)
        if (result == null || (result as? GameResult.Refused)?.code == "not_playing") call.respond(HttpStatusCode.NotFound, notInGame)
        else call.respondTo(result)
    }

    post("/games/{code}/race/answers") {
        val key = call.request.headers[PLAYER_KEY_HEADER].orEmpty()
        when (val result = live.raceAnswer(call.code, key, call.receive<RaceAnswerRequest>())) {
            null -> call.respond(HttpStatusCode.NotFound, notInGame)
            is GameResult.Refused -> if (result.code == "not_playing") call.respond(HttpStatusCode.NotFound, notInGame) else call.refuse(result)
            is GameResult.Ok -> result.state.viewFor(key, clock.millis())?.let { call.respond(it) } ?: call.respond(HttpStatusCode.NotFound, notInGame)
        }
    }

    // --- live connections -------------------------------------------------------------

    webSocket("/games/{code}/host/live") {
        val user = firstMessage()?.let { token -> hostBy(token, users, jwt) }
        if (user == null || !user.adult) return@webSocket close(CloseReason(LiveClose.REFUSED, "Not allowed"))
        call.lookAs(user) ?: return@webSocket close(CloseReason(LiveClose.GONE, gameOver.message))
        val views = live.watch(call.code, HOST_SCREEN).map { look ->
            look.state.takeIf { it.hostUserId == user.id }?.let { it.hostView(clock.millis(), look.connected) to it.phaseEndsAt }
        }
        show(views) { it.copy(remainingMs = null) }
    }

    webSocket("/games/{code}/player/live") {
        val key = firstMessage() ?: return@webSocket close(CloseReason(LiveClose.REFUSED, "No key"))
        val player = live.look(call.code)?.state?.playerWith(key)
            ?: return@webSocket close(CloseReason(LiveClose.GONE, notInGame.message))
        // By key each time, so that a key stops working once the player is removed or has moved to another device.
        show(live.watch(call.code, player.id).map { (it.state.viewFor(key, clock.millis()) ?: return@map null) to it.state.phaseEndsAt }) {
            it.copy(remainingMs = null, race = it.race?.copy(pauseMs = 0))
        }
    }
}

private val ApplicationCall.code: String get() = parameters["code"].orEmpty()

private fun GameState.set(): StudySet = StandardStudySet.bySlug(studySet) ?: StandardStudySet.DEFAULT

private fun GameState.playerWith(key: String): GamePlayer? = players.find { it.key == key }

private fun GameState.viewFor(key: String, now: Long) = playerWith(key)?.let { playerView(it.id, now) }

private suspend fun ApplicationCall.respondTo(result: GameResult) = when (result) {
    is GameResult.Ok -> respond(HttpStatusCode.NoContent)
    is GameResult.Refused -> refuse(result)
}

private suspend fun ApplicationCall.refuse(refused: GameResult.Refused) {
    val status = when (refused.code) {
        "game_over" -> HttpStatusCode.NotFound
        "bad_settings", "bad_name", "bad_team", "too_few" -> HttpStatusCode.BadRequest
        else -> HttpStatusCode.Conflict
    }
    respond(status, ApiError(refused.code, refused.message))
}

/**
 * The token or key that a live connection begins with. A browser can't put one in this kind of request's headers, and in
 * the address it would end up in logs.
 */
private suspend fun DefaultWebSocketServerSession.firstMessage(): String? =
    withTimeoutOrNull(FIRST_MESSAGE_MS) { (incoming.receiveCatching().getOrNull() as? Frame.Text)?.readText() }

private fun hostBy(token: String, users: UserRepository, jwt: JwtService): UserRecord? = try {
    jwt.verifier.verify(token).subject?.let(users::findById)
} catch (_: JWTVerificationException) {
    null
}

/**
 * Sends [views], each with when its phase ends, for as long as this stays connected, leaving out any that is the same as
 * the last one by both [content] and that time. A null, or the end of them, means that there will never be another, and closes the connection for good.
 */
private suspend inline fun <reified V : Any> DefaultWebSocketServerSession.show(views: Flow<Pair<V, Long?>?>, crossinline content: (V) -> V) {
    val sending = launch {
        views.takeWhile { it != null }.filterNotNull().distinctUntilChangedBy { (view, endsAt) -> content(view) to endsAt }
            .collect { (view) -> send(Frame.Text(json.encodeToString(view))) }
        close(CloseReason(LiveClose.GONE, gameOver.message))
    }
    // A phone that loses its connection often isn't told. Hearing nothing at all is how it knows.
    val stillHere = launch {
        while (true) {
            delay(LIVE_BEAT_MS)
            send(Frame.Text(""))
        }
    }
    for (frame in incoming) Unit // nothing more is expected; this ends when they go
    sending.cancel()
    stillHere.cancel()
}
