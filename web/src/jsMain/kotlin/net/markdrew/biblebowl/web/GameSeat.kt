package net.markdrew.biblebowl.web

import kotlinx.browser.localStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * This browser's place in a live game: the game's [code], and the [key] that proves which player it is. Kept from just
 * before joining, so that trying again after a lost reply can't join twice, until the game is over.
 */
@Serializable
data class GameSeat(val code: String, val key: String, val hasJoined: Boolean = false) {

    fun save() = localStorage.setItem(KEY, Json.encodeToString(this))

    companion object {
        private const val KEY = "tbb.gameSeat"

        fun saved(): GameSeat? = localStorage.getItem(KEY)?.let { runCatching { Json.decodeFromString<GameSeat>(it) }.getOrNull() }

        /** A seat to join [code] with: the one already kept for it, or a new one. */
        fun at(code: String): GameSeat = saved()?.takeIf { it.code == code } ?: GameSeat(code, newKey()).also { it.save() }

        fun forget() = localStorage.removeItem(KEY)

        private fun newKey(): String {
            val bytes = js("Array.from(window.crypto.getRandomValues(new Uint8Array(16)))").unsafeCast<Array<Int>>()
            return bytes.joinToString("") { it.toString(16).padStart(2, '0') }
        }
    }
}
