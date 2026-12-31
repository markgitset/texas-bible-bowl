package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.runTestApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.GameDoorDto
import net.markdrew.biblebowl.api.GameKindDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostHomeDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.JoinMember
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.LiveClose
import net.markdrew.biblebowl.api.PLAYER_KEY_HEADER
import net.markdrew.biblebowl.api.PRACTICE_DEVICE_PERSON
import net.markdrew.biblebowl.api.PassageDto
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.api.ReadingDto
import net.markdrew.biblebowl.api.Role
import net.markdrew.biblebowl.api.VerseDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Live games over HTTP and over real live connections. Invented text. */
class GameRoutesTest {

    private val study = inventedStudyService(
        "acts",
        InventedChapter("The Long Road" to listOf("A baker walked from Joppa to Lydda.", "It was winter.")),
        InventedChapter("The Storm" to listOf("The wind reached Antioch."), "The Calm" to listOf("Everyone slept.")),
        InventedChapter("The Harvest" to listOf("The farmers of Damascus sang.")),
        InventedChapter("The Feast" to listOf("They ate until morning.")),
    )
    private val reading = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 4, 1))
    private val settings = GameSettingsDto(reading, kinds = listOf(GameKindDto(PracticeKind.HEADING, on = true, reading)))

    /** A world with a host in it. */
    private class GameWorld(val world: PracticeWorld, private val settings: GameSettingsDto) {
        val host = world.account("host@tbb.org", "Host")
        val hostToken = world.token(host)
        var code = ""

        /** Which server to ask. */
        var http: HttpClient = world.http

        suspend fun request(
            method: HttpMethod, path: String, token: String? = null, key: String? = null, body: Any? = null,
        ): HttpResponse = http.request(path) {
            this.method = method
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            key?.let { header(PLAYER_KEY_HEADER, it) }
            body?.let { setBody(it) }
        }

        suspend inline fun <reified T> HttpResponse.ok(): T = with(world) { this@ok.ok<T>() }
        suspend fun HttpResponse.done() = assertEquals(HttpStatusCode.NoContent, status)
        suspend fun HttpResponse.refused() = with(world) { this@refused.refused() }

        suspend fun tryCreate(token: String = hostToken, with: GameSettingsDto = settings) =
            request(HttpMethod.Post, "/games", token, body = with)
        suspend fun create(with: GameSettingsDto = settings) = tryCreate(with = with).ok<HostViewDto>().also { code = it.code }
        suspend fun openLobby(with: GameSettingsDto = settings) {
            create(with)
            command(HostCommand.OpenLobby).done()
        }

        suspend fun command(command: HostCommand, token: String = hostToken): HttpResponse =
            http.request("/games/$code/host") {
                method = HttpMethod.Post
                header(HttpHeaders.Authorization, "Bearer $token")
                setBody<HostCommand>(command)
            }
        suspend fun hostSees() = request(HttpMethod.Get, "/games/$code/host", hostToken).ok<HostViewDto>()
        suspend fun next() = hostSees().let { command(HostCommand.Next(it.phase, it.asking)).done() }

        fun key(name: String) = "a-long-secret-for-$name"
        suspend fun tryJoin(name: String, token: String? = null, personId: String? = null, key: String = key(name)) =
            request(HttpMethod.Post, "/games/$code/players", token, body = JoinRequest(key, name, members = listOf(JoinMember(name, personId))))
        suspend fun join(name: String, token: String? = null, personId: String? = null): PlayerViewDto =
            tryJoin(name, token, personId).ok()
        suspend fun trySees(name: String) = request(HttpMethod.Get, "/games/$code/player", key = key(name))
        suspend fun sees(name: String): PlayerViewDto = trySees(name).ok()
        suspend fun tryAnswer(name: String, choice: Int, asking: Int) =
            request(HttpMethod.Post, "/games/$code/answers", key = key(name), body = GameAnswerRequest(asking, choice, 500))
        suspend fun answer(name: String, choice: Int) = tryAnswer(name, choice, sees(name).asking).done()

        fun pass(ms: Long) {
            world.clock.now = world.clock.now.plusMillis(ms)
        }
        fun rightChoice() = assertNotNull(world.games.byCode(code)).run { assertNotNull(questions[index].asked.correctChoice) }
        fun wrongChoice() = if (rightChoice() == 0) 1 else 0

        /** From an answer or the lobby to the choices, however long the question takes to read. */
        suspend fun toChoices(vararg watching: String) {
            next()
            repeat(20) {
                if (hostSees().phase == GamePhase.ANSWERING) return
                watching.forEach { sees(it) }
                pass(1_000)
            }
            error("The choices never came")
        }

        suspend fun live(path: String, first: String?, by: HttpClient = http): Screen =
            Screen(world, by.webSocketSession("/games/$code/$path/live")).also { screen -> first?.let { screen.session.send(Frame.Text(it)) } }
        suspend fun hostLive(by: HttpClient = http) = live("host", hostToken, by)
        suspend fun playerLive(name: String, by: HttpClient = http) = live("player", key(name), by)
    }

    private class Screen(val world: PracticeWorld, val session: DefaultClientWebSocketSession) {
        /** The first view from now on that [isIt]. */
        suspend inline fun <reified T> until(crossinline isIt: (T) -> Boolean): T = withTimeout(10_000) {
            while (true) {
                val text = hear().ifEmpty { null } ?: continue
                val view = world.json.decodeFromString<T>(text)
                if (isIt(view)) return@withTimeout view
            }
            @Suppress("UNREACHABLE_CODE") error("never")
        }

        suspend fun hear(): String = (session.incoming.receive() as Frame.Text).readText()

        suspend fun closedBecause(): Short? = withTimeout(10_000) {
            for (frame in session.incoming) Unit
            session.closeReason.await()?.code
        }
    }

    private fun gameTest(liveGames: FeatureAccess = FeatureAccess.ON, test: suspend GameWorld.() -> Unit) =
        practiceTest(PracticeWorld(liveGames = liveGames), study) { GameWorld(this, settings).test() }

    // --- playing -------------------------------------------------------------------------

    @Test
    fun aGameWithoutLiveConnections() = gameTest {
        val made = create()
        assertEquals(GamePhase.SETUP, made.phase)
        assertEquals(5, made.preview.size, "one for each heading")
        command(HostCommand.OpenLobby).done()
        assertEquals(GameDoorDto(code, locked = false), request(HttpMethod.Get, "/games/$code").ok())
        assertEquals(GamePhase.LOBBY, join("Ann").phase)
        join("Ben")
        assertEquals(listOf("Ann", "Ben"), hostSees().players.map { it.name })
        assertEquals(HttpStatusCode.Conflict to "question_over", tryAnswer("Ann", 0, 1).refused())

        repeat(5) { n ->
            toChoices("Ann", "Ben")
            val asked = sees("Ann")
            assertEquals(n + 1 to 5, asked.number to asked.total)
            assertTrue(assertNotNull(asked.question).choices.size >= 2)
            answer("Ann", rightChoice())
            assertEquals(GamePhase.ANSWERING, sees("Ann").phase)
            answer("Ben", wrongChoice())
            assertEquals(true, sees("Ann").result?.right)
            assertEquals(false, sees("Ben").result?.right)
        }
        next()
        repeat(2) {
            assertNull(sees("Ann").finish)
            pass(4_000)
            hostSees()
        }
        val end = hostSees()
        assertEquals(listOf(2 to listOf("Ben"), 1 to listOf("Ann")), end.podium.map { it.place to it.names })
        assertEquals(listOf(1, 5), sees("Ann").finish?.let { listOf(it.place, it.right) })
        assertTrue(end.canReplay)
        command(HostCommand.Replay).done()
        assertEquals(0, sees("Ann").score)
    }

    @Test
    fun aGameOverLiveConnections() = gameTest {
        openLobby()
        join("Ann")
        val host = hostLive()
        val ann = playerLive("Ann")
        host.until<HostViewDto> { it.players.single().connected }
        next()
        assertEquals(emptyList(), ann.until<PlayerViewDto> { it.phase == GamePhase.READING }.question?.choices)
        pass(6_000)
        val asked = ann.until<PlayerViewDto> { it.phase == GamePhase.ANSWERING }
        assertEquals(asked.question?.choices, host.until<HostViewDto> { it.phase == GamePhase.ANSWERING }.question?.choices)
        answer("Ann", rightChoice())
        assertEquals(true, ann.until<PlayerViewDto> { it.phase == GamePhase.ANSWER }.result?.right)
        assertNotNull(host.until<HostViewDto> { it.phase == GamePhase.ANSWER }.answer)
        request(HttpMethod.Delete, "/games/$code", hostToken).done()
        assertEquals(LiveClose.GONE, ann.closedBecause())
        assertEquals(LiveClose.GONE, host.closedBecause())
    }

    @Test
    fun everyScreenHearsWhenTheCountdownToTheNextQuestionStartsAndStops() = gameTest {
        openLobby()
        join("Ann")
        val ann = playerLive("Ann")
        toChoices("Ann")
        answer("Ann", rightChoice())
        assertNull(ann.until<PlayerViewDto> { it.phase == GamePhase.ANSWER }.remainingMs)
        val host = hostLive()
        assertNull(host.until<HostViewDto> { it.phase == GamePhase.ANSWER }.remainingMs)
        command(HostCommand.Auto(true)).done()
        ann.until<PlayerViewDto> { it.remainingMs != null }
        host.until<HostViewDto> { it.remainingMs != null }
        command(HostCommand.Hold).done()
        ann.until<PlayerViewDto> { it.remainingMs == null }
        host.until<HostViewDto> { it.remainingMs == null }
    }

    @Test
    fun aGameWorksWithItsHostOnOneServerAndPlayersOnAnother() = gameTest {
        val one = http
        runTestApplication {
            val two = serve(world, study)
            openLobby()
            http = two
            join("Ann")
            val ann = playerLive("Ann", two)
            val host = hostLive(one)
            host.until<HostViewDto> { it.players.single().connected }
            http = one
            next()
            ann.until<PlayerViewDto> { it.phase == GamePhase.READING }
            pass(6_000)
            ann.until<PlayerViewDto> { it.phase == GamePhase.ANSWERING }
            http = two
            answer("Ann", rightChoice())
            host.until<HostViewDto> { it.phase == GamePhase.ANSWER }
        }
    }

    @Test
    fun joiningOnOneServerAndConnectingToAnotherWorksAtOnce() = gameTest {
        val one = http
        runTestApplication {
            val two = serve(world, study)
            openLobby()
            join("Ann")
            // The other server already shows the game, and hasn't yet heard about anyone who joins after this.
            playerLive("Ann", two).until<PlayerViewDto> { true }
            repeat(10) {
                http = one
                join("Ben$it")
                playerLive("Ben$it", two).until<PlayerViewDto> { view -> view.name == "Ben$it" }
            }
        }
    }

    @Test
    fun aRestartAsksOnlyThatQuestionAgain() = gameTest {
        openLobby()
        join("Ann")
        toChoices("Ann")
        answer("Ann", rightChoice())
        val score = sees("Ann").score
        toChoices("Ann")
        pass(60_000)
        assertEquals(GamePhase.INTERRUPTED, sees("Ann").phase)
        toChoices("Ann")
        assertEquals(listOf(2, score), sees("Ann").let { listOf(it.number, it.score) })
    }

    @Test
    fun theHostsCommandsReachTheGame() = gameTest {
        create(settings.copy(questions = 2))
        val before = hostSees().preview.map { it.prompt }
        command(HostCommand.Swap(1)).done()
        val after = hostSees().preview.map { it.prompt }
        assertEquals(before[0], after[0])
        assertFalse(after[1] in before, "$before became $after")
        assertEquals(HttpStatusCode.Conflict to "no_such_question", command(HostCommand.Swap(2)).refused())
        command(HostCommand.OpenLobby).done()
        join("Ann")
        join("Ben")
        val (ann, ben) = hostSees().players.map { it.id }
        command(HostCommand.Rename(ann, "Anna")).done()
        command(HostCommand.HeadStart(ann, HeadStartSize.LARGE)).done()
        command(HostCommand.Remove(ben)).done()
        command(HostCommand.Lock(true)).done()
        command(HostCommand.Auto(true)).done()
        val now = hostSees()
        assertEquals(listOf("Anna" to HeadStartSize.LARGE), now.players.map { it.name to it.size })
        assertTrue(now.locked && now.settings.auto)
        assertEquals(HttpStatusCode.Conflict to "locked", tryJoin("Cal").refused())
        assertEquals(HttpStatusCode.Conflict to "not_now", command(HostCommand.Hold).refused())
        command(HostCommand.NewGame).done()
        assertEquals(GamePhase.SETUP, hostSees().phase)
        val fewer = request(HttpMethod.Put, "/games/$code/settings", hostToken, body = settings.copy(questions = 1)).ok<HostViewDto>()
        assertEquals(1, fewer.preview.size)
    }

    @Test
    fun aQuestionWithNoOtherOfItsKindCannotBeSwapped() = gameTest {
        create()
        assertEquals(HttpStatusCode.Conflict to "nothing_else", command(HostCommand.Swap(0)).refused())
    }

    @Test
    fun thePassageWaitsForTheAnswer() = gameTest {
        openLobby()
        join("Ann")
        suspend fun passage(token: String? = hostToken) = request(HttpMethod.Get, "/games/$code/passage", token)
        toChoices("Ann")
        assertEquals(HttpStatusCode.Conflict to "not_now", passage().refused())
        answer("Ann", rightChoice())
        assertEquals(GamePhase.ANSWER, sees("Ann").phase)
        val verses = passage().ok<PassageDto>().verses
        assertTrue(verses.isNotEmpty() && verses.first().reference.startsWith("Acts "), "$verses")
        assertEquals(HttpStatusCode.Unauthorized, passage(token = null).status)
    }

    // --- who may host ----------------------------------------------------------------

    @Test
    fun offMeansOffExceptForAdministrators() = gameTest(liveGames = FeatureAccess.OFF) {
        assertEquals(HttpStatusCode.Forbidden to "feature_disabled", tryCreate().refused())
        code = "12345"
        assertEquals(LiveClose.GONE, live("host", hostToken).closedBecause())
        val admin = world.token(world.account("admin@tbb.org", "Admin", Role.ADMIN))
        code = tryCreate(admin).ok<HostViewDto>().code
        command(HostCommand.OpenLobby, admin).done()
        join("Guest")
    }

    @Test
    fun aGameOpenWhenTheSettingGoesOffCanBeFinishedAndClosed() = gameTest {
        openLobby()
        join("Ann")
        world.seasons.update(world.seasons.current().copy(liveGameAccess = FeatureAccess.OFF))
        toChoices("Ann")
        answer("Ann", rightChoice())
        hostLive().until<HostViewDto> { it.phase == GamePhase.ANSWER }
        assertEquals("feature_disabled", request(HttpMethod.Put, "/games/$code/settings", hostToken, body = settings).refused().second)
        request(HttpMethod.Delete, "/games/$code", hostToken).done()
        assertEquals("feature_disabled", tryCreate().refused().second)
    }

    @Test
    fun aHostFindsTheirOpenGameAfterTheSettingGoesOff() = gameTest {
        openLobby()
        world.seasons.update(world.seasons.current().copy(liveGameAccess = FeatureAccess.OFF))
        suspend fun home() = request(HttpMethod.Get, "/games/mine", hostToken)
        assertEquals(code, home().ok<HostHomeDto>().openCode)
        assertEquals(HttpStatusCode.Forbidden to "feature_disabled", command(HostCommand.NewGame).refused(), "finished, but not started over")
        request(HttpMethod.Delete, "/games/$code", hostToken).done()
        assertEquals("feature_disabled", home().refused().second)
    }

    @Test
    fun aYoungAccountCannotHost() = gameTest {
        val young = world.token(world.account("teen@tbb.org", "Teen", adult = false))
        assertEquals(HttpStatusCode.Forbidden to "adults_only", tryCreate(young).refused())
    }

    @Test
    fun onlyItsHostCanRunAGame() = gameTest {
        openLobby()
        join("Ann")
        val other = world.token(world.account("other@tbb.org", "Other"))
        val notFound = HttpStatusCode.NotFound to "game_over"
        assertEquals(notFound, command(HostCommand.Lock(true), other).refused())
        assertEquals(notFound, request(HttpMethod.Get, "/games/$code/host", other).refused())
        assertEquals(notFound, request(HttpMethod.Put, "/games/$code/settings", other, body = settings).refused())
        assertEquals(notFound, request(HttpMethod.Get, "/games/$code/passage", other).refused())
        assertEquals(notFound, request(HttpMethod.Delete, "/games/$code", other).refused())
        assertEquals(HttpStatusCode.Unauthorized, command(HostCommand.Lock(true), key("Ann")).status)
        assertEquals(LiveClose.GONE, live("host", other).closedBecause())
        assertEquals(LiveClose.REFUSED, live("host", key("Ann")).closedBecause())
        assertFalse(hostSees().locked)
    }

    @Test
    fun oneOpenGameAtATimeAndItsSettingsAreRemembered() = gameTest {
        suspend fun home() = request(HttpMethod.Get, "/games/mine", hostToken).ok<HostHomeDto>()
        val chapters = listOf(VerseDto("ACT", 1, 2), VerseDto("ACT", 2, 2), VerseDto("ACT", 3, 1), VerseDto("ACT", 4, 1))
        assertEquals(HostHomeDto(null, null, chapters), home())
        create()
        assertEquals(HttpStatusCode.Conflict to "game_open", tryCreate().refused())
        assertEquals(HostHomeDto(code, settings, chapters), home())
        request(HttpMethod.Delete, "/games/$code", hostToken).done()
        assertEquals(null to settings, home().let { it.openCode to it.settings })
    }

    // --- races ----------------------------------------------------------------------------

    private val race = settings.copy(mode = GameMode.RACE, toWin = 5)

    private suspend fun GameWorld.tryRace(name: String, right: Boolean, number: Int): HttpResponse {
        val state = assertNotNull(world.games.byCode(code))
        val question = assertNotNull(sees(name).question)
        val asked = state.questions.single { it.asked.prompt == question.prompt }.asked
        val choice = if (right) assertNotNull(asked.correctChoice) else asked.choices.indices.first { it != asked.correctChoice }
        return request(HttpMethod.Post, "/games/$code/race/answers", key = key(name), body = RaceAnswerRequest(state.asking, number, choice, 500))
    }

    @Test
    fun aRaceWithoutLiveConnections() = gameTest {
        assertEquals(5, create(race).preview.size)
        assertEquals("not_now", command(HostCommand.Swap(0)).refused().second)
        command(HostCommand.OpenLobby).done()
        join("Ann")
        join("Ben")
        next()
        pass(3_000)
        hostSees()
        assertEquals("Ann" to 0, sees("Ann").run { name to race?.number })
        val missed = tryRace("Ben", right = false, number = 0).ok<PlayerViewDto>()
        assertEquals(false to 3_000L, missed.race?.last?.right to missed.race?.pauseMs)
        assertEquals(HttpStatusCode.Conflict to "too_early", tryRace("Ben", right = true, number = 1).refused())
        var view = sees("Ann")
        repeat(5) { number ->
            view = tryRace("Ann", right = true, number).ok()
            assertEquals(number + 1, view.race?.number)
        }
        assertEquals(1, view.race?.place)
        assertEquals(60_000, hostSees().remainingMs)
        pass(62_000)
        hostSees()
        repeat(2) { pass(2_000); hostSees() }
        assertEquals(listOf(listOf("Ann")), hostSees().podium.map { it.names })
        assertEquals(1, sees("Ann").finish?.place)
        command(HostCommand.RaceAgain).done()
        assertEquals(GamePhase.LOBBY, hostSees().phase)
        next()
        pass(3_000)
        assertEquals(0, sees("Ann").race?.number)
        command(HostCommand.LastMinute(hostSees().asking)).done()
        assertEquals(60_000, sees("Ben").remainingMs)
        assertEquals(HttpStatusCode.NotFound to "not_in_game", request(
            HttpMethod.Post, "/games/$code/race/answers", key = key("Nobody"), body = RaceAnswerRequest(1, 0, 0, 0),
        ).refused())
    }

    @Test
    fun aRacesViewsComeOverLiveConnections() = gameTest {
        openLobby(race)
        join("Ann")
        val host = hostLive()
        val ann = playerLive("Ann")
        host.until<HostViewDto> { it.players.single().connected }
        next()
        ann.until<PlayerViewDto> { it.phase == GamePhase.COUNTDOWN }
        pass(3_000)
        assertNotNull(ann.until<PlayerViewDto> { it.phase == GamePhase.RACING }.question)
        tryRace("Ann", right = true, number = 0)
        host.until<HostViewDto> { it.players.single().track?.run == 1 }
        assertEquals(1, ann.until<PlayerViewDto> { it.race?.number == 1 }.race?.run)
    }

    @Test
    fun aRaceHasSettingsOfItsOwn() = gameTest {
        create(race)
        suspend fun home() = request(HttpMethod.Get, "/games/mine", hostToken).ok<HostHomeDto>()
        assertEquals(listOf(null, race, GameMode.RACE), home().let { listOf(it.settings, it.race, it.lastMode) })
        request(HttpMethod.Put, "/games/$code/settings", hostToken, body = settings).ok<HostViewDto>()
        assertEquals(listOf(settings, race, GameMode.QUESTIONS), home().let { listOf(it.settings, it.race, it.lastMode) })
        val short = ReadingDto(VerseDto("ACT", 1, 1), VerseDto("ACT", 1, 1))
        val tooFew = race.copy(kinds = listOf(GameKindDto(PracticeKind.HEADING, on = true, short)))
        assertEquals(HttpStatusCode.BadRequest to "too_few", request(HttpMethod.Put, "/games/$code/settings", hostToken, body = tooFew).refused())
    }

    @Test
    fun badSettingsAreRefused() = gameTest {
        fun kinds(reading: ReadingDto) = settings.copy(kinds = listOf(GameKindDto(PracticeKind.HEADING, true, reading)))
        val (from, to) = reading
        for ((why, bad) in listOf(
            "bad_reading" to kinds(ReadingDto(VerseDto("Nowhere", 1, 1), to)),
            "bad_reading" to kinds(ReadingDto(to, from)),
            "no_questions" to settings.copy(kinds = emptyList()),
            "bad_settings" to settings.copy(seconds = 1),
            "bad_settings" to settings.copy(questions = -1),
            "bad_settings" to settings.copy(questions = 51),
        )) assertEquals(HttpStatusCode.BadRequest to why, tryCreate(with = bad).refused())
        create()
        assertEquals("no_questions", request(HttpMethod.Put, "/games/$code/settings", hostToken, body = settings.copy(kinds = emptyList())).refused().second)
        assertEquals(5, hostSees().preview.size)
    }

    // --- who is playing ----------------------------------------------------------------

    @Test
    fun aRemovedPlayersKeyStopsWorking() = gameTest {
        openLobby()
        join("Ann")
        val ann = playerLive("Ann")
        ann.until<PlayerViewDto> { true }
        command(HostCommand.Remove(hostSees().players.single().id)).done()
        assertEquals(LiveClose.GONE, ann.closedBecause())
        assertEquals(HttpStatusCode.NotFound to "not_in_game", trySees("Ann").refused())
        assertEquals(HttpStatusCode.NotFound to "not_in_game", tryAnswer("Ann", 0, 1).refused())
        assertEquals(LiveClose.GONE, playerLive("Ann").closedBecause())
        // No telling from this which codes are real.
        code = "99999"
        assertEquals(HttpStatusCode.NotFound to "not_in_game", trySees("Ann").refused())
        assertEquals(HttpStatusCode.NotFound to "not_in_game", tryAnswer("Ann", 0, 1).refused())
    }

    @Test
    fun reconnectingKeepsNameAndScore() = gameTest {
        openLobby()
        join("Ann")
        toChoices("Ann")
        answer("Ann", rightChoice())
        val score = sees("Ann").score
        assertTrue(score > 0)
        playerLive("Ann").run {
            until<PlayerViewDto> { true }
            session.close()
        }
        assertEquals("Ann" to score, playerLive("Ann").until<PlayerViewDto> { true }.let { it.name to it.score })
        assertEquals(score, join("Ann").score, "joining again, as when the reply was lost")
    }

    @Test
    fun aClosedGameIsGone() = gameTest {
        openLobby()
        join("Ann")
        request(HttpMethod.Delete, "/games/$code", hostToken).done()
        assertEquals(HttpStatusCode.NotFound to "no_such_game", request(HttpMethod.Get, "/games/$code").refused())
        assertEquals(HttpStatusCode.NotFound to "no_such_game", tryJoin("Ben").refused())
        assertEquals(HttpStatusCode.NotFound to "game_over", request(HttpMethod.Get, "/games/$code/host", hostToken).refused())
    }

    @Test
    fun guessingCodesIsSlowedDown() = gameTest {
        openLobby()
        join("Ann")
        val open = code
        code = "99999"
        repeat(30) { request(HttpMethod.Get, "/games/$code") }
        repeat(30) { tryJoin("Ben") }
        code = open
        assertEquals(HttpStatusCode.TooManyRequests to "slow_down", request(HttpMethod.Get, "/games/$code").refused())
        assertEquals(HttpStatusCode.TooManyRequests to "slow_down", tryJoin("Ben").refused())
        assertEquals("Ann", sees("Ann").name, "whoever is in stays in")
        pass(60_000)
        join("Ben")
    }

    @Test
    fun aConnectionThatSaysNothingIsClosed() = gameTest {
        openLobby()
        assertEquals(LiveClose.REFUSED, live("player", first = null).closedBecause())
    }

    @Test
    fun aQuietConnectionSaysThatItIsStillThere() = gameTest {
        openLobby()
        join("Ann")
        val ann = playerLive("Ann")
        ann.until<PlayerViewDto> { true }
        withTimeout(7_000) { assertEquals("", ann.hear()) }
    }

    @Test
    fun aJoinThatIsFarTooBigIsRefusedBeforeItReachesTheGame() = gameTest {
        openLobby()
        command(HostCommand.Lock(true)).done()
        suspend fun refusal(name: String, members: List<JoinMember>) = request(
            HttpMethod.Post, "/games/$code/players", body = JoinRequest(key(name.take(5)), name, isTeam = true, members),
        ).refused().second
        assertEquals("bad_team", refusal("Team", List(11) { JoinMember("Kid$it") }))
        assertEquals("bad_name", refusal("x".repeat(101), listOf(JoinMember("Ann"))))
        assertEquals("bad_name", refusal("Team", listOf(JoinMember("x".repeat(101)))))
        assertEquals("locked", refusal("Team", listOf(JoinMember("Ann"))))
    }

    @Test
    fun aKeyMustBeHardToGuess() = gameTest {
        openLobby()
        for (key in listOf("", "short", "x".repeat(200))) {
            assertEquals(HttpStatusCode.BadRequest to "bad_key", tryJoin("Ann", key = key).refused())
        }
    }

    /** The account's own person, which exists once it has looked at who is practicing. */
    private suspend fun GameWorld.self(token: String) = world.list(token).people.first().id

    private fun GameWorld.member(name: String) =
        assertNotNull(world.games.byCode(code)).players.single { it.name == name }.members.single()

    @Test
    fun aSignedInPlayerPlaysAsThemselvesOrTheirChild() = gameTest {
        val family = world.family()
        openLobby()
        join("Sam", family.parentToken, family.child.id)
        assertEquals(family.child.id, member("Sam").personId)
        assertEquals(55, member("Sam").share, "Elementary")
        assertTrue(hostSees().players.single().signedIn)
        assertEquals("not_in_game", trySees("Pat").refused().second)
        val pat = self(family.parentToken)
        world.practice.moveExpectedShare(pat, from = null, to = 72)
        join("Pat", family.parentToken, pat)
        assertEquals(72, member("Pat").share)
    }

    @Test
    fun someoneElsesChildCannotBeAdded() = gameTest {
        val family = world.family()
        val other = world.family("other@tbb.org")
        openLobby()
        assertEquals(HttpStatusCode.NotFound to "person_not_found", tryJoin("Sam", other.parentToken, family.child.id).refused())
        assertEquals(HttpStatusCode.NotFound to "person_not_found", tryJoin("Sam", other.childToken, family.child.id).refused())
        assertEquals(HttpStatusCode.Unauthorized, tryJoin("Sam", token = null, family.child.id).status)
        assertEquals(emptyList(), hostSees().players)
    }

    @Test
    fun aChildsDevicePlaysAsThatChild() = gameTest {
        val family = world.family()
        openLobby()
        join("Sam", family.childToken, PRACTICE_DEVICE_PERSON)
        assertEquals(family.child.id, member("Sam").personId)
        assertEquals(HttpStatusCode.NotFound to "person_not_found", tryJoin("Pat", family.childToken, self(family.parentToken)).refused())
        assertEquals(HttpStatusCode.Unauthorized, tryCreate(family.childToken).status)
    }

    @Test
    fun withPracticeOffASignedInPlayerIsAGuest() = gameTest {
        val pat = self(hostToken)
        openLobby()
        world.seasons.update(world.seasons.current().copy(practiceAccess = FeatureAccess.OFF))
        join("Pat", hostToken, pat)
        assertNull(member("Pat").personId)
        assertNull(member("Pat").share)
    }

    @Test
    fun aTeamCanMixSignedInPlayersAndGuests() = gameTest {
        val family = world.family()
        openLobby()
        val team = JoinRequest(key("Team"), "The Bakers", isTeam = true, members = listOf(JoinMember("Sam", family.child.id), JoinMember("Guest")))
        request(HttpMethod.Post, "/games/$code/players", family.parentToken, body = team).ok<PlayerViewDto>()
        assertEquals(listOf("Sam", "Guest"), hostSees().players.single().members)
        assertEquals(listOf(family.child.id, null), world.games.byCode(code)?.players?.single()?.members?.map { it.personId })
    }
}
