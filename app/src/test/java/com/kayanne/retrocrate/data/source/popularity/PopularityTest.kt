package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PopularityTest {

    @Test
    fun theWeeklyFileIsKeyedTheWayTheCatalogLooksGamesUp() {
        val stats = WikipediaPopularity.parse(
            """{"generatedAt":"2026-12-14T05:23:00Z","days":30,"stats":{
              "Pokémon Legends: Z-A":{"views":24468,"article":"Pokémon Legends: Z-A","year":2025},
              "The Legend of Zelda: Ocarina of Time":{"views":272873,"article":"The Legend of Zelda: Ocarina of Time","year":1998},
              "The Legend of Zelda - Ocarina of Time":{"views":10,"article":"x","year":null}}}""",
        )
        assertEquals(24_468, stats.getValue("pokemon legends z a").views)
        // Two spellings of one game: the stronger entry wins.
        assertEquals(272_873, stats.getValue("the legend of zelda ocarina of time").views)
    }

    private fun game(id: String, title: String, year: Int, platform: Platform = Platform.SNES) =
        Game(id = id, title = title, platform = platform, releaseYear = year, boxArtUrl = "art://$id")

    @Test
    fun recentHitsAndClassicsGoToTheirOwnRails() {
        val games = listOf(
            game("silk", "Hollow Knight: Silksong", 2025, Platform.SWITCH),
            game("za", "Pokémon Legends: Z-A", 2025, Platform.SWITCH),
            game("oot", "The Legend of Zelda: Ocarina of Time", 1998, Platform.N64),
            game("lode", "Lode Runner", 1984, Platform.NES),
            game("cool", "Cool World", 1992),
        )
        val stats = mapOf(
            "hollow knight silksong" to WikiStat(40_291, "Hollow Knight: Silksong", 2025),
            "pokemon legends z a" to WikiStat(24_468, "Pokémon Legends: Z-A", 2025),
            "the legend of zelda ocarina of time" to WikiStat(272_873, "The Legend of Zelda: Ocarina of Time", 1998),
            "lode runner" to WikiStat(4_593, "Lode Runner", 1983),
            "cool world" to WikiStat(259, "Cool World (SNES video game)", 1992),
        )
        val ranked = PopularRanking.rank(games, stats)
        assertEquals(listOf("silk", "za"), PopularRanking.popularNow(ranked, 2026, 10).map { it.id })
        // Ranked by attention; no fixed view count decides — Cool World's 259 views put it last,
        // so a rail of any normal length never reaches it.
        assertEquals(listOf("oot", "lode", "cool"), PopularRanking.trendingClassics(ranked, 2026, 10).map { it.id })
        assertEquals(listOf("oot", "lode"), PopularRanking.trendingClassics(ranked, 2026, 2).map { it.id })
    }

    @Test
    fun aGameOnSeveralPlatformsShowsOnceAsTheOriginal() {
        val games = listOf(
            game("dkc-gba", "Donkey Kong Country", 2003, Platform.GAME_BOY_ADVANCE),
            game("dkc-snes", "Donkey Kong Country", 1994, Platform.SNES),
            game("dkc-gbc", "Donkey Kong Country", 2000, Platform.GAME_BOY_COLOR),
        )
        val stats = mapOf("donkey kong country" to WikiStat(12_662, "Donkey Kong Country", 1994))
        val ranked = PopularRanking.rank(games, stats)
        assertEquals(listOf("dkc-snes"), ranked.map { it.game.id })
    }

    @Test
    fun theCarouselIsTheMostLookedUpGamesInRankOrderAndHoldsStill() {
        val games = listOf(
            game("old", "Classic Hit", 1995),
            game("new", "New Hit", 2025),
            game("mid", "Mid Hit", 2015),
        )
        val stats = mapOf(
            "classic hit" to WikiStat(9_000, "Classic Hit", 1995),
            "new hit" to WikiStat(20_000, "New Hit", 2025),
            "mid hit" to WikiStat(5_000, "Mid Hit", 2015),
        )
        val ranked = PopularRanking.rank(games, stats)
        val first = PopularRanking.mostPopular(ranked, 2).map { it.id }
        assertEquals(listOf("new", "old"), first)
        assertEquals(first, PopularRanking.mostPopular(PopularRanking.rank(games, stats), 2).map { it.id })
    }

    @Test
    fun aRemakeCountsItsOwnArticleAndShowsAsRecent() {
        val original = game("oot-n64", "The Legend of Zelda: Ocarina of Time", 1998, Platform.N64)
        val remake = game("oot-sw2", "The Legend of Zelda: Ocarina of Time", 2026, Platform.SWITCH_2)
        val stats = WikipediaPopularity.parse(
            """{"stats":{
              "The Legend of Zelda: Ocarina of Time":{"views":40000,"article":"The Legend of Zelda: Ocarina of Time","year":1998},
              "The Legend of Zelda: Ocarina of Time (2026)":{"views":90000,"article":"The Legend of Zelda: Ocarina of Time (2026 video game)","year":2026}
            }}""",
        )
        val ranked = PopularRanking.rank(listOf(original, remake), stats)
        assertEquals(listOf("oot-sw2"), PopularRanking.popularNow(ranked, 2026, 10).map { it.id })
        assertEquals(listOf("oot-n64"), PopularRanking.trendingClassics(ranked, 2026, 10).map { it.id })
    }
}
