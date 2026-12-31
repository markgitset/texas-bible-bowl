package net.markdrew.biblebowl.server.game

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.server.data.GamePulse
import net.markdrew.biblebowl.api.Division
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.data.GameResultLine
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.data.HOST_SCREEN
import net.markdrew.biblebowl.server.data.InMemoryGameRepository
import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Servers running games together, with time that moves only when the test says so. */
class LiveGamesTest {

    private class Counting(val games: GameRepository) : GameRepository by games {
        var pulses = 0
        var broken = false
        override fun pulse(code: String): GamePulse? {
            pulses++
            if (broken) error("the database is away")
            return games.pulse(code)
        }
    }

    private class Practice(val real: PracticeRepository = InMemoryPracticeRepository()) : PracticeRepository by real {
        var failsFor: String? = null
        override fun recordGameAnswer(
            personId: String, studySet: String, line: GameResultLine, division: Division?, today: Int, countInTotals: Boolean,
        ): Boolean {
            check(personId != failsFor) { "the connection dropped" }
            return real.recordGameAnswer(personId, studySet, line, division, today, countInTotals)
        }
        override fun moveExpectedShare(personId: String, from: Int?, to: Int): Boolean {
            check(personId != failsFor) { "the connection dropped" }
            return real.moveExpectedShare(personId, from, to)
        }
    }

    /** Several servers over one store. */
    private class World(val test: TestScope) {
        val clock = object : Clock() {
            override fun instant(): Instant = Instant.ofEpochMilli(1_800_000_000_000 + test.testScheduler.currentTime)
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = this
        }
        val store = Counting(InMemoryGameRepository())
        val practice = Practice()
        val today = clock.instant().epochSecond.floorDiv(86_400L).toInt()

        inner class Server {
            val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + Job())
            val live = LiveGames(store, GameRecords(store, practice, clock), clock, scope, StandardTestDispatcher(test.testScheduler))

            /** Opens a screen here and keeps everything it is shown. */
            fun screen(code: String, id: String): Screen = Screen().also { screen ->
                screen.job = test.backgroundScope.launch {
                    live.watch(code, id).toList(screen.looks)
                    screen.isOver = true
                }
            }

            fun stop() = scope.cancel()
        }

        class Screen {
            val looks = mutableListOf<Look>()
            var isOver = false
            lateinit var job: Job
            val phase get() = looks.last().state.phase
        }

        val now get() = clock.millis()

        fun newGame(questions: Int = 3, vararg players: GamePlayer): String {
            val state = GameState(
                code = "", hostUserId = "host", studySet = "acts", settings = testSettings, phase = GamePhase.LOBBY,
                questions = List(questions) { testQuestion(it) }, players = players.toList(),
            )
            return assertNotNull(store.create(state, now)).code
        }

        suspend fun Server.next(code: String) {
            assertIs<GameResult.Ok>(live.change(code) { it.next(it.phase, it.asking, now) })
            test.runCurrent()
        }

        fun newRace(vararg players: GamePlayer): String {
            val state = GameState(
                code = "", hostUserId = "host", studySet = "acts", phase = GamePhase.LOBBY, questions = List(8) { testQuestion(it) },
                settings = testSettings.copy(mode = GameMode.RACE, toWin = 5), players = players.toList(),
            )
            return assertNotNull(store.create(state, now)).code
        }

        suspend fun Server.tryRace(code: String, name: String, choice: Int): GameResult? {
            val state = assertNotNull(store.byCode(code))
            val number = state.players.single { it.name == name }.raced.size
            return live.raceAnswer(code, "key-$name", RaceAnswerRequest(state.asking, number, choice, 0)).also { test.runCurrent() }
        }

        suspend fun Server.race(code: String, name: String, vararg choices: Int) =
            choices.forEach { assertIs<GameResult.Ok>(tryRace(code, name, it)); if (it != RIGHT) pass(3_000) }

