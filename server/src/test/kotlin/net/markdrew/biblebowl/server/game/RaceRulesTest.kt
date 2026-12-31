package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.GameAwardsDto
import net.markdrew.biblebowl.api.GameMode
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.HeadStartSize
import net.markdrew.biblebowl.api.RACE_TO_WIN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun raceGame(vararg names: String, questions: Int = 12, toWin: Int = 5) =
    TestGame(*names, questions = questions, settings = testSettings.copy(mode = GameMode.RACE, toWin = toWin))

/** Through the 3-2-1. */
internal fun TestGame.startRace() {
    next()
    check(state.phase == GamePhase.COUNTDOWN) { state.phase }
    pass(3_000)
    check(state.phase == GamePhase.RACING) { state.phase }
}

internal fun TestGame.tryRace(name: String, choice: Int, number: Int = player(name).raced.size) =
    state.raceAnswer(name, state.asking, number, choice, elapsedMs = 900, now)

/** One second for each answer, and three more after a miss. */
internal fun TestGame.race(name: String, vararg choices: Int) {
    for (choice in choices) {
        if (player(name).raced.lastOrNull()?.correct == false) pass(3_000)
        pass(1_000)
        apply(tryRace(name, choice))
    }
}

internal fun TestGame.win(name: String) = race(name, *IntArray(state.settings.toWin - state.run(player(name))) { RIGHT })

class RaceRulesTest {

    private fun refusal(result: GameResult) = assertIs<GameResult.Refused>(result).code
    private fun TestGame.runs() = state.players.associate { it.name to state.run(it) }
    private fun TestGame.places() = state.finishes.map { it.place to it.playerId }

    // --- head starts ----------------------------------------------------------------------

    @Test
    fun headStartsKeepRacesFairWhateverTheNumberToWin() {
        val shares = listOf(90, 85, 80, 70, 60, 55)
        val expected = mapOf(
            5 to listOf(0, 0, 0, 0, 1, 2),
            7 to listOf(0, 0, 1, 1, 2, 3),
            10 to listOf(0, 1, 2, 3, 4, 5),
            15 to listOf(0, 2, 4, 6, 8, 9),
            20 to listOf(0, 4, 7, 9, 11, 13),
        )
        for ((toWin, starts) in expected) assertEquals(starts, shares.map { raceStart(it, toWin) }, "to $toWin")
        for (toWin in RACE_TO_WIN) {
            val all = (0..100).map { raceStart(it, toWin) }
            assertEquals(all.sortedDescending(), all, "knowing more never helps, to $toWin")
            assertTrue(all.first() < toWin)
        }
    }

