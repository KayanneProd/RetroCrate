package com.kayanne.retrocrate.data.download

/**
 * A game can have more than one download: the game itself, plus updates, DLC or another version.
 * The game's own download is keyed by its id (as it always was); every extra gets its own key,
 * "gameId::label-slug", so it runs, finishes and is remembered alongside the game, not instead of it.
 */
object DownloadKeys {
    private const val SEPARATOR = "::"

    fun extra(gameId: String, label: String): String {
        val slug = label.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "extra" }
        return "$gameId$SEPARATOR$slug"
    }

    fun gameId(key: String): String = key.substringBefore(SEPARATOR)

    fun isExtra(key: String): Boolean = key.contains(SEPARATOR)

    fun isExtraOf(key: String, gameId: String): Boolean = key.startsWith("$gameId$SEPARATOR")
}
