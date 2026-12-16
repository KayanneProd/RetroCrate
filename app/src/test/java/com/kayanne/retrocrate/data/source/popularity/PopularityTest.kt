package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PopularityTest {

    @Test
    fun theWeeklyFileIsKeyedTheWayTheCatalogLooksGamesUp() {
        val stats = WikipediaPopularity.parse(
            """{"generatedAt":"2026-12-14T05:23:00Z","days":30,"stats":{
              "Pokémon Legends: Z-A":{"views":24468,"article":"Pokémon Legends: Z-A","year":2025},
              "The Legend of Zelda: Ocarina of Time":{"views":272873,"article":"The Legend of Zelda: Ocarina of Time","year":1998},
              "The Legend of Zelda - Ocarina of Time":{"views":10,"article":"x","year":null}}}""",
        )
        assertEquals(24_468, stats.getValue("pok mon legends z a").views)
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
            "pok mon legends z a" to WikiStat(24_468, "Pokémon Legends: Z-A", 2025),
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
    fun featuredSkipsWhatItJustShowedAndMixesEveryPool() {
        val popular = (1..6).map { game("p$it", "Popular $it", 2025) }
        val classics = (1..6).map { game("c$it", "Classic $it", 1995) }
        val newest = (1..6).map { game("n$it", "New $it", 2026) }
        val first = FeaturedPicker.pick(listOf(popular, classics, newest), emptySet(), 6, Random(1))
        assertEquals(2, first.count { it.id.startsWith("p") })
        assertEquals(2, first.count { it.id.startsWith("c") })
        assertEquals(2, first.count { it.id.startsWith("n") })
        val second = FeaturedPicker.pick(listOf(popular, classics, newest), first.map { it.id }.toSet(), 6, Random(2))
        assertTrue("second visit repeats ${second.map { it.id }}", second.none { it in first })
        // Not enough unseen ones left: top up with seen games rather than show fewer.
        val small = FeaturedPicker.pick(listOf(popular.take(2)), setOf("p1"), 2, Random(3))
        assertEquals(listOf("p2", "p1"), small.map { it.id })
    }
}
