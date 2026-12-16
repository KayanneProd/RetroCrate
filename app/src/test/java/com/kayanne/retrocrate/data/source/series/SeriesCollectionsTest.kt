package com.kayanne.retrocrate.data.source.series

import com.kayanne.retrocrate.data.source.RomMatcher
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesCollectionsTest {

    // Shaped like the published file: Wikidata ids -> names, then [[names], [series ids]] per game.
    private val feed = """
        {"generated":"2026-12-16",
         "series":{"Q864":"Pokémon","Q24558579":"Pokémon","Q188196":"Mario Kart","Q12379":"Mario"},
         "games":[
           [["Pokémon Emerald","Pokémon Emerald Version"],["Q24558579","Q864"]],
           [["Pokémon FireRed and LeafGreen","Pokémon FireRed"],["Q24558579"]],
           [["Pokémon Sword and Shield","Pokémon Sword"],["Q864"]],
           [["Super Mario Kart"],["Q188196","Q12379"]],
           [["Mario Kart 64"],["Q188196","Q12379"]],
           [["Mario Kart 8 Deluxe"],["Q188196","Q12379"]],
           [["Super Mario 64"],["Q12379"]],
           [["Super Mario World"],["Q12379"]]
         ]}
    """.trimIndent()

    private fun game(id: String, title: String, platform: Platform, year: Int) =
        Game(id = id, title = title, platform = platform, releaseYear = year)

    private val catalog = listOf(
        game("em", "Pokemon - Emerald Version", Platform.GAME_BOY_ADVANCE, 2004),
        game("fr", "Pokémon FireRed", Platform.GAME_BOY_ADVANCE, 2004),
        game("sw", "Pokémon Sword", Platform.SWITCH, 2019),
        game("smk", "Super Mario Kart", Platform.SNES, 1992),
        game("mk64", "Mario Kart 64", Platform.N64, 1996),
        game("mk8", "Mario Kart 8 Deluxe", Platform.SWITCH, 2017),
        game("sm64", "Super Mario 64", Platform.N64, 1996),
        game("smw", "Super Mario World", Platform.SNES, 1990),
        // Shares a word with nothing real; it must not make a collection.
        game("mm1", "Mario Maker Fan Pack", Platform.SWITCH, 2020),
        game("lm", "Lode Maker", Platform.NES, 1987),
        game("sm", "Story Maker", Platform.N64, 1999),
    )

    @Test
    fun `collections are real series, named the way Wikidata writes them`() {
        val built = SeriesCollections.build(catalog, GameSeries.parse(feed))
        val byName = built.collections.associateBy { it.name }
        assertEquals(setOf("Pokémon", "Mario", "Mario Kart"), byName.keys)
        // Wikidata's franchise and game series named "Pokémon" are one collection.
        assertEquals(3, byName.getValue("Pokémon").size)
        // A sub-series stays its own collection inside its parent.
        assertEquals(3, byName.getValue("Mario Kart").size)
        assertEquals(5, byName.getValue("Mario").size)
        assertFalse(built.collections.any { "maker" in it.name.lowercase() })
    }

    @Test
    fun `members are found by id, and by an old keyword id saved before`() {
        val built = SeriesCollections.build(catalog, GameSeries.parse(feed))
        val pokemon = built.collections.single { it.name == "Pokémon" }
        assertEquals("pokemon", pokemon.id)
        assertEquals(listOf("sw", "em", "fr"), built.members.getValue(pokemon.id).map { it.id })
    }

    @Test
    fun `accents fold, so a series isn't split into pok and mon`() {
        assertEquals("pokemon emerald", RomMatcher.normalizeTitle("Pokémon Emerald"))
        assertEquals(
            RomMatcher.normalizeTitle("The Legend of Zelda: Ocarina of Time"),
            RomMatcher.normalizeTitle("Legend of Zelda, The - Ocarina of Time"),
        )
        assertTrue(GameSeries.parse(feed).seriesOf("Super Mario 64 (USA)").isNotEmpty())
    }
}
