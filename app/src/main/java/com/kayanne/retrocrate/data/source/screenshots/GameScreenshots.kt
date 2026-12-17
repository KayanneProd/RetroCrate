package com.kayanne.retrocrate.data.source.screenshots

import android.util.Log
import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Screenshots for a game whose catalog entry has none (every Switch 2 game, for one). Looked up
 * only when the game's page opens, never for the whole catalog, and kept for the session.
 *
 * 1. Steam, when the same game is sold there under the same name: its store screenshots.
 * 2. Otherwise the game's English Wikipedia article: the gameplay pictures it shows. Those are the
 *    article's own uploads; the cover (the article's lead picture) and the shared photos and icons
 *    (consoles, events, logos) are left out.
 * Neither needs a key.
 */
object GameScreenshots {

    private const val TAG = "GameScreenshots"
    private const val MAX = 8
    private val cache = ConcurrentHashMap<String, List<String>>()

    suspend fun find(game: Game): List<String> {
        cache[game.id]?.let { return it }
        val found = withContext(Dispatchers.IO) {
            runCatching { fromSteam(game.title) }.getOrNull().orEmpty()
                .ifEmpty { runCatching { fromWikipedia(game.title, game.releaseYear) }.getOrNull().orEmpty() }
        }
        Log.i(TAG, "\"${game.title}\": ${found.size} screenshot(s)")
        cache[game.id] = found
        return found
    }

    private fun fromSteam(title: String): List<String> {
        val search = "https://store.steampowered.com/api/storesearch/".toHttpUrl().newBuilder()
            .addQueryParameter("term", title).addQueryParameter("cc", "us").addQueryParameter("l", "en")
            .build().toString()
        val appId = steamMatch(get(search) ?: return emptyList(), title) ?: return emptyList()
        val details = get("https://store.steampowered.com/api/appdetails?appids=$appId&filters=screenshots") ?: return emptyList()
        return steamShots(details, appId)
    }

    /** The search hit that is this very game: an app whose name is the same title. */
    internal fun steamMatch(body: String, title: String): Int? {
        val want = RomMatcher.normalizeTitle(title)
        return Json.parseToJsonElement(body).jsonObject["items"]?.jsonArray?.firstNotNullOfOrNull { item ->
            val obj = item.jsonObject
            val name = obj.str("name") ?: return@firstNotNullOfOrNull null
            if (obj.str("type") == "app" && RomMatcher.normalizeTitle(name) == want) obj["id"]?.jsonPrimitive?.intOrNull else null
        }
    }

    internal fun steamShots(body: String, appId: Int): List<String> =
        Json.parseToJsonElement(body).jsonObject["$appId"]?.jsonObject?.get("data")?.jsonObject
            ?.get("screenshots")?.jsonArray
            ?.mapNotNull { it.jsonObject.str("path_full") }
            ?.take(MAX).orEmpty()

    private fun fromWikipedia(title: String, year: Int?): List<String> {
        // The article: "<title> (video game)", "<title> (<year> video game)" or "<title>", whichever
        // exists and is a game. One request answers all three.
        val candidates = listOfNotNull("$title (video game)", year?.let { "$title ($it video game)" }, title)
        val lookup = api()
            .addQueryParameter("titles", candidates.joinToString("|"))
            .addQueryParameter("redirects", "1")
            .addQueryParameter("prop", "description|pageimages")
            .addQueryParameter("piprop", "name")
            .build().toString()
        val (article, cover) = wikiArticle(get(lookup) ?: return emptyList(), candidates) ?: return emptyList()
        val images = api()
            .addQueryParameter("generator", "images")
            .addQueryParameter("titles", article)
            .addQueryParameter("gimlimit", "50")
            .addQueryParameter("prop", "imageinfo")
            .addQueryParameter("iiprop", "url|mime")
            .addQueryParameter("iiurlwidth", "1280")
            .build().toString()
        return wikiShots(get(images) ?: return emptyList(), cover)
    }

    private fun api() = "https://en.wikipedia.org/w/api.php".toHttpUrl().newBuilder()
        .addQueryParameter("action", "query")
        .addQueryParameter("format", "json")
        .addQueryParameter("formatversion", "2")

    /** The first candidate that is a game's article, and its lead picture (the cover), if any. */
    internal fun wikiArticle(body: String, candidates: List<String>): Pair<String, String?>? {
        val query = Json.parseToJsonElement(body).jsonObject["query"]?.jsonObject ?: return null
        // A candidate may have been normalized or redirected on the way: follow it to the page.
        fun followed(name: String): String {
            var t = name
            for (key in listOf("normalized", "redirects")) {
                query[key]?.jsonArray?.firstOrNull { it.jsonObject.str("from") == t }?.let { t = it.jsonObject.str("to") ?: t }
            }
            return t
        }
        val pages = query["pages"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            .filter { it["missing"] == null }
            .associateBy { it.str("title") }
        for (candidate in candidates) {
            val page = pages[followed(candidate)] ?: continue
            if (page.str("description")?.contains("game", ignoreCase = true) != true) continue
            return page.str("title")!! to page.str("pageimage")
        }
        return null
    }

    /** The article's own raster pictures, without its cover. */
    internal fun wikiShots(body: String, cover: String?): List<String> {
        val coverName = cover?.replace('_', ' ')
        return Json.parseToJsonElement(body).jsonObject["query"]?.jsonObject?.get("pages")?.jsonArray.orEmpty()
            .map { it.jsonObject }
            .filter { it.str("imagerepository") == "local" }
            .filter { coverName == null || it.str("title")?.removePrefix("File:") != coverName }
            .mapNotNull { page ->
                val info = page["imageinfo"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@mapNotNull null
                if (info.str("mime") !in RASTER) return@mapNotNull null
                info.str("thumburl") ?: info.str("url")
            }
            .take(MAX)
    }

    private val RASTER = setOf("image/jpeg", "image/png", "image/webp")

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun get(url: String): String? = runCatching {
        HttpClient.imageClient().newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { resp ->
            if (resp.isSuccessful) resp.body.string() else null.also { Log.w(TAG, "$url -> HTTP ${resp.code}") }
        }
    }.getOrElse { Log.w(TAG, "$url failed", it); null }
}
