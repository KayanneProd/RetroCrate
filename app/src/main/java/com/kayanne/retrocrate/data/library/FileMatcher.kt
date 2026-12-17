package com.kayanne.retrocrate.data.library

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.isSwitchFamily
import java.text.Normalizer

/**
 * Recognizes games that were already in the user's folders (copied over, or from another app), so
 * the Library shows them as games rather than bare files. Pure and conservative: a file maps to a
 * game only on a Switch Title ID or an exact normalized-title match on the same system — never a
 * fuzzy guess, so nothing is mislabeled.
 */
internal class FileMatcher(catalog: List<Game>) {

    private val byTitle: Map<Pair<Platform, String>, Game>
    private val byTitleId: Map<String, Game>

    init {
        val titles = HashMap<Pair<Platform, String>, Game>()
        val ids = HashMap<String, Game>()
        for (game in catalog) {
            for (key in titleKeys(game.title)) titles.putIfAbsent(game.platform to key, game)
            game.titleId?.lowercase()?.let { ids.putIfAbsent(it, game) }
        }
        byTitle = titles
        byTitleId = ids
    }

    fun match(fileName: String, platform: Platform): Game? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in NOT_GAMES) return null
        if (platform.isSwitchFamily) {
            TITLE_ID.find(fileName)?.value?.lowercase()?.let { tid -> matchTitleId(tid)?.let { return it } }
        }
        val stem = if (ext.isNotEmpty()) fileName.dropLast(ext.length + 1) else fileName
        return titleKeys(stem).firstNotNullOfOrNull { byTitle[platform to it] }
    }

    // An update or DLC file carries its own Title ID; fall back to the base game's.
    private fun matchTitleId(tid: String): Game? {
        byTitleId[tid]?.let { return it }
        val value = tid.toULongOrNull(16) ?: return null
        val base = value and 0xFFFuL.inv()
        byTitleId[base.toString(16).padStart(16, '0')]?.let { return it }
        val dlcBase = (base - 0x1000uL) and 0xFFFuL.inv()
        return byTitleId[dlcBase.toString(16).padStart(16, '0')]
    }

    companion object {
        // Switch program ids start 01, Switch 2 ones 04.
        private val TITLE_ID = Regex("\\b0[14][0-9A-Fa-f]{14}\\b")
        private val TAGS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
        private val TRAILING_ARTICLE = Regex("^(.*?),\\s*(the|a|an)\\b(.*)$", RegexOption.IGNORE_CASE)
        private val MARKS = Regex("\\p{Mn}+")
        private val NON_ALNUM = Regex("[^a-z0-9]")

        // Things that live in ROM folders but are never the game itself.
        private val NOT_GAMES = setOf(
            "txt", "nfo", "md", "pdf", "jpg", "jpeg", "png", "gif", "webp", "xml", "json", "dat",
            "srm", "sav", "state", "cht", "ips", "bps", "ups", "log", "ini", "cfg",
        )

        /** "Legend of Zelda, The - A Link to the Past (USA) [!]" and "The Legend of Zelda: A Link to the Past" meet here. */
        fun titleKeys(raw: String): List<String> {
            var t = TAGS.replace(raw, "").trim()
            TRAILING_ARTICLE.find(t)?.let { m -> t = "${m.groupValues[2]} ${m.groupValues[1]}${m.groupValues[3]}" }
            t = Normalizer.normalize(t.lowercase().replace("&", " and "), Normalizer.Form.NFD)
            val key = NON_ALNUM.replace(MARKS.replace(t, ""), "")
            if (key.isEmpty()) return emptyList()
            val bare = key.removePrefix("the")
            return if (bare != key && bare.isNotEmpty()) listOf(key, bare) else listOf(key)
        }
    }
}
