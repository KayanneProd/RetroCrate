package com.kayanne.retrocrate.data.source.popularity

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** How much attention a game's Wikipedia article got over the last 30 days. */
@Serializable
data class WikiStat(
    val views: Int,
    // The article the title resolved to: two catalog titles can land on the same one
    // ("Pokémon Red" and "Pokémon Blue"), and then they count once.
    val article: String,
    // The year in the article's description ("1994 video game"), used to pick the right platform's
    // copy of a game that was on several.
    val year: Int? = null,
)

/**
 * Parses MediaWiki `action=query&prop=pageviews|description` responses. Pure, so it's tested on
 * real captured responses.
 */
internal object WikiPageviews {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * What each requested title resolved to. A title maps to null when there's no article, or the
     * article isn't about a single video game (a film, a person, a series, a disambiguation page).
     * Titles that hit an article that isn't a game are also returned in [Result.notAGame], so the
     * caller can try them again as "Title (video game)".
     */
    fun parse(body: String, requested: List<String>): Result {
        val query = json.parseToJsonElement(body).jsonObject["query"]?.jsonObject ?: return Result(emptyMap(), emptyList())
        val normalized = query.mapping("normalized")
        val redirects = query.mapping("redirects")
        val pages = query["pages"]?.jsonArray.orEmpty().map { it.jsonObject }
            .associateBy { it["title"]?.jsonPrimitive?.contentOrNull.orEmpty() }

        val stats = HashMap<String, WikiStat?>()
        val notAGame = mutableListOf<String>()
        for (title in requested) {
            var resolved = normalized[title] ?: title
            resolved = redirects[resolved] ?: resolved
            val page = pages[resolved]
            if (page == null || page["missing"] != null || page["invalid"] != null) {
                stats[title] = null
                continue
            }
            val description = page["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!isSingleGame(description)) {
                stats[title] = null
                notAGame += title
                continue
            }
            val views = (page["pageviews"] as? JsonObject)?.values
                ?.sumOf { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() ?: 0 } ?: 0
            stats[title] = WikiStat(views = views, article = resolved, year = yearIn(description))
        }
        return Result(stats, notAGame)
    }

    data class Result(val stats: Map<String, WikiStat?>, val notAGame: List<String>)

    // "1995 video game", "2009 first-person shooter video game", "Action-adventure video game" yes;
    // "1992 film", "DC Comics superhero", "Video game series", "List of …" no.
    fun isSingleGame(description: String): Boolean {
        val d = description.lowercase()
        if ("video game" !in d) return false
        return listOf("series", "franchise", "list of", "character", "company", "developer", "publisher", "console")
            .none { it in d }
    }

    fun yearIn(description: String): Int? =
        Regex("\\b(19[5-9]\\d|20\\d\\d)\\b").find(description)?.value?.toIntOrNull()

    private fun JsonObject.mapping(key: String): Map<String, String> =
        this[key]?.jsonArray.orEmpty().mapNotNull { element ->
            val obj = element.jsonObject
            val from = obj["from"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val to = obj["to"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            from to to
        }.toMap()
}
