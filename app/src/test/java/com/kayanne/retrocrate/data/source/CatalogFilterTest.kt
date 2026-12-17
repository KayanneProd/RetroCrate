package com.kayanne.retrocrate.data.source

import com.kayanne.retrocrate.data.source.popularity.WikiStat
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogFilterTest {

    @Test
    fun `english regions and unknown pass, others are dropped`() {
        assertTrue(isEnglishRegion("USA"))
        assertTrue(isEnglishRegion("World"))
        assertTrue(isEnglishRegion("Europe"))
        assertTrue(isEnglishRegion("USA, Europe"))
        assertTrue(isEnglishRegion(null))
        assertTrue(isEnglishRegion(""))

        assertFalse(isEnglishRegion("Japan"))
        assertFalse(isEnglishRegion("Spain"))
        assertFalse(isEnglishRegion("Korea"))
        assertFalse(isEnglishRegion("France"))
    }

    private fun switchGame(title: String, publisher: String?, date: Int = 20250101) = Game(
        id = "switch:${title.lowercase()}",
        title = title,
        platform = Platform.SWITCH,
        publisher = publisher,
        releaseDate = date,
        sources = listOf(Source("s", "Internet Archive", "World", null, "$title (World).nsp")),
    )

    private fun stat() = WikiStat(views = 100, article = "x")

    // A small eShop: a big label whose games have articles, a mill with many games and none, a
    // self-published indie with one obscure game, and a spread of mid-size publishers.
    private val catalog: List<Game> = buildList {
        repeat(40) { add(switchGame("Label Game $it", "Big Label", 20240101 + it)) }
        repeat(120) { add(switchGame("Filler $it", "Mill Co.", 20250101 + it)) }
        add(switchGame("Mill Hit", "Mill Co.", 20250301))
        add(switchGame("Tiny Cosmonaut", "Some Indie", 20250401))
        repeat(30) { p -> repeat(3) { add(switchGame("Mid $p-$it", "Mid $p", 20230101 + p)) } }
    }
    private val stats: Map<String, WikiStat> = buildMap {
        catalog.filter { it.publisher == "Big Label" || it.title == "Mill Hit" || it.title.startsWith("Mid ") && it.title.endsWith("-0") }
            .forEach { put(RomMatcher.normalizeTitle(it.title), stat()) }
    }
    private val quality = CatalogQuality.from(catalog, stats)

    @Test
    fun `a publisher with hundreds of games and almost no articles is a mill`() {
        assertTrue(quality.isMill("Mill Co."))
        assertTrue(quality.isShovelware(catalog.first { it.title == "Filler 3" }))
    }

    @Test
    fun `a mill's game with its own article is not shovelware`() {
        assertFalse(quality.isShovelware(catalog.first { it.title == "Mill Hit" }))
    }

    @Test
    fun `an obscure indie is never flagged, nor is a label or a mid-size publisher`() {
        assertFalse(quality.isShovelware(catalog.first { it.title == "Tiny Cosmonaut" }))
        assertFalse(quality.isMill("Big Label"))
        assertFalse(quality.isMill("Mid 4"))
    }

    @Test
    fun `without the popularity file nothing is hidden`() {
        val none = CatalogQuality.from(catalog, emptyMap())
        assertFalse(none.isShovelware(catalog.first { it.title == "Filler 3" }))
    }

    @Test
    fun `new arrivals keep indies, skip shovelware and give each publisher one slot`() {
        val rail = quality.newArrivals(catalog, 10) { it.releaseDate ?: 0 }
        assertEquals(listOf("Tiny Cosmonaut", "Mill Hit", "Label Game 39"), rail.take(3).map { it.title })
        assertEquals(rail.size, rail.map { it.publisher }.distinct().size)
    }

    @Test
    fun `the binomial tail is a probability`() {
        assertEquals(1.0, CatalogQuality.binomialLowerTail(5, 5, 0.3), 1e-9)
        assertEquals(0.7 * 0.7, CatalogQuality.binomialLowerTail(0, 2, 0.3), 1e-9)
        assertTrue(CatalogQuality.binomialLowerTail(1, 500, 0.2) < 1e-30)
    }

    @Test
    fun `retro games are never treated as shovelware`() {
        val retro = Game(id = "openvgdb:nes:foo", title = "Foo", platform = Platform.NES, publisher = "Mill Co.")
        assertFalse(quality.isShovelware(retro))
    }

    private fun ps2(id: String, title: String, region: String) = Game(
        id = id, title = title, platform = Platform.PS2, boxArtUrl = "art://$id",
        sources = listOf(Source(id = "s:$id", siteName = "Vimm's Lair", region = region, sizeBytes = null, resolveUrl = title)),
    )

    @Test
    fun `another region's copy under its own name is a regional duplicate`() {
        val bully = ps2("bully", "Bully", "USA")
        val canis = ps2("canis", "Canis Canem Edit", "Europe, Australia")
        val red = ps2("red", "Pokemon Red", "USA")
        val blue = ps2("blue", "Pokemon Blue", "USA")
        val stats = mapOf(
            "bully" to WikiStat(30_000, "Bully (video game)", 2006),
            "canis canem edit" to WikiStat(30_000, "Bully (video game)", 2006),
            "pokemon red" to WikiStat(40_000, "Pokémon Red and Blue", 1996),
            "pokemon blue" to WikiStat(40_000, "Pokémon Red and Blue", 1996),
        )
        val quality = CatalogQuality.from(listOf(bully, canis, red, blue), stats)
        assertTrue(quality.isRegionalCopy(canis))
        assertFalse(quality.isRegionalCopy(bully))
        // Same article, same region: two versions of one game, both kept.
        assertFalse(quality.isRegionalCopy(red))
        assertFalse(quality.isRegionalCopy(blue))
    }

    @Test
    fun `a renamed release is caught when only its other name was looked up`() {
        val bully = ps2("bully", "Bully", "USA")
        val canis = ps2("canis", "Canis Canem Edit", "Europe, Australia")
        // Only the European name reached the popularity data; "Bully" leads to the article by its name.
        val stats = mapOf("canis canem edit" to WikiStat(30_000, "Bully (video game)", 2006))
        val quality = CatalogQuality.from(listOf(bully, canis), stats)
        assertTrue(quality.isRegionalCopy(canis))
        assertFalse(quality.isRegionalCopy(bully))
    }

    @Test
    fun `a name two articles share leads to neither`() {
        val doomUsa = ps2("doom", "Doom", "USA")
        val doomEu = ps2("doom-eu", "Doom 3", "Europe")
        val stats = mapOf(
            "doom 3" to WikiStat(1, "Doom (2016 video game)", 2016),
            "doom 64" to WikiStat(1, "Doom (1993 video game)", 1993),
        )
        val quality = CatalogQuality.from(listOf(doomUsa, doomEu), stats)
        assertFalse(quality.isRegionalCopy(doomEu))
    }
}
