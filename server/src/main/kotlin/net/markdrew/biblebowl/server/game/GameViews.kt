package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.AheadDto
import net.markdrew.biblebowl.api.GameAnswerDto
import net.markdrew.biblebowl.api.GamePhase
import net.markdrew.biblebowl.api.GamePreviewDto
import net.markdrew.biblebowl.api.GameQuestionDto
import net.markdrew.biblebowl.api.HostPlayerDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.PlayerFinishDto
import net.markdrew.biblebowl.api.PlayerRaceDto
import net.markdrew.biblebowl.api.PlayerResultDto
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.PracticeQuestionDto
import net.markdrew.biblebowl.api.RaceAnswerDto
import net.markdrew.biblebowl.api.RaceMissDto
import net.markdrew.biblebowl.api.RaceTrackDto
import net.markdrew.biblebowl.api.StandingDto

/*
 * What each screen may see. A curious player can read everything sent to a browser, so the right answer, and anything
 * it could be worked out from, stays out of every view until the question ends. The one exception is the host's preview,
 * which shows the answers so that they can be checked before the game.
 */

private const val SHOWN_AT_THE_TOP = 5

/** The questions at the end of a game after which the standings stay hidden. */
private const val HIDDEN_AT_THE_END = 3

/** Shorter games hide them only after the last question. */
private const val SHORTEST_TO_HIDE_MORE = 10

private val GameState.areStandingsShown: Boolean
    get() = phase == GamePhase.ANSWER &&
        index < questions.size - if (questions.size >= SHORTEST_TO_HIDE_MORE) HIDDEN_AT_THE_END else 1

private val GameState.isPodiumDone: Boolean get() = phase == GamePhase.PODIUM && phaseEndsAt == null

private val GameState.hasQuestionOnScreen: Boolean
    get() = phase == GamePhase.READING || phase == GamePhase.ANSWERING || phase == GamePhase.ANSWER

private fun GameState.questionOnScreen(): GameQuestionDto? {
    if (!hasQuestionOnScreen) return null
    val asked = questions[index].asked
    return GameQuestionDto(asked.kind, asked.prompt, if (phase == GamePhase.READING) emptyList() else asked.choices)
}

private fun GameState.remainingMs(now: Long): Long? = when (phase) {
    GamePhase.ANSWERING -> phaseStartedAt + limitMs - now // without the extra time for late arrivals
    GamePhase.READING, GamePhase.ANSWER -> phaseEndsAt?.minus(now)
    GamePhase.SETUP, GamePhase.LOBBY, GamePhase.INTERRUPTED, GamePhase.PODIUM -> null
    GamePhase.COUNTDOWN -> phaseEndsAt?.minus(now)
    GamePhase.RACING -> phaseEndsAt?.minus(LATE_ARRIVALS_MS)?.minus(now) // null until the last minute
}?.coerceAtLeast(0)

private val GameState.number: Int get() = if (isRace || phase == GamePhase.SETUP || phase == GamePhase.LOBBY) 0 else index + 1

private val GameState.isRaceOn: Boolean get() = phase == GamePhase.COUNTDOWN || phase == GamePhase.RACING

fun GameState.hostView(now: Long, connected: Set<String>): HostViewDto = HostViewDto(
    code = code,
    phase = phase,
    asking = asking,
    settings = settings,
    number = number,
    total = questions.size,
    remainingMs = remainingMs(now),
    locked = locked,
    held = held,
    isReplay = isReplay,
    players = players.map { player ->
        HostPlayerDto(
            id = player.id,
            name = player.name,
            isTeam = player.isTeam,
            members = if (player.isTeam) player.members.map { it.name } else emptyList(),
            signedIn = player.members.any { it.personId != null },
            connected = player.id in connected,
            answered = hasQuestionOnScreen && index in player.answers,
            headStart = headStart(player),
            size = player.size,
            track = if (isRaceOn && !player.isWaiting) RaceTrackDto(run(player), racePlace(player)) else null,
        )
    },
    preview = if (phase != GamePhase.SETUP) emptyList() else questions.map { it.withItsAnswer() },
    question = questionOnScreen(),
    answer = if (phase == GamePhase.ANSWER) answerOnScreen() else null,
    top = if (!areStandingsShown) null else players.ranked(::score).take(SHOWN_AT_THE_TOP).map { (place, player) ->
        StandingDto(place, player.name, score(player))
    },
    podium = podium(),
    awards = if (isPodiumDone) awards() else null,
    canReplay = !isRace && isPodiumDone && missed().isNotEmpty(),
    mostMissed = if (isRace && isPodiumDone) mostMissed().map { it.withItsAnswer() } else emptyList(),
)