    @Test
    fun headStartsBeginAtTheseShares() = assertEquals(
        listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5),
        listOf(100, 90, 89, 85, 84, 75, 74, 65, 64, 60, 59, 0).map { raceStart(it, 10) },
    )

    @Test
    fun theHostsSizesAreThreeOfThose() =
        assertEquals(listOf(0, 2, 3, 5), HeadStartSize.entries.map { raceStart(it, 10) })

    @Test
    fun aTeamStartsAtItsMembersAverage() {
        val game = raceGame("Ann", toWin = 10)
        fun team(vararg shares: Int?) =
            game.solo("Team").copy(isTeam = true, members = shares.map { GameMember("m", it?.let { "p$it" }, it) })
        fun start(vararg shares: Int?) = game.state.raceStart(team(*shares))
        assertEquals(4, start(55, 70), "5 and 3")
        assertEquals(3, start(55, null), "5 and a guest's 0 make 2.5, which rounds up")
        assertEquals(1, start(80, null, null), "2, 0 and 0")
        assertEquals(5, game.state.raceStart(team(80).copy(size = HeadStartSize.LARGE)))
        game.state = game.state.copy(settings = game.state.settings.copy(headStarts = false))
        assertEquals(0, start(55, 70))
    }

    // --- the questions each player gets ---------------------------------------------------

    @Test
    fun everyQuestionComesOnceBeforeAnyComesAgain() {
        val deck = RaceDeck(count = 9, seed = 5)
        val asked = List(27) { deck.current.also { deck.answer(true) } }
        for (pass in asked.chunked(9)) assertEquals((0..8).toSet(), pass.toSet())
        assertTrue(asked.zipWithNext().all { (one, next) -> one != next })
    }

    @Test
    fun aMissedQuestionComesBackAfterFourOthers() {
        for (count in listOf(5, 6, 30)) for (right in 0..40) for (seed in 0L..20) {
            val deck = RaceDeck(count, seed)
            repeat(right) { deck.answer(true) }
            val missed = deck.current
            deck.answer(false)
            val next = List(5) { deck.current.also { deck.answer(true) } }
            assertEquals(missed, next.last(), "$count questions, after $right")
            assertEquals(5, next.toSet().size)
        }
    }

    @Test
    fun missingEverythingNeverAsksTheSameThingTwiceRunning() {
        for (seed in 0L..50) {
            val deck = RaceDeck(count = 5, seed = seed)
            val asked = List(60) { deck.current.also { deck.answer(false) } }
            assertTrue(asked.zipWithNext().all { (one, next) -> one != next })
        }
    }

    @Test
    fun everyoneGetsTheSameOrderAndANewOneEachRace() {
        val game = raceGame("Ann", "Ben", questions = 100)
        game.startRace()
        fun order(name: String): List<Int> {
            val deck = game.state.deck(game.player(name))
            return List(20) { deck.current.also { deck.answer(true) } }
        }
        val first = order("Ann")
        assertEquals(first, order("Ann"))
        assertEquals(first, order("Ben"))
        game.win("Ann")
        game.pass(62_000)
        game.apply(game.state.raceAgain())
        game.startRace()
        assertNotEquals(first, order("Ann"))
    }

    @Test
    fun aMissOnlyPutsOffWhatIsNewToThatPlayer() {
        for (seed in 0L..20) {
            val order = RaceDeck(count = 30, seed).let { deck -> List(30) { deck.current.also { deck.answer(true) } } }
            val deck = RaceDeck(count = 30, seed)
            val missing = List(30) { number -> deck.current.also { deck.answer(correct = number % 3 != 0) } }
            assertEquals(order.take(missing.distinct().size), missing.distinct())
        }
    }

    // --- racing ---------------------------------------------------------------------------

    @Test
    fun everyoneStartsTogetherAfterThreeTwoOne() {
        val game = raceGame("Ann")
        game.next()
        assertEquals(GamePhase.COUNTDOWN, game.state.phase)
        assertEquals("too_early", refusal(game.tryRace("Ann", RIGHT)))
        game.pass(2_999)
        assertEquals(GamePhase.COUNTDOWN, game.state.phase)
        game.pass(1)
        assertEquals(GamePhase.RACING, game.state.phase)
        assertNull(game.state.phaseEndsAt, "a race goes on until someone wins")
        game.pass(3_600_000)
        assertEquals(GamePhase.RACING, game.state.phase)
    }

    /** A new version could order them differently, and take over in the middle of a race. */
    @Test
    fun anAnswerIsToTheQuestionThatWasShown() {
        val game = raceGame("Ann", questions = 30)
        game.startRace()
        game.race("Ann", RIGHT)
        val shown = (game.player("Ann").raced.single().next + 7) % 30
        game.state = game.state.copy(players = game.state.players.map { it.copy(raced = it.raced.map { answer -> answer.copy(next = shown) }) })
        game.race("Ann", RIGHT)
        assertEquals(shown, game.player("Ann").raced.last().question)
    }

    @Test
    fun aMissGoesBackToTheHeadStart() {
        val game = raceGame("Ann", toWin = 10)
        game.join("Ben", share = 70)
        game.startRace()
        game.race("Ann", RIGHT, RIGHT)
        game.race("Ben", RIGHT, RIGHT)
        assertEquals(mapOf("Ann" to 2, "Ben" to 5), game.runs())
        game.race("Ann", WRONG)
        game.race("Ben", WRONG)
        assertEquals(mapOf("Ann" to 0, "Ben" to 3), game.runs())
        game.race("Ben", WRONG)
        assertEquals(3, game.runs()["Ben"])
    }

    @Test
    fun eachAnswerIsToThePlayersOwnQuestion() {
        val game = raceGame("Ann")
        game.startRace()
        val deck = game.state.deck(game.player("Ann"))
        repeat(12) { n ->
            val shown = game.player("Ann").raced.lastOrNull()?.next ?: game.state.firstQuestion(game.player("Ann"))
            assertEquals(deck.current, shown)
            val right = n % 3 != 1
            game.race("Ann", if (right) RIGHT else WRONG)
            assertEquals(shown, game.player("Ann").raced.last().question)
            deck.answer(right)
        }
    }

    @Test
    fun theSameAnswerSentAgainCountsOnce() {
        val game = raceGame("Ann")
        game.startRace()
        game.race("Ann", RIGHT)
        val before = game.state
        game.apply(game.tryRace("Ann", WRONG, number = 0))
        assertEquals(before, game.state)
        assertEquals("not_now", refusal(game.tryRace("Ann", RIGHT, number = 2)))
        assertEquals("no_such_choice", refusal(game.tryRace("Ann", 4)))
        assertEquals("not_playing", refusal(game.state.raceAnswer("Nobody", game.state.asking, 0, RIGHT, 0, game.now)))
        assertEquals("question_over", refusal(game.state.raceAnswer("Ann", game.state.asking - 1, 1, RIGHT, 0, game.now)))
    }

    @Test
    fun aMissCostsThreeSecondsEvenAfterReloading() {
        val game = raceGame("Ann")
        game.startRace()
        game.race("Ann", WRONG)
        game.pass(2_000)
        assertEquals("too_early", refusal(game.tryRace("Ann", RIGHT)))
        game.pass(1_000)
        game.apply(game.tryRace("Ann", RIGHT))
        game.apply(game.tryRace("Ann", RIGHT)) // no wait after a right answer
        assertEquals(2, game.runs()["Ann"])
    }

    @Test
    fun timeTakenIsAtMostAMinuteAndNeverMoreThanPassed() {
        val game = raceGame("Ann")
        game.startRace()
        game.pass(5_000)
        fun answer(claimed: Long) = game.apply(game.state.raceAnswer("Ann", game.state.asking, game.player("Ann").raced.size, RIGHT, claimed, game.now))
        answer(50_000)
        game.pass(600_000)
        answer(590_000)
        answer(-5)
        assertEquals(listOf(5_000L, 60_000, 0), game.player("Ann").raced.map { it.elapsedMs })
    }

    // --- the end ----------------------------------------------------------------------------

    @Test
    fun aWinnerGivesTheOthersOneMoreMinute() {
        val game = raceGame("Ann", "Ben", "Cal")
        game.startRace()
        game.race("Ben", RIGHT, RIGHT)
        game.win("Ann")
        val won = game.now
        game.pass(400)
        assertEquals(won + 62_000, game.state.phaseEndsAt, "from the winning answer, and two seconds for late arrivals")
        assertEquals("question_over", refusal(game.tryRace("Ann", RIGHT)), "finished")
        game.pass(50_000)
        game.race("Ben", RIGHT, RIGHT, RIGHT)
        game.tick()
        assertEquals(won + 62_000, game.state.phaseEndsAt, "a second one doesn't add time")
        game.now = won + 61_900
        game.tick()
        game.apply(game.tryRace("Cal", RIGHT))
        game.pass(100)
        assertEquals("question_over", refusal(game.tryRace("Cal", RIGHT)))
        assertEquals(GamePhase.PODIUM, game.state.phase)
        assertEquals(listOf(1 to "Ann", 2 to "Ben", 3 to "Cal"), game.places())
        assertEquals(listOf(7_000L, null), listOf(game.state.finishes[0].timeMs, game.state.finishes[2].timeMs))
    }

    @Test
    fun anAnswerAfterTheMinuteIsRefusedBeforeATickNotices() {
        val game = raceGame("Ann")
        game.startRace()
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.now += 62_000
        assertEquals("question_over", refusal(game.tryRace("Ann", RIGHT)))
    }

    @Test
    fun theRaceEndsOnceNobodyIsLeftRacing() {
        val game = raceGame("Ann", "Ben", "Gone")
        game.startRace()
        game.connected = setOf("Ann", "Ben")
        game.win("Ann")
        game.pass(1_000)
        assertEquals(GamePhase.RACING, game.state.phase)
        game.win("Ben")
        game.tick()
        assertEquals(GamePhase.PODIUM, game.state.phase)
    }

    @Test
    fun aRaceNobodyHasWonWaitsForPhonesToComeBack() {
        val game = raceGame("Ann")
        game.startRace()
        game.connected = emptySet()
        game.pass(100_000)
        assertEquals(GamePhase.RACING, game.state.phase)
    }

    @Test
    fun theHostCanStartTheLastMinuteOnce() {
        val game = raceGame("Ann", "Ben", "Cal", "Dee")
        assertEquals("not_now", refusal(game.state.lastMinute(game.state.asking, game.now)))
        game.startRace()
        game.race("Ann", RIGHT, RIGHT, RIGHT, WRONG)
        game.race("Ben", RIGHT, RIGHT, RIGHT)
        game.race("Cal", RIGHT)
        game.race("Dee", WRONG)
        assertEquals("not_now", refusal(game.state.lastMinute(game.state.asking - 1, game.now)))
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        val ends = game.state.phaseEndsAt
        assertEquals(game.now + 62_000, ends)
        game.pass(10_000)
        assertEquals("not_now", refusal(game.state.lastMinute(game.state.asking, game.now)))
        game.pass(52_000)
        assertEquals(listOf(1 to "Ann", 1 to "Ben", 3 to "Cal"), game.places(), "Dee got nothing right, so has no place")
        assertEquals(listOf(3, 3, 1), game.state.finishes.map { it.score })
    }

    @Test
    fun aHeadStartAloneIsNoPlace() {
        val game = raceGame("Ann", toWin = 10)
        game.join("Ben", share = 55)
        game.startRace()
        game.race("Ann", RIGHT)
        game.race("Ben", WRONG)
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.pass(62_000)
        assertEquals(listOf(1 to "Ann"), game.places())
    }

    @Test
    fun aRaceWithNoRightAnswersStillEnds() {
        val game = raceGame("Ann")
        game.startRace()
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.pass(62_000)
        assertEquals(GamePhase.PODIUM to null, game.state.phase to game.state.phaseEndsAt)
        assertEquals(emptyList(), game.state.podium())
        assertEquals(emptyList(), game.state.mostMissed())
    }

    @Test
    fun aRemovedWinnerLeavesTheClockRunning() {
        val game = raceGame("Ann", "Ben", "Cal")
        game.startRace()
        game.win("Ann")
        game.tick()
        val ends = game.state.phaseEndsAt
        game.apply(game.state.remove("Ann"))
        game.race("Ben", RIGHT)
        assertEquals(ends, game.state.phaseEndsAt)
        game.win("Cal")
        game.pass(checkNotNull(ends) - game.now)
        assertEquals(listOf(1 to "Cal", 2 to "Ben"), game.places())
    }

    // --- nobody was running it --------------------------------------------------------------

    @Test
    fun theCountdownAndTheLastMinuteStartAgainIfNoServerWasThere() {
        val game = raceGame("Ann", "Ben")
        game.next()
        game.pass(30_000)
        assertEquals(GamePhase.COUNTDOWN to game.now + 3_000, game.state.phase to game.state.phaseEndsAt)
        game.pass(3_000)
        game.race("Ann", RIGHT)
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.pass(90_000)
        assertEquals(GamePhase.RACING to game.now + 62_000, game.state.phase to game.state.phaseEndsAt)
        assertEquals(1, game.runs()["Ann"])
    }

    @Test
    fun aWinNobodyNoticedStillGivesAWholeMinute() {
        val game = raceGame("Ann", "Ben")
        game.startRace()
        game.win("Ann")
        game.pass(200_000)
        assertEquals(game.now + 62_000, game.state.phaseEndsAt)
    }

    // --- coming and going ---------------------------------------------------------------------

    @Test
    fun latecomersRaceUntilTheLastMinute() {
        val game = raceGame("Ann", "Ben")
        game.startRace()
        game.race("Ann", RIGHT)
        game.join("Late")
        game.race("Late", RIGHT)
        game.apply(game.state.lastMinute(game.state.asking, game.now))
        game.join("Later")
        assertEquals(true, game.player("Later").isWaiting)
        assertEquals("question_over", refusal(game.tryRace("Later", RIGHT)))
        game.connected = setOf("Later")
        game.tick()
        assertEquals(GamePhase.PODIUM, game.state.phase, "nobody waits for someone who isn't racing")
        game.join("Latest")
        assertEquals(setOf("Ann", "Late"), game.places().map { it.second }.toSet())
        game.apply(game.state.raceAgain())
        assertEquals(GamePhase.LOBBY, game.state.phase)
        assertTrue(game.state.players.none { it.isWaiting })
    }

    @Test
    fun aHeadStartCannotChangeDuringARace() {
        val game = raceGame("Ann")
        game.apply(game.state.setHeadStart("Ann", HeadStartSize.LARGE))
        game.startRace()
        assertEquals("not_now", refusal(game.state.setHeadStart("Ann", HeadStartSize.NONE)))
        assertEquals("not_now", refusal(game.state.newGame()))
        assertEquals("not_now", refusal(game.state.raceAgain()))
    }

    // --- afterward ------------------------------------------------------------------------------

    @Test
    fun theAwardsIgnoreHeadStarts() {
        val game = raceGame("Ann", "Ben", questions = 5)
        game.join("Cal", share = 55)
        game.startRace()
        game.race("Ann", RIGHT, RIGHT, RIGHT, RIGHT)
        game.race("Ben", WRONG, RIGHT, RIGHT, RIGHT, RIGHT, RIGHT)
        game.race("Cal", WRONG)
        game.pass(62_000)
        assertEquals(GameAwardsDto(mostRight = listOf("Ben"), right = 5, comeback = listOf("Ben")), game.state.awards())
    }

    @Test
    fun theMostMissedAreJudgedByFirstTriesAndNotByOnePersonsMiss() {
        val game = raceGame(*Array(4) { "P$it" }, questions = 5, toWin = 20)
        game.startRace()
        val hard = 2
        // Everyone misses question 2, and one of them also misses question 4 on its first try.
        for (name in game.state.players.map { it.name }) while (game.player(name).raced.map { it.question }.toSet().size < 5) {
            val player = game.player(name)
            val question = player.raced.lastOrNull()?.next ?: game.state.firstQuestion(player)
            val isFirst = player.raced.none { it.question == question }
            game.race(name, if (question == hard || (question == 4 && name == "P0" && isFirst)) WRONG else RIGHT)
        }
        assertEquals(listOf("Prompt 2", "Prompt 4"), game.state.mostMissed().map { it.asked.prompt })
    }

    @Test
    fun onePersonsMissDoesNotOutrankAQuestionThatMostPeopleMissed() {
        val game = raceGame("Ann", "Ben", "Cal", "Dee", questions = 5)
        fun tried(name: String, vararg tries: Pair<Int, Boolean>) = game.player(name).copy(
            raced = tries.mapIndexed { number, (question, right) -> RaceAnswer(number, question, if (right) RIGHT else WRONG, right, 0, 0, 0, 0, 0) },
        )
        game.state = game.state.copy(
            players = listOf(
                tried("Ann", 0 to false, 1 to false), tried("Ben", 1 to false), tried("Cal", 1 to false), tried("Dee", 1 to true),
            ),
        )
        assertEquals(listOf("Prompt 1", "Prompt 0"), game.state.mostMissed().map { it.asked.prompt })
    }

    @Test
    fun aQuestionThatOnlyOnePlayerWasAskedComesLast() {
        val names = List(8) { "P$it" }
        val game = raceGame(*names.toTypedArray())
        fun tries(vararg tries: Pair<Int, Boolean>) = tries.mapIndexed { number, (question, right) ->
            RaceAnswer(number, question, choice = 0, correct = right, elapsedMs = 900, answeredAt = 0, run = 0, best = 0, next = 0)
        }
        game.state = game.state.copy(players = game.state.players.mapIndexed { index, player ->
            player.copy(raced = if (index == 0) tries(0 to false, 1 to false) else tries(0 to (index >= 4)))
        })
        assertEquals(listOf("Prompt 0", "Prompt 1"), game.state.mostMissed().map { it.asked.prompt })
    }

    // --- expected shares --------------------------------------------------------------------------

    private fun TestGame.endRace() {
        if (state.phase == GamePhase.RACING && state.phaseEndsAt == null) apply(state.lastMinute(state.asking, now))
        pass(62_000)
        check(state.phase == GamePhase.PODIUM)
    }

    private fun TestGame.share(name: String) = player(name).members.single().share

    @Test
    fun winningCleanlyShrinksAHeadStart() {
        val game = raceGame(toWin = 10)
        game.join("Ann", share = 55)
        game.startRace()
        game.win("Ann")
        game.endRace()
        assertEquals(listOf(MovedShare("p-Ann", before = 55, isKept = false, after = 60)), game.state.newShares())
        game.apply(game.state.raceAgain())
        assertEquals(60, game.share("Ann"))
        assertEquals(4, game.state.raceStart(game.player("Ann")))
    }

    /** Misses questions the first time and gets them right after that, until [name] has met [total] in this open game. */
    private fun TestGame.meet(name: String, total: Int) {
        while (true) {
            val now = player(name)
            val met = now.tally.met + now.raced.map { state.questions[it.question].asked.itemKey }
            if (met.size == total) return
            val next = now.raced.lastOrNull()?.next ?: state.firstQuestion(now)
            race(name, if (state.questions[next].asked.itemKey in met) RIGHT else WRONG)
        }
    }

    @Test
    fun tenFirstTriesAcrossRacesAreEnough() {
        val game = raceGame(questions = 40, toWin = 20)
        game.join("Ann", share = 80)
        for ((total, share) in listOf(5 to 80, 9 to 80, 10 to 75)) {
            game.startRace()
            game.meet("Ann", total)
            game.endRace()
            game.apply(game.state.raceAgain())
            assertEquals(share, game.share("Ann"), "after $total")
        }
    }

    @Test
    fun sittingOutARaceChangesNothing() {
        val game = raceGame("Ben")
        game.join("Ann", share = 75)
        // An earlier race said about 70, and then a question-by-question game moved it up.
        val tally = RaceTally(met = List(10) { "asked $it" }.toSet(), firstRight = 7, moved = 1)
        game.state = game.state.copy(players = game.state.players.map { if (it.id == "Ann") it.copy(tally = tally) else it })
        game.startRace()
        game.race("Ben", RIGHT)
        game.endRace()
        assertEquals(emptyList(), game.state.newShares())
    }

    @Test
    fun whatWasAskedInTheOtherKindOfGameIsNoFirstTry() {
        val game = TestGame("Ann", questions = 12)
        val questions = game.state.questions
        game.state = game.state.copy(phase = GamePhase.PODIUM, index = 11, podiumShown = 3)
        game.apply(game.state.newGame())
        game.state = game.state.copy(settings = testSettings.copy(mode = GameMode.RACE, toWin = 5), questions = questions, phase = GamePhase.LOBBY)
        game.startRace()
        game.race("Ann", RIGHT)
        val ann = game.player("Ann")
        assertFalse(game.state.isFirstTry(ann, ann.raced.single()))
    }

    @Test
    fun oneOpenGameMovesAShareByFiveAtMost() {
        val game = raceGame(questions = 12, toWin = 5)
        game.join("Ann", share = 60)
        repeat(3) {
            game.startRace()
            game.win("Ann")
            game.endRace()
            game.apply(game.state.raceAgain())
            assertEquals(65, game.share("Ann"))
        }
    }

    @Test
    fun repeatsSayNothingAboutAPlayer() {
        val game = raceGame(questions = 5, toWin = 20)
        game.join("Ann", share = 80)
        game.startRace()
        // Every first try missed, and everything right after that.
        while (game.state.finishedAt(game.player("Ann")) == null) {
            val player = game.player("Ann")
            val question = player.raced.lastOrNull()?.next ?: game.state.firstQuestion(player)
            game.race("Ann", if (player.raced.none { it.question == question }) WRONG else RIGHT)
        }
        game.endRace()
        assertEquals(75, game.state.newShares().single().after)
    }

    @Test
    fun teamsAndGuestsMoveNothing() {
        val game = raceGame("Guest")
        game.apply(game.state.join(game.solo("Team", 60).copy(isTeam = true)))
        game.connected += "Team"
        game.startRace()
        game.win("Guest")
        game.win("Team")
        game.endRace()
        assertEquals(emptyList(), game.state.newShares())
    }

    // --- setting one up -------------------------------------------------------------------------

    private fun setUp(questions: List<GameQuestion>, toWin: Int = 10) =
        GameState("", "host", "acts", testSettings).withQuestions(questions, testSettings.copy(mode = GameMode.RACE, toWin = toWin))

    @Test
    fun aRaceNeedsFiveQuestionsAndFourAnswers() {
        assertIs<GameResult.Ok>(setUp(List(5) { testQuestion(it) }))
        assertEquals("too_few", refusal(setUp(List(4) { testQuestion(it) })))
        val same = List(20) { n -> testQuestion(n).run { copy(asked = asked.copy(choices = asked.choices.map { it.replace("$n", "${n % 3}") })) } }
        assertEquals("too_few", refusal(setUp(same)), "three answers would do for them all")
    }

    @Test
    fun theHostSetsHowManyWin() {
        for (toWin in listOf(5, 20)) assertIs<GameResult.Ok>(setUp(List(5) { testQuestion(it) }, toWin))
        for (toWin in listOf(4, 21)) assertEquals("bad_settings", refusal(setUp(List(5) { testQuestion(it) }, toWin)))
    }
}
