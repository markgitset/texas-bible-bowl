package net.markdrew.biblebowl.web.ui

import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import net.markdrew.biblebowl.client.GameTune
import net.markdrew.biblebowl.client.thinkingSpeed
import org.w3c.dom.HTMLAudioElement
import org.w3c.dom.events.Event

private const val MUTED_KEY = "tbb.gameMusicMuted"
private const val VOLUME = 0.6
private const val TICK_MS = 50
private const val FADE_STEP = 0.1

/**
 * The big screen's music, from audio/<tune>.mp3 (audio/README.md says where each came from). A game goes on without it
 * if a file can't be played.
 */
class GameMusic {
    private val players = mutableMapOf<GameTune, HTMLAudioElement>()
    private var tune: GameTune? = null
    private var placesShown = 0
    private var hasBegun = false
    private var clockEnds = 0.0
    private var clockSeconds = 1

    var isMuted = localStorage.getItem(MUTED_KEY) != null
        private set

    private val ticking = window.setInterval({ tick() }, TICK_MS)

    /** A browser may refuse to play anything until the page has been touched, as when it has just been loaded again. */
    private val onTouch: (Event) -> Unit = { tune?.takeIf { it.loops }?.let { resume(it) } }

    init {
        document.addEventListener("click", onTouch)
        document.addEventListener("keydown", onTouch)
        GameTune.entries.forEach { playerOf(it) } // fetched now, to be there when their moment comes
    }

    /** Changes to [new], or fades to silence. The drums start over for each place the podium shows. */
    fun play(new: GameTune?, places: Int) {
        val isFirst = !hasBegun
        hasBegun = true
        if (new == tune && (new != GameTune.DRUMROLL || places == placesShown)) return
        tune = new
        placesShown = places
        // A page loaded again when the winners are already up has nothing to announce.
        if (new == null || (isFirst && !new.loops)) return
        val player = playerOf(new)
        player.currentTime = 0.0
        player.volume = VOLUME
        player.playbackRate = 1.0
        resume(new)
    }

    /** Keeps the thinking tune in step with the question's clock. */
    fun clock(remainingMs: Long, seconds: Int) {
        clockEnds = nowMs() + remainingMs
        clockSeconds = seconds
    }

    fun mute(muted: Boolean) {
        isMuted = muted
        if (muted) localStorage.setItem(MUTED_KEY, "yes") else localStorage.removeItem(MUTED_KEY)
        players.values.forEach { it.muted = muted }
    }

    fun close() {
        window.clearInterval(ticking)
        document.removeEventListener("click", onTouch)
        document.removeEventListener("keydown", onTouch)
        players.values.forEach { it.pause() }
    }

    private fun playerOf(tune: GameTune): HTMLAudioElement = players.getOrPut(tune) {
        (document.createElement("audio") as HTMLAudioElement).apply {
            src = "audio/${tune.name.lowercase()}.mp3"
            preload = "auto"
            loop = tune.loops
            muted = isMuted
        }
    }

    private fun resume(tune: GameTune) {
        val player = players[tune] ?: return
        if (player.paused && !player.ended) player.play().asDynamic().catch { _: dynamic -> }
    }

    private fun tick() {
        for ((each, player) in players) {
            if (each == tune || player.paused) continue
            if (player.volume > FADE_STEP) player.volume -= FADE_STEP else player.pause()
        }
        if (tune == GameTune.THINKING) {
            players[GameTune.THINKING]?.playbackRate = thinkingSpeed((clockEnds - nowMs()).toLong(), clockSeconds)
        }
    }
}
