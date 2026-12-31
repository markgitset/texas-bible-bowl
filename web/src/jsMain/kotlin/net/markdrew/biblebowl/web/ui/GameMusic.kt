package net.markdrew.biblebowl.web.ui

import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import net.markdrew.biblebowl.client.GameTune
import net.markdrew.biblebowl.client.thinkingSpeed
import org.w3c.dom.HTMLAudioElement
import org.w3c.dom.events.Event

private val TOUCHES = listOf("click", "touchend", "keydown")
private const val MUTED_KEY = "tbb.gameMusicMuted"
private const val VOLUME = 0.6
private const val TICK_MS = 50
private const val FADE_TICKS = 6
private const val OVERDUE_MS = 4_000 // the answer would be up by now, so the connection must be gone

/**
 * The big screen's music, from audio/<tune>.mp3 (audio/README.md says where each came from). A game goes on without it
 * if a file can't be played.
 */
class GameMusic {
    private val players = mutableMapOf<GameTune, HTMLAudioElement>()
    /** How far each tune has faded, counted here because an iPad ignores a player's volume. */
    private val faded = mutableMapOf<GameTune, Int>()
    private val unlocked = mutableSetOf<GameTune>()
    /** What the game last called for, and what is playing now, which goes on to something else when a tune ends. */
    private var called: GameTune? = null
    private var tune: GameTune? = null
    private var placesShown = 0
    private var hasBegun = false
    private var clockEnds: Double? = null
    private var clockSeconds = 1

    var isMuted = runCatching { localStorage.getItem(MUTED_KEY) }.getOrNull() != null
        private set

    private val ticking = window.setInterval({ tick() }, TICK_MS)

    /**
     * A browser may refuse to play anything until the page has been touched, as when it has just been loaded again.
     * Safari asks for a touch for each player, so the first one starts and stops them all, silently.
     */
    private val onTouch: (Event) -> Unit = {
        for ((each, player) in players) {
            if (each in unlocked || !player.paused) continue
            unlocked += each
            player.muted = true
            start(player)
            player.pause()
            player.muted = isMuted
        }
        tune?.takeIf { it.loops }?.let { resume(it) }
    }

    init {
        TOUCHES.forEach { document.addEventListener(it, onTouch, true) }
        GameTune.entries.forEach { playerOf(it) } // fetched now, to be there when their moment comes
    }

    /** Changes to [new], or fades to silence. The drums start over for each place the podium shows. */
    fun play(new: GameTune?, places: Int) {
        val isFirst = !hasBegun
        hasBegun = true
        if (new == called && (new != GameTune.DRUMROLL || places <= placesShown)) return
        called = new
        placesShown = places
        // A page loaded again when the winners are already up has nothing to announce.
        change(if (isFirst && new == GameTune.FANFARE) new.next else new)
    }

    private fun change(new: GameTune?) {
        if (new == tune && new?.loops == true) return
        tune = new
        if (new == null) return
        val player = playerOf(new)
        player.currentTime = 0.0
        player.volume = VOLUME
        faded.remove(new)
        player.playbackRate = 1.0
        resume(new)
    }

    /** Keeps the thinking tune in step with the question's clock; null while none is running. */
    fun clock(remainingMs: Long?, seconds: Int) {
        clockEnds = remainingMs?.let { nowMs() + it }
        clockSeconds = seconds
    }

    fun mute(muted: Boolean) {
        isMuted = muted
        players.values.forEach { it.muted = muted }
        runCatching { if (muted) localStorage.setItem(MUTED_KEY, "yes") else localStorage.removeItem(MUTED_KEY) }
    }

    fun close() {
        window.clearInterval(ticking)
        TOUCHES.forEach { document.removeEventListener(it, onTouch, true) }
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
        if (player.paused) start(player)
    }

    private fun start(player: HTMLAudioElement) {
        player.play().asDynamic().catch { _: dynamic -> }
    }

    private fun tick() {
        // Over, or the browser refused it.
        tune?.let { now ->
            val lastsMs = now.lastsMs ?: return@let
            if (playerOf(now).run { paused || currentTime * 1_000 >= lastsMs }) change(now.next)
        }
        for ((each, player) in players) {
            if (each == tune || player.paused) continue
            val ticks = (faded[each] ?: 0) + 1
            faded[each] = ticks
            if (ticks < FADE_TICKS) player.volume = VOLUME * (FADE_TICKS - ticks) / FADE_TICKS else player.pause()
        }
        if (tune == GameTune.THINKING) {
            val remainingMs = clockEnds?.let { it - nowMs() }?.takeIf { it > -OVERDUE_MS }
            playerOf(GameTune.THINKING).playbackRate = if (remainingMs == null) 1.0 else thinkingSpeed(remainingMs.toLong(), clockSeconds)
        }
    }
}
