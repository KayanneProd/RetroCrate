package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.isSwitchFamily

/**
 * Turns "how many people looked this game up on Wikipedia this month" into Home's rails. Pure, so
 * the rules are tested.
 *
 * - **Popular now:** games from the last few years, most looked-up first.
 * - **Trending classics:** older games getting attention right now (a remake, an anniversary,
 *   a sequel on the way).
 *
 * Switch and Switch 2 games are ranked by Nintendo's own store instead ([byStore]) when its ranks
 * are in: the store knows what sells this week, Wikipedia only what people read about this month.
 */
internal object PopularRanking {

    // "Recent" = released this year or the two before it.
    const val RECENT_YEARS = 2

    data class Ranked(val game: Game, val stat: WikiStat)

    /** One game per article, most viewed first. */
    fun rank(games: List<Game>, stats: Map<String, WikiStat>): List<Ranked> {
        if (stats.isEmpty()) return emptyList()
        return games
            .asSequence()
            .filter { it.boxArtUrl != null }
            .mapNotNull { game -> statOf(game, stats)?.let { Ranked(game, it) } }
            .filter { it.stat.views > 0 }
            .groupBy { it.stat.article }
            .map { (_, copies) -> copies.bestCopy() }
            .sortedByDescending { it.stat.views }
    }

    /**
     * A game's own entry: a remake shares its original's name, so the popularity job also files it
     * under "Title (Year)" (its own article), checked first. Otherwise the title's entry.
     */
    fun statOf(game: Game, stats: Map<String, WikiStat>): WikiStat? {
        val key = RomMatcher.normalizeTitle(game.title)
        return game.releaseYear?.let { stats["$key $it"] } ?: stats[key]
    }

    fun popularNow(ranked: List<Ranked>, currentYear: Int, limit: Int): List<Game> =
        ranked.filter { yearOf(it) >= currentYear - RECENT_YEARS }.take(limit).map { it.game }

    /** The most looked-up games of any age, for the carousel. */
    fun mostPopular(ranked: List<Ranked>, limit: Int): List<Game> = ranked.take(limit).map { it.game }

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

    /**
     * Switch and Switch 2 games in the order Nintendo's store lists them, most popular first. One
     * entry per store title: the catalog can hold a game twice (its eShop listing and its own
     * article), and the copy that can be downloaded, with a cover, is the one shown.
     */
    fun byStore(games: List<Game>, ranks: Map<String, StoreRank>): List<Game> {
        if (ranks.isEmpty()) return emptyList()
        return games
            .asSequence()
            .filter { it.platform.isSwitchFamily && it.boxArtUrl != null }
            .mapNotNull { game -> NintendoStoreRanks.rankOf(game.title, ranks)?.let { game to it } }
            .groupBy { (game, _) -> NintendoStoreRanks.key(game.title) }
            .map { (_, copies) ->
                copies.minWith(compareBy({ if (it.first.sources.isNotEmpty()) 0 else 1 }, { it.first.id }))
            }
            .sortedBy { (_, rank) -> rank.popularity }
            .map { (game, _) -> game }
    }

    /** A console's games with the store's most popular first; the rest keep their order after them. */
    fun storeOrder(games: List<Game>, ranks: Map<String, StoreRank>): List<Game> {
        if (ranks.isEmpty()) return games
        // A stable sort: unranked games all share the last place and so keep their order.
        return games.sortedBy { NintendoStoreRanks.rankOf(it.title, ranks)?.popularity ?: Int.MAX_VALUE }
    }
}
