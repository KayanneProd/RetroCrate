package com.kayanne.retrocrate.data.source.consoles

import com.kayanne.retrocrate.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Test

class WikipediaConsoleCatalogTest {

    private val feed = """
        {"generated":"2026-12-16","consoles":{
          "Nintendo Switch 2":[
            {"title":"Pokémon Pokopia","article":"Pokémon Pokopia","art":"https://upload.wikimedia.org/a.jpg",
             "year":2026,"date":20260305,"publisher":"Nintendo","genres":["Life simulation"],"description":"Play as a Ditto."},
            {"title":"The Legend of Zelda: Ocarina of Time","article":"The Legend of Zelda: Ocarina of Time (2026 video game)",
             "art":"https://upload.wikimedia.org/b.jpg","year":2026,"date":20261105}
          ],
          "Xbox 360":[{"title":"Halo 3","article":"Halo 3","art":"https://upload.wikimedia.org/c.jpg","year":2007}],
          "A console the app doesn't list":[{"title":"Ignored","art":"x"}]
        }}
    """.trimIndent()

    @Test
    fun `games land on their console by its name, with what Wikipedia says about them`() {
        val games = WikipediaConsoleCatalog.parse(feed)
        assertEquals(listOf("Halo 3", "Pokémon Pokopia", "The Legend of Zelda: Ocarina of Time"), games.map { it.title })
        val pokopia = games.single { it.title == "Pokémon Pokopia" }
        assertEquals(Platform.SWITCH_2, pokopia.platform)
        assertEquals(20260305, pokopia.releaseDate)
        assertEquals("Nintendo", pokopia.publisher)
        assertEquals("Play as a Ditto.", pokopia.description)
        // Downloads resolve on Vimm's where it vaults the console.
        assertEquals("Vimm's Lair", games.single { it.title == "Halo 3" }.sources.single().siteName)
        assertEquals("Internet Archive", pokopia.sources.single().siteName)
    }
}