private fun GameQuestion.withItsAnswer() = GamePreviewDto(asked.kind, asked.prompt, asked.choices, asked.answer, asked.references)

private fun GameState.answerOnScreen(): GameAnswerDto {
    val asked = questions[index].asked
    val chosen = players.mapNotNull { it.answers[index]?.choice }.groupingBy { it }.eachCount()
    return GameAnswerDto(
        correctChoice = asked.rightChoice,
        answer = asked.answer,
        counts = asked.choices.indices.map { chosen[it] ?: 0 },
        references = asked.references,
        note = asked.note,
    )
}

/** Null when there's no such player, perhaps because the host removed them. */
fun GameState.playerView(playerId: String, now: Long): PlayerViewDto? {
    val player = players.find { it.id == playerId } ?: return null
    // Their score would otherwise jump the moment they answered right.
    val unseen = if (isAnswerShown) 0 else player.answers[index]?.points ?: 0
    val ranked = if (areStandingsShown) players.ranked(::score) else emptyList()
    val place = ranked.find { (_, each) -> each.id == playerId }?.first
    val finish = if (isPodiumDone) finishes.find { it.playerId == playerId } else null
    return PlayerViewDto(
        code = code,
        phase = phase,
        asking = asking,
        name = player.name,
        number = number,
        total = questions.size,
        remainingMs = remainingMs(now),
        headStart = headStart(player),
        score = if (isRace) 0 else score(player) - unseen,
        question = if (isRace) raceQuestion(player) else questionOnScreen(),
        chosen = if (hasQuestionOnScreen) player.answers[index]?.choice else null,
        result = if (phase != GamePhase.ANSWER || index < player.from) null else {
            val asked = questions[index].asked
            val answer = player.answers[index]
            PlayerResultDto(answer?.correct, answer?.points ?: 0, asked.rightChoice, asked.answer)
        },
        place = place,
        ahead = if (place == null) null else ranked.lastOrNull { it.first < place }?.let { (_, next) ->
            AheadDto(next.name, score(next) - score(player))
        },
        finish = finish?.let { PlayerFinishDto(it.place, of = finishes.size, right = player.right, asked = if (isRace) player.raced.size else questions.size - player.from) },
        isOver = isPodiumDone,
        race = if (isRace) raceView(player, now) else null,
    )
}

/** [player]'s own question. After a miss it goes out early, so that a slow connection doesn't make the wait longer. */
private fun GameState.raceQuestion(player: GamePlayer): GameQuestionDto? {
    if (phase != GamePhase.RACING || player.isWaiting || finishedAt(player) != null) return null
    val asked = questions[player.raced.lastOrNull()?.next ?: firstQuestion(player)].asked
    return GameQuestionDto(asked.kind, asked.prompt, asked.choices)
}

private fun GameState.raceView(player: GamePlayer, now: Long): PlayerRaceDto {
    val last = player.raced.lastOrNull()
    return PlayerRaceDto(
        toWin = settings.toWin,
        run = run(player),
        number = last?.let { it.number + 1 } ?: 0,
        last = last?.let { answer ->
            val asked = questions[answer.question].asked
            if (answer.correct) RaceAnswerDto(true, asked.prompt)
            else RaceAnswerDto(false, asked.prompt, asked.answer, RaceMissDto(asked.choices, chosen = answer.choice, correctChoice = asked.rightChoice))
        },
        pauseMs = racePauseMs(player, now),
        place = racePlace(player),
        isWaiting = player.isWaiting,
    )
}

/** Every question in a live game has choices. */
private val PracticeQuestionDto.rightChoice: Int get() = checkNotNull(correctChoice)