        suspend fun Server.answer(code: String, name: String, choice: Int) =
            assertIs<GameResult.Ok>(live.answer(code, "key-$name", assertNotNull(store.byCode(code)).asking, choice, 0))

        fun pass(ms: Long) {
            test.advanceTimeBy(ms)
            test.runCurrent()
        }
    }

    private fun live(body: suspend World.() -> Unit) = runTest { World(this).body() }

    private fun guest(name: String) = GamePlayer(name, "key-$name", name, isTeam = false, members = listOf(GameMember(name)))
    private fun signedIn(name: String, share: Int = 60) =
        guest(name).copy(members = listOf(GameMember(name, "p-$name", share)))

    @Test
    fun timeMovesAGameOnByItself() = live {
        val server = Server()
        val code = newGame(3, guest("Ann"))
        val host = server.screen(code, HOST_SCREEN)
        val phone = server.screen(code, "Ann")
        pass(100)
        assertEquals(GamePhase.LOBBY, phone.phase)
        server.next(code)
        assertEquals(GamePhase.READING, phone.phase, "at once, since it was changed here")
        pass(4_000)
        assertEquals(GamePhase.ANSWERING, phone.phase)
        pass(22_000)
        assertEquals(GamePhase.ANSWER, host.phase)
    }

    @Test
    fun aChangeOnOneServerReachesTheOther() = live {
        val (one, two) = Server() to Server()
        val code = newGame(3, guest("Ann"), guest("Ben"))
        val host = one.screen(code, HOST_SCREEN)
        one.screen(code, "Ben")
        val phone = two.screen(code, "Ann")
        pass(1_000)
        one.next(code)
        pass(500)
        assertEquals(GamePhase.READING, phone.phase)
        pass(4_000)
        two.answer(code, "Ann", RIGHT)
        pass(500)
        assertEquals(GamePhase.ANSWERING, host.phase, "Ben is still to answer, on the other server")
        assertEquals(setOf("Ann"), host.looks.last().state.players.filter { it.answers.isNotEmpty() }.map { it.name }.toSet())
        one.answer(code, "Ben", WRONG)
        pass(500)
        assertEquals(listOf(GamePhase.ANSWER, GamePhase.ANSWER), listOf(host.phase, phone.phase))
    }

    @Test
    fun twoServersEndAQuestionOnceAndRecordItOnce() = live {
        val (one, two) = Server() to Server()
        val code = newGame(3, signedIn("Ann"))
        one.screen(code, HOST_SCREEN)
        two.screen(code, "Ann")
        pass(100)
        one.next(code)
        pass(4_000)
        two.answer(code, "Ann", RIGHT)
        pass(1_000)
        val state = assertNotNull(store.byCode(code))
        assertEquals(GamePhase.ANSWER to 0, state.phase to state.index)
        assertEquals(1, practice.questionTotals("acts").single().asked)
        assertEquals(1, practice.memory("p-Ann", "acts").getValue("H:0").level)
    }

    @Test
    fun losingAServerLosesNothing() = live {
        val (one, two) = Server() to Server()
        val code = newGame(3, guest("Ann"), guest("Ben"))
        one.screen(code, HOST_SCREEN)
        one.screen(code, "Ann")
        two.screen(code, "Ben")
        pass(100)
        one.next(code)
        pass(4_000)
        one.answer(code, "Ann", RIGHT)
        one.stop()
        pass(1_000)
        val host = two.screen(code, HOST_SCREEN)
        two.screen(code, "Ann")
        pass(100)
        assertEquals(GamePhase.ANSWERING, host.phase)
        two.answer(code, "Ben", WRONG)
        pass(500)
        assertEquals(GamePhase.ANSWER, host.phase)
        assertEquals(listOf(1200, 0), host.looks.last().state.run { players.map { score(it) } })
    }

    @Test
    fun theFirstPhoneBackDoesNotEndTheQuestion() = live {
        val one = Server()
        val code = newGame(3, guest("Ann"), guest("Ben"))
        store.change(code, now) { GameResult.Ok(it.copy(settings = it.settings.copy(seconds = 60))) }
        for (id in listOf(HOST_SCREEN, "Ann", "Ben")) one.screen(code, id)
        pass(100)
        one.next(code)
        pass(4_000)
        one.answer(code, "Ann", RIGHT)
        pass(1_000)
        one.stop()
        pass(30_000)
        val two = Server()
        val ann = two.screen(code, "Ann")
        pass(2_000)
        assertEquals(GamePhase.ANSWERING, ann.phase)
        two.screen(code, "Ben")
        pass(500)
        two.answer(code, "Ben", RIGHT)
        pass(500)
        assertEquals(GamePhase.ANSWER, ann.phase)
    }

    @Test
    fun aGameNobodyWasRunningAsksItsQuestionAgain() = live {
        val code = newGame(3, guest("Ann"))
        val one = Server()
        one.screen(code, "Ann")
        pass(100)
        one.next(code)
        pass(4_000)
        one.stop()
        pass(60_000)
        assertEquals(GamePhase.INTERRUPTED, assertNotNull(Server().live.look(code)).state.phase)
    }

    @Test
    fun lookingAloneKeepsAGameGoing() = live {
        val server = Server()
        val code = newGame(3, guest("Ann"))
        server.next(code)
        pass(3_000)
        suspend fun look() = assertNotNull(server.live.look(code) { "Ann" })
        assertEquals(setOf("Ann"), look().connected)
        pass(400)
        assertEquals(GamePhase.ANSWERING, look().state.phase)
        server.answer(code, "Ann", RIGHT)
        assertEquals(GamePhase.ANSWER, look().state.phase)
        pass(5_000)
        assertEquals(emptySet(), assertNotNull(server.live.look(code)).connected)
    }

    @Test
    fun aClosedScreenIsGoneInTwelveSeconds() = live {
        val server = Server()
        val code = newGame(3, guest("Ann"))
        val host = server.screen(code, HOST_SCREEN)
        val phone = server.screen(code, "Ann")
        pass(30_000)
        assertEquals(setOf(HOST_SCREEN, "Ann"), host.looks.last().connected)
        phone.job.cancelAndJoin()
        pass(12_500)
        assertEquals(setOf(HOST_SCREEN), host.looks.last().connected)
        // Open twice, as when a page is opened again before the old one is noticed.
        val first = server.screen(code, "Ann")
        server.screen(code, "Ann")
        pass(600)
        first.job.cancelAndJoin()
        pass(20_000)
        assertEquals(setOf(HOST_SCREEN, "Ann"), host.looks.last().connected)
    }

    @Test
    fun nothingIsReadWhenNobodyIsWatching() = live {
        val server = Server()
        val code = newGame(3, guest("Ann"))
        pass(10_000)
        assertEquals(0, store.pulses)
        val phone = server.screen(code, "Ann")
        pass(10_000)
        assertTrue(store.pulses in 20..23, "${store.pulses} in ten seconds")
        assertEquals(1, phone.looks.size, "nothing changed, so nothing was sent")
        phone.job.cancelAndJoin()
        val then = store.pulses
        pass(10_000)
        assertEquals(then, store.pulses)
    }

    @Test
    fun aClosedGameEndsEveryScreen() = live {
        val (one, two) = Server() to Server()
        val code = newGame(3, guest("Ann"))
        val screens = listOf(one.screen(code, HOST_SCREEN), two.screen(code, "Ann"))
        pass(100)
        one.live.close(code)
        pass(500)
        assertTrue(screens.all { it.isOver })
        assertNull(one.live.look(code))
        val late = one.screen(code, "Ann")
        pass(100)
        assertTrue(late.isOver && late.looks.isEmpty())
    }

    @Test
    fun aDatabaseThatComesBackFindsTheGameStillOn() = live {
        val server = Server()
        val code = newGame(3, guest("Ann"))
        val phone = server.screen(code, "Ann")
        pass(100)
        store.broken = true
        pass(3_000)
        store.broken = false
        server.next(code)
        pass(500)
        assertEquals(GamePhase.READING, phone.phase)
    }

    // --- races -------------------------------------------------------------------------------

    @Test
    fun aRaceRunsOnTwoServers() = live {
        val (one, two) = Server() to Server()
        val code = newRace(guest("Ann"), guest("Ben"))
        val host = one.screen(code, HOST_SCREEN)
        val phone = two.screen(code, "Ben")
        one.screen(code, "Ann")
        pass(100)
        one.next(code)
        assertEquals(GamePhase.COUNTDOWN, host.phase)
        pass(3_000)
        assertEquals(listOf(GamePhase.RACING, GamePhase.RACING), listOf(host.phase, phone.phase))
        two.race(code, "Ben", RIGHT)
        one.race(code, "Ann", RIGHT, RIGHT, RIGHT, RIGHT)
        pass(500)
        assertEquals(listOf(4, 1), host.looks.last().state.run { players.map { run(it) } })
        val won = now
        one.race(code, "Ann", RIGHT)
        assertEquals(won + 62_000, host.looks.last().state.phaseEndsAt, "at once")
        pass(500)
        assertEquals(won + 62_000, phone.looks.last().state.phaseEndsAt)
        pass(61_500)
        assertEquals(listOf(GamePhase.PODIUM, GamePhase.PODIUM), listOf(host.phase, phone.phase))
        assertEquals(listOf("Ann", "Ben"), assertNotNull(store.byCode(code)).finishes.map { it.playerId })
    }

    @Test
    fun theBigScreenIsShownARaceTwiceASecondAtMost() = live {
        val server = Server()
        val code = newRace(guest("Ann"))
        val host = server.screen(code, HOST_SCREEN)
        server.screen(code, "Ann")
        pass(100)
        server.next(code)
        pass(3_100)
        val before = host.looks.size
        repeat(4) { server.race(code, "Ann", RIGHT); pass(20) }
        pass(500)
        assertTrue(host.looks.size - before in 1..2, "${host.looks.size - before} for four answers")
    }

    @Test
    fun aRaceEndsFifteenSecondsAfterTheLastRacerLeaves() = live {
        val server = Server()
        val code = newRace(guest("Ann"), guest("Ben"))
        val host = server.screen(code, HOST_SCREEN)
        server.screen(code, "Ann")
        val ben = server.screen(code, "Ben")
        pass(100)
        server.next(code)
        pass(20_000)
        server.race(code, "Ann", RIGHT, RIGHT, RIGHT, RIGHT, RIGHT)
        ben.job.cancelAndJoin()
        pass(12_000)
        assertEquals(GamePhase.RACING, host.phase, "they may only have dropped out for a moment")
        pass(6_000)
        assertEquals(GamePhase.PODIUM, host.phase)
    }

    @Test
    fun theFirstScreenBackAfterAStopDoesNotEndTheRace() = live {
        val one = Server()
        val code = newRace(guest("Ann"), guest("Ben"))
        for (id in listOf(HOST_SCREEN, "Ann", "Ben")) one.screen(code, id)
        pass(100)
        one.next(code)
        pass(4_000)
        one.race(code, "Ann", RIGHT, RIGHT, RIGHT, RIGHT, RIGHT)
        pass(500)
        one.stop()
        pass(25_000)
        val two = Server()
        val host = two.screen(code, HOST_SCREEN)
        pass(3_000)
        assertEquals(GamePhase.RACING, host.phase)
        two.screen(code, "Ben")
        pass(15_000)
        assertEquals(GamePhase.RACING, host.phase, "Ben is back")
        two.race(code, "Ben", RIGHT)
        pass(20_000)
        assertEquals(GamePhase.PODIUM, host.phase)
    }

    @Test
    fun aMissIsAlwaysKeptAndARightAnswerOnlyTheFirstTime() = live {
        val server = Server()
        val code = newRace(signedIn("Ann", share = 90))
        server.next(code)
        pass(3_000)
        assertNotNull(server.live.look(code))
        fun next() = assertNotNull(store.byCode(code)).run { "H:" + (players.single().raced.lastOrNull()?.next ?: firstQuestion(players.single())) }
        val missed = next()
        server.race(code, "Ann", WRONG)
        assertEquals(0, practice.memory("p-Ann", "acts").getValue(missed).level)
        server.race(code, "Ann", RIGHT, RIGHT, RIGHT, RIGHT)
        assertEquals(missed, next())
        assertEquals(5, practice.memory("p-Ann", "acts").size, "kept as they are given")
        server.race(code, "Ann", RIGHT)
        assertEquals(0, practice.memory("p-Ann", "acts").getValue(missed).level, "a second try says nothing")
        assertEquals(List(5) { 1 }, practice.questionTotals("acts").map { it.asked })
    }

    @Test
    fun missingWhatWasRightBeforeIsKeptButNotCounted() = live {
        val server = Server()
        val code = newRace(signedIn("Ann", share = 90))
        server.next(code)
        pass(3_000)
        assertNotNull(server.live.look(code))
        fun next() = assertNotNull(store.byCode(code)).run { "H:" + (players.single().raced.lastOrNull()?.next ?: firstQuestion(players.single())) }
        fun levels() = practice.memory("p-Ann", "acts").mapValues { it.value.level }
        // Every third new question is missed, so that the race goes on until one that was right comes around again.
        while (levels()[next()] != 1) server.race(code, "Ann", if (next() in levels() || levels().size % 3 != 2) RIGHT else WRONG)
        val again = next()
        server.race(code, "Ann", WRONG)
        assertEquals(0, levels()[again])
        assertEquals(List(levels().size) { 1 }, practice.questionTotals("acts").map { it.asked })
    }

    @Test
    fun aRaceMovesSharesAndLeavesTheHostsRecentQuestionsAlone() = live {
        val server = Server()
        val code = newRace(signedIn("Ann", share = 60))
        val host = server.screen(code, HOST_SCREEN)
        pass(100)
        server.next(code)
        pass(3_000)
        server.race(code, "Ann", *IntArray(5 - raceStart(60, 5)) { RIGHT })
        pass(500)
        assertEquals(GamePhase.PODIUM, host.phase)
        assertEquals(65, practice.expectedShare("p-Ann"))
        assertNull(store.host("host"))
    }

    // --- what is kept ---------------------------------------------------------------------

    private suspend fun World.ask(server: World.Server, code: String, vararg answers: Pair<String, Int>) {
        server.next(code)
        pass(4_000)
        answers.forEach { (name, choice) -> server.answer(code, name, choice) }
        server.next(code)
        pass(500)
    }

    @Test
    fun aTeamsMissCountsForItsSignedInMembersAndItsRightAnswerForNobody() = live {
        val server = Server()
        val team = GamePlayer("T", "key-T", "Team", isTeam = true, members = listOf("Ann", "Ben").map { signedIn(it).members.single() } + GameMember("Guest"))
        val code = newGame(3, team)
        server.screen(code, HOST_SCREEN)
        pass(100)
        ask(server, code, "T" to RIGHT)
        ask(server, code, "T" to WRONG)
        for (person in listOf("p-Ann", "p-Ben")) assertEquals(setOf("H:1"), practice.memory(person, "acts").keys)
        assertEquals(emptyList(), practice.questionTotals("acts"))
    }

    @Test
    fun noAnswerRecordsNothing() = live {
        val server = Server()
        val code = newGame(3, signedIn("Ann"), guest("Ben"))
        server.screen(code, HOST_SCREEN)
        pass(100)
        ask(server, code, "Ben" to WRONG)
        assertEquals(emptyMap(), practice.memory("p-Ann", "acts"))
        assertEquals(emptyList(), practice.questionTotals("acts"))
    }

    @Test
    fun oneLostAnswerDoesNotLoseTheOthers() = live {
        val server = Server()
        val code = newGame(3, signedIn("Ann"), signedIn("Ben"), signedIn("Cal"))
        practice.failsFor = "p-Ben"
        server.screen(code, HOST_SCREEN)
        pass(100)
        ask(server, code, "Ann" to WRONG, "Ben" to WRONG, "Cal" to WRONG)
        assertEquals(listOf(1, 0, 1), listOf("p-Ann", "p-Ben", "p-Cal").map { practice.memory(it, "acts").size })
    }

    @Test
    fun oneLostShareDoesNotLoseTheRest() = live {
        val server = Server()
        val code = newGame(10, signedIn("Ann"), signedIn("Ben"))
        practice.failsFor = "p-Ann"
        server.screen(code, HOST_SCREEN)
        pass(100)
        repeat(10) { ask(server, code, "Ann" to RIGHT, "Ben" to RIGHT) }
        server.next(code)
        assertEquals(65, practice.expectedShare("p-Ben"))
        assertEquals(1, store.host("host")?.recent?.size)
    }

    @Test
    fun aShareErasedDuringAGameStaysErased() = live {
        val server = Server()
        practice.moveExpectedShare("p-Ann", from = null, to = 60)
        val ann = signedIn("Ann").let { it.copy(members = it.members.map { me -> me.copy(isShareKept = true) }) }
        val code = newGame(10, ann)
        server.screen(code, HOST_SCREEN)
        pass(100)
        repeat(10) { ask(server, code, "Ann" to RIGHT) }
        practice.erase("p-Ann")
        server.next(code)
        assertNull(practice.expectedShare("p-Ann"))
    }

    @Test
    fun aSecondGameMovesTheShareOn() = live {
        val server = Server()
        val code = newGame(10, signedIn("Ann"))
        server.screen(code, HOST_SCREEN)
        pass(100)
        repeat(10) { ask(server, code, "Ann" to RIGHT) }
        server.next(code)
        pass(5_000)
        assertIs<GameResult.Ok>(server.live.change(code) { it.newGame() })
        assertIs<GameResult.Ok>(server.live.change(code) { it.withQuestions(List(10) { n -> testQuestion(n) }, testSettings) })
        assertIs<GameResult.Ok>(server.live.change(code) { it.openLobby() })
        repeat(10) { ask(server, code, "Ann" to RIGHT) }
        server.next(code)
        assertEquals(70, practice.expectedShare("p-Ann"))
    }

    @Test
    fun aWholeGameMovesTheSharesAndIsRemembered() = live {
        val server = Server()
        val code = newGame(10, signedIn("Ann"))
        server.screen(code, HOST_SCREEN)
        pass(100)
        repeat(10) { ask(server, code, "Ann" to RIGHT) }
        assertNull(practice.expectedShare("p-Ann"))
        server.next(code)
        assertEquals(65, practice.expectedShare("p-Ann"))
        assertEquals(listOf(List(10) { "H:$it" }), store.host("host")?.recent)
    }

    @Test
    fun aReplayIsNotRememberedAsAGame() = live {
        val server = Server()
        val code = newGame(10, signedIn("Ann"))
        server.screen(code, HOST_SCREEN)
        pass(100)
        repeat(10) { ask(server, code, "Ann" to WRONG) }
        server.next(code)
        pass(5_000)
        assertIs<GameResult.Ok>(server.live.change(code) { it.replay(now) })
        pass(500)
        assertEquals(1, store.host("host")?.recent?.size)
    }
}
