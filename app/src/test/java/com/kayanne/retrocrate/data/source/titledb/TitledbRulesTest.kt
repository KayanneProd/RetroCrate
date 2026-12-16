package com.kayanne.retrocrate.data.source.titledb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitledbRulesTest {

    private data class Listing(val id: String, val name: String, val date: Int?)

    @Test
    fun `a switch 2 edition or bundle sharing the program id collapses to the original game`() {
        val listings = listOf(
            Listing("0100E65002BB8000", "Stardew Valley", 20171005),
            Listing("0100E65002BB8000", "Stardew Valley: Nintendo Switch 2 Edition", 20250605),
            Listing("0100abc000000000", "Pokémon Sword", 20191115),
            Listing("0100ABC000000000", "Pokémon Sword and Pokémon Shield Double Pack", 20191115),
            Listing("0100DEF000000000", "Solo Game", 20240101),
        )
        val kept = TitledbSource.onePerProgram(listings, { it.id }, { it.date }, { it.name }).map { it.name }
        assertEquals(setOf("Stardew Valley", "Pokémon Sword", "Solo Game"), kept.toSet())
    }

    @Test
    fun `english comes from titledb's language list`() {
        assertTrue(isPlayableInEnglish(listOf("ja", "en", "fr")))
        assertTrue(isPlayableInEnglish(emptyList()))
        assertFalse(isPlayableInEnglish(listOf("fr")))
    }
}
