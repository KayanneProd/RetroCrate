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
          "Xbox 360":[{"title":"Halo 3","article":"Halo 3","art":"https://upload.wikimedia.org/c.jpg","year":2007},
            {"title":"No date","art":"https://upload.wikimedia.org/d.jpg"}],
          "PlayStation 3":[{"title":"Due next year","art":"https://upload.wikimedia.org/e.jpg","year":2027},
            {"title":"Due this year, day unknown","art":"https://upload.wikimedia.org/f.jpg","year":2026}],
          "A console the app doesn't list":[{"title":"Ignored","art":"x"}]
        }}
    """.trimIndent()

    @Test
    fun `games land on their console by its name, with what Wikipedia says about them`() {
        val games = WikipediaConsoleCatalog.parse(feed, today = 20261216)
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

    @Test
    fun `a game shows up on its release day, not before`() {
        val before = WikipediaConsoleCatalog.parse(feed, today = 20261104).map { it.title }
        val on = WikipediaConsoleCatalog.parse(feed, today = 20261105).map { it.title }
        assertEquals(false, "The Legend of Zelda: Ocarina of Time" in before)
        assertEquals(true, "The Legend of Zelda: Ocarina of Time" in on)
        // A year-only date counts once that year is over.
        assertEquals(true, "Due this year, day unknown" in WikipediaConsoleCatalog.parse(feed, today = 20270101).map { it.title })
    }
}
