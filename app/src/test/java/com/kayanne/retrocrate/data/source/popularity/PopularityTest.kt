package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PopularityTest {

    // A real MediaWiki response (pageviews + description), captured for these titles.
    private val requested = listOf(
        "Cool World", "Cool World (video game)", "Lode Runner", "Mario Kart 8 Deluxe", "Hollow Knight: Silksong",
        "Super Mario Bros. Wonder", "The Legend of Zelda: Ocarina of Time", "Chrono Trigger", "Pokémon Legends: Z-A",
        "Donkey Kong Country", "Superman", "Superman (video game)", "Superman 64",
    )
    private val sample = javaClass.getResource("/wiki/pageviews_sample.json")!!.readText()

    @Test
    fun aFilmWithTheSameNameIsNotTheGame() {
        val parsed = WikiPageviews.parse(sample, requested)
        assertNull(parsed.stats["Cool World"]) // "1992 film by Ralph Bakshi"
        assertTrue("Cool World" in parsed.notAGame) // so it's retried as "Cool World (video game)"
        val game = parsed.stats.getValue("Cool World (video game)")!!
        assertEquals("Cool World (SNES video game)", game.article)
        assertTrue(game.views < 1_000)
    }

    @Test
    fun followsRedirectsAndReadsViewsAndYear() {
        val parsed = WikiPageviews.parse(sample, requested)
        val mk = parsed.stats.getValue("Mario Kart 8 Deluxe")!!
        assertEquals("Mario Kart 8", mk.article)
        assertEquals(2014, mk.year)
        assertEquals(23_853, parsed.stats.getValue("Chrono Trigger")!!.views)
    }

    @Test
    fun superheroesAndListsAreNotGames() {
        val parsed = WikiPageviews.parse(sample, requested)
        assertNull(parsed.stats["Superman"]) // "DC Comics superhero"
        assertNull(parsed.stats["Superman (video game)"]) // redirects to a list
        assertTrue(parsed.stats["Superman 64"] != null)
    }

    @Test
    fun descriptions() {
        assertTrue(WikiPageviews.isSingleGame("2009 first-person shooter video game"))
        assertTrue(WikiPageviews.isSingleGame("1996 video games"))
        assertFalse(WikiPageviews.isSingleGame("Video game series"))
        assertFalse(WikiPageviews.isSingleGame("1992 film by Ralph Bakshi"))
        assertEquals(1994, WikiPageviews.yearIn("1994 video game"))
        assertNull(WikiPageviews.yearIn("Action-adventure video game"))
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
        // Cool World's 259 views aren't "trending"; it drops out.
        assertEquals(listOf("oot", "lode"), PopularRanking.trendingClassics(ranked, 2026, 10).map { it.id })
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
