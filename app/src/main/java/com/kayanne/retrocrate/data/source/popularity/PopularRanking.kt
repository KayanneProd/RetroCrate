package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.domain.model.Game

/**
 * Turns "how many people looked this game up on Wikipedia this month" into Home's rails. Pure, so
 * the rules are tested.
 *
 * - **Popular now:** games from the last few years, most looked-up first.
 * - **Trending classics:** older games getting attention right now (a remake, an anniversary,
 *   a sequel on the way).
 */
internal object PopularRanking {

    // Below this a game isn't "popular" by any reading — just an article that exists.
    const val MIN_VIEWS = 1_500

    // "Recent" = released this year or the two before it.
    const val RECENT_YEARS = 2

    data class Ranked(val game: Game, val stat: WikiStat)

    /** One game per article, most viewed first. */
    fun rank(games: List<Game>, stats: Map<String, WikiStat>): List<Ranked> {
        if (stats.isEmpty()) return emptyList()
        return games
            .asSequence()
            .filter { it.boxArtUrl != null }
            .mapNotNull { game -> stats[RomMatcher.normalizeTitle(game.title)]?.let { Ranked(game, it) } }
            .filter { it.stat.views >= MIN_VIEWS }
            .groupBy { it.stat.article }
            .map { (_, copies) -> copies.bestCopy() }
            .sortedByDescending { it.stat.views }
    }

    fun popularNow(ranked: List<Ranked>, currentYear: Int, limit: Int): List<Game> =
        ranked.filter { yearOf(it) >= currentYear - RECENT_YEARS }.take(limit).map { it.game }

    fun trendingClassics(ranked: List<Ranked>, currentYear: Int, limit: Int): List<Game> =
        ranked.filter { yearOf(it) < currentYear - RECENT_YEARS }.take(limit).map { it.game }

    private fun yearOf(r: Ranked): Int = r.game.releaseYear ?: r.stat.year ?: 0

    // A game on several platforms has one article: show the copy from the year the article is
    // about (the original), then the one whose title is exactly the article's.
    private fun List<Ranked>.bestCopy(): Ranked = minWith(
        compareBy<Ranked>(
            { if (it.stat.year != null && it.game.releaseYear == it.stat.year) 0 else 1 },
            { if (RomMatcher.normalizeTitle(it.game.title) == RomMatcher.normalizeTitle(it.stat.article)) 0 else 1 },
            { it.game.platform.ordinal },
            { it.game.id },
        ),
    )
}

/**
 * The Featured carousel. Draws from several pools (popular now, trending classics, newest
 * releases) in turn, so every kind shows up, and skips games it showed recently, so opening
 * Home again brings new ones instead of the same few on repeat.
 */
internal object FeaturedPicker {
    fun pick(pools: List<List<Game>>, recentlyShown: Set<String>, count: Int, random: kotlin.random.Random): List<Game> {
        val shuffled = pools.map { it.shuffled(random) }
        val order = buildList {
            val longest = shuffled.maxOfOrNull { it.size } ?: 0
            for (i in 0 until longest) for (pool in shuffled) pool.getOrNull(i)?.let(::add)
        }.distinctBy { it.id }
        val fresh = order.filter { it.id !in recentlyShown }
        // Short on unseen games (a small catalog, or the first launch): top up with seen ones.
        return (fresh + order.filter { it.id in recentlyShown }).take(count)
    }
}
