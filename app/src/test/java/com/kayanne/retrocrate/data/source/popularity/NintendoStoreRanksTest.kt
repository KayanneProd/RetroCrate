package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import com.kayanne.retrocrate.domain.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NintendoStoreRanksTest {

    // Trimmed from the store's real answers (Switch 2 and Switch), December 2026.
    private val switch2 = """{"hits":[
      {"title":"Pokémon™ Pokopia","popularityRank":4,"trendingRank":9},
      {"title":"Kirby and the World Beyond","popularityRank":17573,"trendingRank":null},
      {"title":"Mario Kart™ World","popularityRank":2,"trendingRank":16},
      {"title":"The Legend of Zelda™: Ocarina of Time","popularityRank":5,"trendingRank":1},
      {"title":"Stardew Valley: Nintendo Switch 2 Edition","popularityRank":38,"trendingRank":24},
      {"title":"Super Mario Party™ Jamboree – Nintendo Switch™ 2 Edition + Jamboree TV","popularityRank":39}]}"""
    private val switch1 = """{"hits":[
      {"title":"Tomodachi Life™: Living the Dream","popularityRank":1,"trendingRank":15},
      {"title":"Stardew Valley","popularityRank":11,"trendingRank":14},
      {"title":"Mario Kart™ 8 Deluxe","popularityRank":8,"trendingRank":12},
      {"title":"Unranked","popularityRank":0}]}"""

    private val ranks = NintendoStoreRanks.index(listOf(switch2, switch1))

    @Test
    fun storeTitlesAndCatalogTitlesMeet() {
        assertEquals(2, NintendoStoreRanks.rankOf("Mario Kart World", ranks)?.popularity)
        assertEquals(4, NintendoStoreRanks.rankOf("Pokémon Pokopia", ranks)?.popularity)
        // The catalog names a remake by its year; the store doesn't.
        assertEquals(1, NintendoStoreRanks.rankOf("The Legend of Zelda: Ocarina of Time (2026)", ranks)?.trending)
        // An edition is the game: the best place of its listings counts.
        assertEquals(11, NintendoStoreRanks.rankOf("Stardew Valley", ranks)?.popularity)
        assertEquals(39, NintendoStoreRanks.rankOf("Super Mario Party Jamboree", ranks)?.popularity)
        assertNull(NintendoStoreRanks.rankOf("Unranked", ranks))
        assertNull(NintendoStoreRanks.rankOf("Lode Runner", ranks))
    }

    @Test
    fun theSearchKeyIsReadFromTheStorePage() {
        val script = """f=e=>{},f={appId:"ABC123XYZ",appKey:"0123abcd4567ef"},m="true"===s.env.X"""
        assertEquals(NintendoStoreRanks.SearchKey("ABC123XYZ", "0123abcd4567ef"), NintendoStoreRanks.searchKeyIn(script))
        assertNull(NintendoStoreRanks.searchKeyIn("no key here"))

        val html = """<script src="/us/_next/static/chunks/main-1.js" defer></script>
            <script async src="https://cdn.example/x.js?a=1&amp;b=2"></script>
            <script id="n" src="/us/_next/static/chunks/pages/_app-f62.js"></script>"""
        assertEquals(
            listOf(
                "https://www.nintendo.com/us/_next/static/chunks/pages/_app-f62.js",
                "https://www.nintendo.com/us/_next/static/chunks/main-1.js",
                "https://cdn.example/x.js?a=1&b=2",
            ),
            NintendoStoreRanks.scriptsOf(html, "https://www.nintendo.com/us/store/games/"),
        )
    }

    private fun game(id: String, title: String, platform: Platform, downloadable: Boolean = true) = Game(
        id = id, title = title, platform = platform, boxArtUrl = "art://$id",
        sources = if (downloadable) listOf(Source("s-$id", "Site", null, null, "https://site/$id")) else emptyList(),
    )

    @Test
    fun switchGamesGoInTheStoresOrder() {
        val games = listOf(
            game("party", "Super Mario Party Jamboree", Platform.SWITCH),
            game("oot-n64", "The Legend of Zelda: Ocarina of Time", Platform.N64),
            game("oot", "The Legend of Zelda: Ocarina of Time (2026)", Platform.SWITCH_2),
            game("mkw-eshop", "Mario Kart™ World", Platform.SWITCH_2, downloadable = false),
            game("mkw", "Mario Kart World (2025)", Platform.SWITCH_2),
            game("indie", "Some Indie Game", Platform.SWITCH),
        )
        // Mario Kart World is in the catalog twice; the copy that can be downloaded is shown, once.
        // The N64 original is not a Switch game, whatever the store says about its remake.
        assertEquals(listOf("mkw", "oot", "party"), PopularRanking.byStore(games, ranks).map { it.id })
        assertEquals(emptyList<Game>(), PopularRanking.byStore(games, emptyMap()))

        val console = games.filter { it.platform == Platform.SWITCH }
        assertEquals(listOf("party", "indie"), PopularRanking.storeOrder(console.reversed(), ranks).map { it.id })
    }
}
