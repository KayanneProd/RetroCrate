package com.kayanne.retrocrate.data.source

import com.kayanne.retrocrate.data.source.popularity.WikiStat
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.isSwitchFamily
import kotlin.math.exp
import kotlin.math.ln

// Which Switch publishers are shovelware mills, worked out from the catalog itself rather than a
// list of names. The retro catalog comes from OpenVGDB's curated release set, so only Switch (the
// whole eShop, straight from titledb) needs this.
//
// The signal: how many of a publisher's games have their own Wikipedia video-game article (the weekly
// popularity file says which do). Across the eShop some share p of games have one. A publisher is a
// mill when its share is so far below p that chance can't explain it: hundreds of titles and almost
// no articles. A self-published indie with a handful of games can never be flagged that way, however
// obscure, so indies stay. A game that has its own article is never shovelware, whoever published it.
class CatalogQuality private constructor(
    private val mills: Set<String>,
    private val stats: Map<String, WikiStat>,
    // Games that are another region's copy of a game the catalog also has from a better region.
    private val regionalCopies: Set<String> = emptySet(),
) {

    fun hasArticle(game: Game): Boolean = stats.containsKey(RomMatcher.normalizeTitle(game.title))

    fun isMill(publisher: String?): Boolean = publisherKey(publisher)?.let { it in mills } ?: false

    /**
     * True for a game the catalog also has from a better region under another name: "Canis Canem
     * Edit (Europe, Australia)" when "Bully (USA)" is there. Wikipedia sends both titles to the same
     * article, which is how they're known to be one game. Two releases from the same region that
     * share an article (Pokémon Red and Blue) are both kept.
     */
    fun isRegionalCopy(game: Game): Boolean = game.id in regionalCopies

    fun isShovelware(game: Game): Boolean =
        game.platform.isSwitchFamily && isMill(game.publisher) && !hasArticle(game)

    // "New Arrivals": the newest releases, minus shovelware, and at most one game per publisher, so a
    // publisher that ships something every week (an arcade re-release line, a port house) can't fill
    // the rail. Indies with one new game get the same single slot as anyone else.
    fun newArrivals(games: List<Game>, limit: Int, sortDate: (Game) -> Int): List<Game> {
        val seenPublishers = HashSet<String>()
        return games.asSequence()
            .filterNot { isShovelware(it) }
            .sortedWith(compareByDescending<Game> { sortDate(it) }.thenBy { it.title.lowercase() })
            .filter { game -> publisherKey(game.publisher)?.let { seenPublishers.add(it) } ?: true }
            .take(limit)
            .toList()
    }

    companion object {
        // How unlikely a publisher's article count must be, by chance alone, to call it a mill. A
        // statistical confidence level, not a tuned cutoff: it doesn't drift as the eShop grows.
        private const val SIGNIFICANCE = 1e-3

        val EMPTY = CatalogQuality(emptySet(), emptyMap())

        fun from(games: List<Game>, stats: Map<String, WikiStat>): CatalogQuality {
            if (stats.isEmpty()) return CatalogQuality(emptySet(), stats)
            val copies = regionalCopies(games, stats)
            val byPublisher = games.asSequence()
                .filter { it.platform.isSwitchFamily }
                .mapNotNull { game -> publisherKey(game.publisher)?.let { it to game } }
                .groupBy({ it.first }, { it.second })
            val total = byPublisher.values.sumOf { it.size }
            if (total == 0) return CatalogQuality(emptySet(), stats, copies)
            fun articles(list: List<Game>) = list.count { stats.containsKey(RomMatcher.normalizeTitle(it.title)) }
            val counts = byPublisher.mapValues { (_, list) -> list.size to articles(list) }
            val share = counts.values.sumOf { it.second }.toDouble() / total
            if (share <= 0.0 || share >= 1.0) return CatalogQuality(emptySet(), stats, copies)
            val mills = counts.filter { (_, c) -> binomialLowerTail(c.second, c.first, share) < SIGNIFICANCE }.keys
            return CatalogQuality(mills, stats, copies)
        }

        // Per console, games whose titles lead to the same Wikipedia article; within each group,
        // every copy from a less preferred region than the best one there. A game also leads to an
        // article named after it ("Bully" to "Bully (video game)"), so a renamed release is caught
        // even when only its other name was looked up. A name two articles share leads to neither.
        private fun regionalCopies(games: List<Game>, stats: Map<String, WikiStat>): Set<String> {
            val byName = stats.values.map { it.article }.distinct()
                .groupBy { RomMatcher.normalizeTitle(it.replace(TRAILING_QUALIFIER, "")) }
                .filterValues { it.size == 1 }
                .mapValues { it.value.single() }
            val groups = HashMap<Pair<Any, String>, MutableList<Game>>()
            for (game in games) {
                val key = RomMatcher.normalizeTitle(game.title)
                val article = stats[key]?.article ?: byName[key] ?: continue
                groups.getOrPut(game.platform to article) { ArrayList(1) }.add(game)
            }
            val out = HashSet<String>()
            for (group in groups.values) {
                if (group.size < 2) continue
                val best = group.minOf { regionRankOf(it) }
                group.filter { regionRankOf(it) > best }.mapTo(out) { it.id }
            }
            return out
        }

        // "Bully (video game)", "Doom (1993 video game)": the qualifier Wikipedia adds to a name.
        private val TRAILING_QUALIFIER = Regex("\\s*\\([^)]*\\)$")

        private fun regionRankOf(game: Game): Int =
            game.sources.firstOrNull()?.region?.takeIf { it.isNotBlank() }
                ?.let { RomMatcher.regionRank("($it)") } ?: 2

        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

        internal fun publisherKey(publisher: String?): String? =
            publisher?.lowercase()?.replace(NON_WORD, " ")?.trim()?.takeIf { it.isNotEmpty() }

        // P(X <= k) for X ~ Binomial(n, p), summed in log space so n in the hundreds doesn't underflow.
        internal fun binomialLowerTail(k: Int, n: Int, p: Double): Double {
            if (k >= n) return 1.0
            val lnP = ln(p)
            val lnQ = ln(1 - p)
            var lnChoose = 0.0 // ln C(n, 0)
            var sum = 0.0
            for (i in 0..k) {
                if (i > 0) lnChoose += ln((n - i + 1).toDouble()) - ln(i.toDouble())
                sum += exp(lnChoose + i * lnP + (n - i) * lnQ)
            }
            return sum.coerceAtMost(1.0)
        }
    }
}

// True when a release's region is English-speaking (or unknown). Used to drop the Spanish/Japanese/etc.
// regional duplicate entries and import-only titles when the user has the "English / USA only" toggle on.
// Unknown/blank regions pass through — better to show an untagged game than to silently hide a real one.
fun isEnglishRegion(region: String?): Boolean {
    if (region.isNullOrBlank()) return true
    val r = region.lowercase()
    return ENGLISH_REGION_WORDS.any { r.contains(it) }
}

private val ENGLISH_REGION_WORDS = setOf(
    "usa", "world", "europe", "australia", "canada", "uk", "united kingdom", "united states",
)
