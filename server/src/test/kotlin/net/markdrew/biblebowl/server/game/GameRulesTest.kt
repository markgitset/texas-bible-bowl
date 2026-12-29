package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameRulesTest {

    private fun refusal(result: GameResult) = assertIs<GameResult.Refused>(result).code
    private fun TestGame.scores() = state.players.associate { it.name to state.score(it) }

    // --- a question ----------------------------------------------------------------

    @Test
    fun theQuestionShowsBeforeTheChoicesLongerWhenItIsLong() {
        val game = TestGame("Ann")
        game.next()
        assertEquals(GamePhase.READING, game.state.phase)
        assertEquals(3_000 + 50 * "Prompt 0".length, (game.state.phaseEndsAt!! - game.now).toInt())
        game.pass(3_000)
        assertEquals(GamePhase.READING, game.state.phase)
        game.pass(400)
        assertEquals(GamePhase.ANSWERING, game.state.phase)

        val long = testQuestion(0).run { copy(asked = asked.copy(prompt = "x".repeat(900))) }
        val slow = TestGame("Ann").apply { state = state.copy(questions = listOf(long)); next() }
        assertEquals(10_000, slow.state.phaseEndsAt!! - slow.now)
    }

    @Test
    fun endsWhenEveryoneConnectedHasAnswered() {
        val game = TestGame("Ann", "Ben", "Gone")
        game.connected = setOf("Ann", "Ben")
        game.toChoices()
        game.apply(game.answer("Ann", RIGHT))
        game.tick()
        assertEquals(GamePhase.ANSWERING, game.state.phase)
        game.apply(game.answer("Ben", WRONG))
        game.tick()
        assertEquals(GamePhase.ANSWER, game.state.phase)
        assertEquals(mapOf("Ann" to 1000, "Ben" to 0, "Gone" to 0), game.scores())
    }

    @Test
    fun waitsForTheClockWhenNobodyIsConnectedAndTwoSecondsMoreForLateArrivals() {
        val game = TestGame("Ann")
        game.connected = emptySet()
        game.toChoices()
        game.pass(21_900)
        assertEquals(GamePhase.ANSWERING, game.state.phase)
        game.apply(game.answer("Ann", RIGHT, elapsedMs = 19_000))
        game.pass(100)
        assertEquals(GamePhase.ANSWER, game.state.phase)
        assertEquals(1000, game.scores()["Ann"])
    }

    @Test
    fun theHostCanEndAQuestionEarlyButADoubleTapSkipsNothing() {
        val game = TestGame("Ann")
        game.next()
        assertEquals("not_now", refusal(game.state.next(game.state.phase, game.state.asking, game.now)))
        game.pass(4_000)
        game.next()
        assertEquals(GamePhase.ANSWER, game.state.phase)
        assertEquals(0, game.state.index)
    }

    @Test
    fun theFirstTapIsFinal() {
        val game = TestGame("Ann", "Ben")
        game.toChoices()
        game.apply(game.answer("Ann", WRONG))
        val before = game.state
        game.apply(game.answer("Ann", RIGHT))
        assertEquals(before, game.state)
    }

    @Test
    fun aTapMeantForWhatWasOnScreenDoesNothingLater() {
        val game = TestGame("Ann", questions = 2)
        game.toChoices()
        val (phase, asking) = game.state.phase to game.state.asking
        game.next()
        assertEquals("not_now", refusal(game.state.next(phase, asking, game.now)), "a double tap would skip the answer")
        game.next()
        game.pass(4_000)
        assertEquals("not_now", refusal(game.state.next(phase, asking, game.now)), "it was meant for the question before")
        assertEquals(GamePhase.ANSWERING to 1, game.state.phase to game.state.index)
    }

    @Test
    fun anAnswerCountsOnlyForTheAskingItWasGivenTo() {
        val game = TestGame("Ann", "Ben")
        game.next()
        fun send(asking: Int, choice: Int = RIGHT, name: String = "Ann", at: Long = game.now) =
            game.state.answer(name, asking, choice, 0, at)
        val first = game.state.asking
        assertEquals("too_early", refusal(send(first)))
        game.pass(4_000)
        assertEquals("not_playing", refusal(send(first, name = "Nobody")))
        for (choice in listOf(-1, 4)) assertEquals("no_such_choice", refusal(send(first, choice)))
        assertEquals("question_over", refusal(send(first, at = game.now + 22_000)), "before a tick notices")
        game.pass(22_000)
        assertEquals("question_over", refusal(send(first)))
        game.toChoices()
        for (other in listOf(first, first + 2)) assertEquals("question_over", refusal(send(other)))
        assertEquals(emptyMap(), game.player("Ann").answers)

        // Asked again after an interruption, and in a new game, the numbers go on.
        val second = game.state.asking
        game.pass(60_000)
        game.next()
        game.pass(4_000)
        assertEquals("question_over", refusal(send(second)))
        game.next()
        game.apply(game.state.newGame())
        game.apply(game.state.withQuestions(List(3) { testQuestion(it) }, testSettings))
        game.apply(game.state.openLobby())
        game.toChoices()
        assertEquals("question_over", refusal(send(first)))
        assertIs<GameResult.Ok>(send(game.state.asking))
    }

    @Test
    fun aFastAnswerIsWorthMoreByThePhonesOwnClock() {
        val game = TestGame("Ann", "Ben", settings = testSettings)
        game.toChoices()
        game.now += 11_000
        game.apply(game.answer("Ann", RIGHT, elapsedMs = 10_000))
        game.apply(game.answer("Ben", RIGHT, elapsedMs = 0)) // it can't have been under 8 seconds
        assertEquals(1100, game.player("Ann").answers.getValue(0).points)
        assertEquals(1120, game.player("Ben").answers.getValue(0).points)
    }

    // --- pace ------------------------------------------------------------------------

    @Test
    fun waitsForTheHostAtFirst() {
        val game = TestGame("Ann")
        game.ask("Ann" to RIGHT)
        game.pass(3_600_000)
        assertEquals(GamePhase.ANSWER, game.state.phase)
    }

    @Test
    fun autoMovesOnSoonerWhenMostWereRight() {
        fun waitAfter(vararg choices: Int): Long {
            val names = choices.indices.map { "P$it" }.toTypedArray()
            val game = TestGame(*names, settings = testSettings.copy(auto = true))
            game.ask(*names.zip(choices.toTypedArray()).toTypedArray())
            val shown = game.now
            while (game.state.phase == GamePhase.ANSWER) game.pass(100)
            assertEquals(1, game.state.index)
            return game.now - shown
        }
        assertEquals(5_000, waitAfter(RIGHT, RIGHT, WRONG))
        assertEquals(12_000, waitAfter(RIGHT, WRONG))
        assertEquals(12_000, waitAfter(WRONG, WRONG, RIGHT))
    }

    @Test
    fun autoCanBeSwitchedAtAnAnswer() {
        val game = TestGame("Ann")
        game.ask("Ann" to RIGHT)
        game.apply(game.state.setAuto(true, game.now))
        game.pass(5_000)
        assertEquals(GamePhase.READING, game.state.phase)
        game.apply(game.state.setAuto(false, game.now))
        game.pass(4_000)
        assertEquals(GamePhase.ANSWERING, game.state.phase, "the question itself keeps its own time")
        game.pass(22_000)
        game.pass(60_000)
        assertEquals(GamePhase.ANSWER, game.state.phase)
    }

    @Test
    fun autoWaitsForAMissingHostAndThenForTheirTap() {
        val game = TestGame("Ann", settings = testSettings.copy(auto = true))
        game.hostHere = false
        game.ask("Ann" to RIGHT)
        game.pass(60_000)
        assertEquals(GamePhase.ANSWER, game.state.phase)
        game.hostHere = true
        game.pass(60_000)
        assertEquals(GamePhase.ANSWER, game.state.phase)
        game.next()
        assertEquals(GamePhase.READING, game.state.phase)
    }

    @Test
    fun holdIsOnlyForAuto() {
        val game = TestGame("Ann")
        game.ask("Ann" to RIGHT)
        assertEquals("not_now", refusal(game.state.hold()))
    }

    @Test
    fun autoWaitsForTheHostAfterAnInterruptionToo() {
        val game = TestGame("Ann", settings = testSettings.copy(auto = true))
        game.ask("Ann" to RIGHT)
        game.pass(3_600_000)
        assertEquals(GamePhase.ANSWER, game.state.phase)
        assertTrue(game.state.held)
        game.next()
        assertEquals(GamePhase.READING, game.state.phase)
    }

    @Test
    fun holdKeepsOneAnswerOnScreen() {
        val game = TestGame("Ann", settings = testSettings.copy(auto = true))
        assertEquals("not_now", refusal(game.state.hold()))
        game.ask("Ann" to RIGHT)
        game.apply(game.state.hold())
        game.pass(60_000)
        assertEquals(0, game.state.index)
        game.ask("Ann" to RIGHT)
        game.pass(5_000)
        assertEquals(2, game.state.index)
    }

    // --- joining -----------------------------------------------------------------------

    @Test
    fun twoPlayersWithTheSameNameAreAskedToChange() {
        val game = TestGame("Ann Lee", "Ben")
        assertEquals("name_taken", refusal(game.state.join(game.solo("  ann   LEE ").copy(id = "x"))))
        assertEquals("name_taken", refusal(game.state.rename("Ben", "ANN LEE")))
        game.apply(game.state.rename("Ann Lee", " Ann  lee "))
        assertEquals("Ann lee", game.state.players.first().name)
        assertEquals(listOf("Ann lee"), game.state.players.first().members.map { it.name })
        assertEquals("not_playing", refusal(game.state.rename("Nobody", "Cal")))
    }

    @Test
    fun namesAreShortAndNotBlank() {
        val game = TestGame()
        for (name in listOf("", "   ", "x".repeat(21))) {
            assertEquals("bad_name", refusal(game.state.join(game.solo(name))))
            val team = game.solo("Team").copy(isTeam = true, members = listOf(GameMember("Ann"), GameMember(name)))
            assertEquals("bad_name", refusal(game.state.join(team)))
        }
        // Nobody could tell these apart from "Ann", or from nothing.
        game.join("Ann")
        for (name in listOf("Ann\u200B", "\u00A0Ann", "A\u200Dnn")) assertEquals("name_taken", refusal(game.state.join(game.solo(name))))
        assertEquals("bad_name", refusal(game.state.join(game.solo("\u200B\u3000"))))
        assertEquals("bad_team", refusal(game.state.join(game.solo("Team").copy(members = emptyList()))))
        assertEquals("bad_team", refusal(game.state.join(game.solo("Team").copy(isTeam = true, members = List(11) { GameMember("M$it") }))))
        game.join("x".repeat(20))
    }

    @Test
    fun askingToJoinTwiceJoinsOnce() {
        val game = TestGame("Ann")
        val before = game.state
        game.apply(game.state.join(game.solo("Ann").copy(id = "another", name = "Annie")))
        assertEquals(before, game.state, "the same key is the same device")
    }

    @Test
    fun aSignedInPlayerOnANewDeviceKeepsTheirPlace() {
        val game = TestGame()
        game.join("Ann", share = 70)
        game.ask("Ann" to RIGHT)
        game.apply(game.state.lock(true))
        game.apply(game.state.join(game.solo("Ann", share = 70).copy(id = "another", key = "new phone")))
        assertEquals(listOf("Ann" to "new phone"), game.state.players.map { it.id to it.key })
        assertEquals(3000, game.scores()["Ann"])
    }

    @Test
    fun nobodyPlaysTwice() {
        val game = TestGame()
        game.join("Ann", share = 70)
        val ann = game.player("Ann").members
        val team = game.solo("Team").copy(isTeam = true, members = ann + GameMember("Guest"))
        assertEquals("already_here", refusal(game.state.join(team)))
        assertEquals("already_here", refusal(game.state.join(game.solo("Twins").copy(isTeam = true, members = List(2) { GameMember("Ben", "p-Ben") }))))
        game.apply(game.state.remove("Ann"))
        game.apply(game.state.join(team))
        assertEquals("already_here", refusal(game.state.join(game.solo("Ann", share = 70))), "a team's place isn't theirs to take")
    }

    // --- expected shares -------------------------------------------------------------

    private fun GameState.sharesNow() = newShares().associate { it.personId to it.after }

    private fun wholeGame(questions: Int = 10, play: TestGame.() -> Unit = {}) = TestGame(questions = questions).apply {
        join("Ann", share = 60)
        join("Guest")
        val members = listOf(GameMember("Cal", "p-Cal", 60))
        apply(state.join(solo("Team").copy(isTeam = true, members = members)))
        play()
    }

    @Test
    fun sharesMoveAfterAWholeGameAlone() {
        val game = wholeGame()
        repeat(10) { game.ask("Ann" to RIGHT, "Guest" to RIGHT, "Team" to RIGHT) }
        val before = game.scores()
        game.finish()
        assertEquals(mapOf("p-Ann" to 65), game.state.sharesNow())
        assertEquals(before, game.scores(), "nobody's score moves with it")
        game.apply(game.state.newGame())
        assertEquals(65, game.player("Ann").members.single().share)
        assertEquals(60, game.player("Team").members.single().share)
    }

    @Test
    fun sharesDoNotMoveAfterAReplayAPartOrAShortGame() {
        val replay = wholeGame(questions = 20)
        repeat(20) { replay.ask("Ann" to WRONG) }
        replay.finish()
        replay.apply(replay.state.replay(replay.now))
        assertEquals(55, replay.player("Ann").members.single().share)
        replay.pass(4_000)
        replay.apply(replay.answer("Ann", RIGHT))
        replay.next()
        repeat(19) { replay.ask("Ann" to RIGHT) }
        replay.finish()
        assertEquals(emptyMap(), replay.state.sharesNow())
        replay.apply(replay.state.newGame())
        assertEquals(55, replay.player("Ann").members.single().share)

        val short = wholeGame(questions = 9)
        repeat(9) { short.ask("Ann" to RIGHT) }
        short.finish()
        assertEquals(emptyMap(), short.state.sharesNow())

        val late = TestGame("Ben", questions = 12)
        late.ask("Ben" to RIGHT)
        late.join("Ann", share = 60)
        repeat(11) { late.ask("Ann" to RIGHT) }
        assertEquals(emptyMap(), late.state.sharesNow(), "not over")
        late.finish()
        assertEquals(emptyMap(), late.state.sharesNow())
    }

    @Test
    fun aLockedOrFullGameTakesNobody() {
        val game = TestGame(*Array(49) { "P$it" })
        game.apply(game.state.lock(true))
        assertEquals("locked", refusal(game.state.join(game.solo("Late"))))
        game.apply(game.state.lock(false))
        game.join("Fiftieth")
        assertEquals("full", refusal(game.state.join(game.solo("Late"))))
        game.apply(game.state.remove("P0"))
        game.join("Late")
        assertEquals(50, game.state.players.size)
    }

    @Test
    fun joiningLateStartsWithOnlyTheHeadStart() {
        val game = TestGame("Ann")
        game.ask("Ann" to RIGHT)
        game.join("Ben", share = 70)
        assertEquals(mapOf("Ann" to 1000, "Ben" to 2000), game.scores())
        assertEquals(1, game.player("Ben").from)
        game.next()
        game.join("Cal")
        assertEquals(1, game.player("Cal").from, "the question on screen is theirs too")
    }

    @Test
    fun aRemovedPlayerIsGoneAndNoLongerWaitedFor() {
        val game = TestGame("Ann", "Ben")
        game.toChoices()
        game.apply(game.answer("Ann", RIGHT))
        game.apply(game.state.remove("Ben"))
        game.tick()
        assertEquals(GamePhase.ANSWER, game.state.phase)
        assertEquals(listOf("Ann"), game.state.players.map { it.name })
        assertEquals("not_playing", refusal(game.state.remove("Ben")))
    }

    // --- head starts ---------------------------------------------------------------------

    @Test
    fun aTeamGetsItsMembersAverageWithGuestsCountingAsNone() {
        val game = TestGame()
        val members = listOf(GameMember("Ann", "a", 50), GameMember("Ben", "b", 70), GameMember("Guest"))
        game.apply(game.state.join(game.solo("Team").copy(isTeam = true, members = members)))
        assertEquals(2000, game.state.headStart(game.player("Team")))
    }

    @Test
    fun theHostsChoiceWinsAndCanBeUndone() {
        val game = TestGame()
        game.join("Ann", share = 70)
        game.join("Guest")
        assertEquals(listOf(2000, 0), game.state.players.map { game.state.headStart(it) })
        game.apply(game.state.setHeadStart("Ann", HeadStartSize.LARGE))
        game.apply(game.state.setHeadStart("Guest", HeadStartSize.SMALL))
        assertEquals(listOf(4000, 1000), game.state.players.map { game.state.headStart(it) })
        game.apply(game.state.setHeadStart("Ann", null))
        assertEquals(2000, game.state.headStart(game.player("Ann")))
        assertEquals("not_playing", refusal(game.state.setHeadStart("Nobody", null)))
        game.state = game.state.copy(settings = game.state.settings.copy(headStarts = false))
        assertEquals(listOf(0, 0), game.state.players.map { game.state.headStart(it) })
    }

    // --- when no server was running --------------------------------------------------------

    @Test
    fun aQuestionNobodyWasRunningIsAskedAgain() {
        val game = TestGame("Ann", "Ben")
        game.ask("Ann" to RIGHT, "Ben" to WRONG)
        game.toChoices()
        game.apply(game.answer("Ann", RIGHT))
        game.pass(27_100)
        assertEquals(GamePhase.INTERRUPTED, game.state.phase)
        assertNull(game.state.phaseEndsAt)
        assertEquals(mapOf("Ann" to 1000, "Ben" to 0), game.scores())
        game.next()
        assertEquals(GamePhase.READING to 1, game.state.phase to game.state.index)
        game.pass(4_000)
        game.apply(game.answer("Ann", WRONG))
        assertEquals(1000, game.scores()["Ann"])
    }

    @Test
    fun theHostsTapNoticesAnInterruptionFirst() {
        val game = TestGame("Ann")
        game.toChoices()
        game.now += 60_000
        game.next()
        assertEquals(GamePhase.INTERRUPTED, game.state.phase)
    }

    @Test
    fun anInterruptionWhileReadingWaitsForTheHostToo() {
        val game = TestGame("Ann")
        game.next()
        game.pass(60_000)
        assertEquals(GamePhase.INTERRUPTED, game.state.phase)
    }

    @Test
    fun aLateTickInterruptsNothingElse() {
        val game = TestGame("Ann")
        val lobby = game.state
        game.pass(3_600_000)
        assertEquals(lobby, game.state)
        game.ask("Ann" to RIGHT)
        val answer = game.state
        game.pass(3_600_000)
        assertEquals(answer, game.state)
    }

    @Test
    fun aSecondServerNoticingTheSameMomentChangesNothing() {
        val game = TestGame("Ann")
        game.ask("Ann" to RIGHT)
        val before = game.state
        game.tick()
        assertEquals(before, game.state)
    }

    // --- the end -------------------------------------------------------------------------------

    private fun TestGame.finish() {
        while (state.phase == GamePhase.ANSWER) {
            next()
            if (state.phase == GamePhase.READING) {
                pass(4_000)
                next()
            }
        }
        assertEquals(GamePhase.PODIUM, state.phase)
    }

    private fun TestGame.reveals(): List<List<Int>> = buildList {
        add(state.podium().map { it.place })
        while (state.phaseEndsAt != null) {
            pass(2_000)
            add(state.podium().map { it.place })
        }
    }

    @Test
    fun thePodiumGoesThirdThenSecondThenFirst() {
        val game = TestGame("Ann", "Ben", "Cal", "Dot", questions = 3)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to RIGHT, "Dot" to WRONG)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to WRONG, "Dot" to WRONG)
        game.ask("Ann" to WRONG, "Ben" to RIGHT, "Cal" to WRONG, "Dot" to WRONG)
        game.finish()
        assertEquals(listOf(emptyList(), listOf(3), listOf(3, 2), listOf(3, 2, 1)), game.reveals())
        assertEquals(listOf(listOf("Cal"), listOf("Ann"), listOf("Ben")), game.state.podium().map { it.names })
        assertEquals("not_now", refusal(game.state.next(game.state.phase, game.state.asking, game.now)))
    }

    @Test
    fun aTieForFirstMeansNoSecond() {
        val game = TestGame("Ann", "Ben", "Cal", questions = 1)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to WRONG)
        game.finish()
        assertEquals(listOf(emptyList(), listOf(3), listOf(3, 1)), game.reveals())
        assertEquals(listOf("Ann", "Ben"), game.state.podium().last().names)
    }

    @Test
    fun aPodiumForOneOrNobody() {
        val one = TestGame("Ann", questions = 1).apply { ask("Ann" to WRONG); finish() }
        assertEquals(listOf(emptyList(), listOf(1)), one.reveals())
        val nobody = TestGame(questions = 1).apply { ask(); finish() }
        assertEquals(listOf(emptyList()), nobody.reveals())
    }

    @Test
    fun thePodiumStaysAsItWasWhateverTheHostDoes() {
        val game = TestGame("Ann", "Ben", "Cal", "Dot", questions = 2)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to RIGHT)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT)
        game.finish()
        fun shown() = game.state.podium().map { it.place to it.names }
        game.pass(4_000)
        game.apply(game.state.remove("Cal"))
        game.apply(game.state.setHeadStart("Dot", HeadStartSize.LARGE))
        assertEquals(emptyList(), shown(), "first isn't given away early")
        game.pass(4_000)
        game.apply(game.state.remove("Ann"))
        game.apply(game.state.rename("Ben", "Benny"))
        assertEquals(listOf(1 to listOf("Benny")), shown())
        assertNull(game.state.phaseEndsAt)
    }

    @Test
    fun thePodiumWaitsForTheHost() {
        val game = TestGame("Ann", "Ben", questions = 1)
        game.ask("Ann" to RIGHT)
        game.finish()
        game.hostHere = false
        game.pass(60_000)
        assertEquals(emptyList(), game.state.podium())
        game.hostHere = true
        game.tick()
        assertEquals(listOf(2), game.state.podium().map { it.place })
        game.pass(4_000)
        assertEquals(listOf(2, 1), game.state.podium().map { it.place })
    }

    @Test
    fun awardsIgnoreHeadStarts() {
        val game = TestGame("Ann", "Ben", "Cal", questions = 5)
        game.apply(game.state.setHeadStart("Cal", HeadStartSize.LARGE))
        game.ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to WRONG)
        game.ask("Ann" to RIGHT, "Ben" to WRONG, "Cal" to WRONG)
        game.ask("Ann" to WRONG, "Ben" to RIGHT, "Cal" to RIGHT)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT) // Cal's silence ends a run
        game.ask("Ann" to WRONG, "Ben" to WRONG, "Cal" to RIGHT)
        assertEquals(GameAwardsDto(listOf("Ann", "Ben"), 3, listOf("Ann", "Ben"), 2), game.state.awards())
        val none = TestGame("Ann", questions = 2).apply { ask("Ann" to RIGHT) }
        assertEquals(GameAwardsDto(listOf("Ann"), 1, emptyList(), 0), none.state.awards(), "one is not a run")
        assertEquals(GameAwardsDto(emptyList(), 0, emptyList(), 0), TestGame("Ann").state.awards())
    }

    // --- again ------------------------------------------------------------------------------------

    /** Three players. The first [missedByOne] questions are missed by one of them, and the rest by nobody. */
    private fun played(questions: Int, missedByOne: Int) = TestGame("Ann", "Ben", "Cal", questions = questions).apply {
        repeat(questions) { ask("Ann" to RIGHT, "Ben" to RIGHT, "Cal" to if (it < missedByOne) WRONG else RIGHT) }
        finish()
    }

    @Test
    fun replaysWhatAThirdMissedWithNewScores() {
        val game = played(questions = 10, missedByOne = 6)
        game.apply(game.state.replay(game.now))
        assertEquals((0 until 6).map(::testQuestion), game.state.questions)
        assertEquals(GamePhase.READING to 0, game.state.phase to game.state.index)
        assertEquals(mapOf("Ann" to 0, "Ben" to 0, "Cal" to 0), game.scores())
        assertTrue(game.state.isReplay)
    }

    @Test
    fun orTheFiveMostMissedWhenFewerDid() {
        val names = Array(10) { "P$it" }
        val game = TestGame(*names, questions = 8)
        // Question q is missed by q players, so only 4, 5, 6 and 7 were missed by a third.
        repeat(8) { q -> game.ask(*names.mapIndexed { i, name -> name to if (i < q) WRONG else RIGHT }.toTypedArray()) }
        game.finish()
        game.apply(game.state.replay(game.now))
        assertEquals((3..7).map(::testQuestion), game.state.questions)
    }

    @Test
    fun whatAThirdMissedComesBeforeWhatMoreMissed() {
        val game = TestGame("P0", questions = 6)
        game.ask("P0" to WRONG)
        (1..9).forEach { game.join("P$it") }
        val all = (0..9).map { "P$it" }
        repeat(5) { game.ask(*all.mapIndexed { i, name -> name to if (i < 2) WRONG else RIGHT }.toTypedArray()) }
        game.finish()
        game.apply(game.state.replay(game.now))
        assertEquals((0..4).map(::testQuestion), game.state.questions)
    }

    @Test
    fun silenceIsAMissOnlyWhileSomeoneIsPlaying() {
        val game = TestGame("Ann", "Gone", questions = 5)
        game.ask("Ann" to RIGHT, "Gone" to RIGHT)
        game.ask("Ann" to RIGHT)
        game.ask("Ann" to RIGHT, "Gone" to RIGHT)
        game.join("Ben")
        game.ask("Ann" to RIGHT, "Ben" to RIGHT)
        game.ask("Ann" to RIGHT, "Ben" to RIGHT)
        game.finish()
        game.apply(game.state.replay(game.now))
        assertEquals(listOf(testQuestion(1)), game.state.questions)
    }

    @Test
    fun nothingMissedMeansNothingToReplay() {
        val game = played(questions = 3, missedByOne = 0)
        assertEquals(emptyList(), game.state.missed())
        assertEquals("nothing_missed", refusal(game.state.replay(game.now)))
        assertEquals("not_now", refusal(TestGame("Ann").state.replay(0)))
    }

    @Test
    fun aNewGameKeepsThePlayersAndTheirHeadStarts() {
        val game = played(questions = 3, missedByOne = 1)
        game.apply(game.state.setHeadStart("Ann", HeadStartSize.SMALL))
        game.apply(game.state.newGame())
        assertEquals(GamePhase.SETUP, game.state.phase)
        assertEquals(emptyList(), game.state.questions)
        assertEquals("no_questions", refusal(game.state.openLobby()))
        for (bad in listOf(testSettings.copy(seconds = 0), testSettings.copy(seconds = 45), testSettings.copy(questions = 0))) {
            assertEquals("bad_settings", refusal(game.state.withQuestions(List(20) { testQuestion(it) }, bad)))
        }
        val settings = testSettings.copy(seconds = 10)
        game.apply(game.state.withQuestions(List(20) { testQuestion(it) }, settings))
        game.apply(game.state.swap(2, testQuestion(50)))
        game.apply(game.state.newGame())
        assertEquals(20, game.state.questions.size, "a second tap loses nothing")
        assertEquals("no_such_question", refusal(game.state.swap(20, testQuestion(50))))
        game.apply(game.state.openLobby())
        assertEquals(GamePhase.LOBBY, game.state.phase)
        assertEquals(testQuestion(50), game.state.questions[2])
        assertEquals(10, game.state.settings.seconds)
        assertEquals(mapOf("Ann" to 1000, "Ben" to 0, "Cal" to 0), game.scores())
        assertEquals("not_now", refusal(game.state.withQuestions(emptyList(), settings)))
        assertEquals("not_now", refusal(game.state.swap(0, testQuestion(1))))
        game.next()
        assertEquals("not_now", refusal(game.state.newGame()), "a question is on screen")
    }
}
