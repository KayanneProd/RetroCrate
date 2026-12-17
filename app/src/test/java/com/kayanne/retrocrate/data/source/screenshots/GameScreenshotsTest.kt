package com.kayanne.retrocrate.data.source.screenshots

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameScreenshotsTest {

    @Test
    fun `steam's hit must be the same game, not its soundtrack`() {
        val body = """{"total":2,"items":[{"type":"app","name":"Hades II Original Soundtrack","id":2950840},{"type":"app","name":"Hades II","id":1145350}]}"""
        assertEquals(1145350, GameScreenshots.steamMatch(body, "Hades II"))
        assertNull(GameScreenshots.steamMatch(body, "Hades"))
    }

    @Test
    fun `steam screenshots are the full size ones`() {
        val body = """{"1145350":{"success":true,"data":{"screenshots":[{"id":0,"path_thumbnail":"https://x/a.600x338.jpg","path_full":"https://x/a.1920x1080.jpg"}]}}}"""
        assertEquals(listOf("https://x/a.1920x1080.jpg"), GameScreenshots.steamShots(body, 1145350))
    }

    @Test
    fun `the article is the first candidate that is a game, followed through redirects`() {
        val body = """{"query":{"redirects":[{"from":"Mario Kart World (video game)","to":"Mario Kart World"}],
            "pages":[{"title":"Mario Kart World (2025 video game)","missing":true},
            {"pageid":1,"title":"Mario Kart World","description":"2025 video game","pageimage":"Mario_Kart_World_Cover_Artwork.png"}]}}"""
        val candidates = listOf("Mario Kart World (video game)", "Mario Kart World (2025 video game)", "Mario Kart World")
        assertEquals("Mario Kart World" to "Mario_Kart_World_Cover_Artwork.png", GameScreenshots.wikiArticle(body, candidates))
        val notAGame = """{"query":{"pages":[{"pageid":2,"title":"Hades","description":"Greek god of the underworld"}]}}"""
        assertNull(GameScreenshots.wikiArticle(notAGame, listOf("Hades")))
    }

    // Mirrors the real answer for Mario Kart World: console photos (shared), icons (svg) and the cover.
    @Test
    fun `only the article's own gameplay pictures are kept`() {
        val body = """{"query":{"pages":[
            {"title":"File:Nintendo Switch 2 release in NYC 59.jpg","imagerepository":"shared","imageinfo":[{"mime":"image/jpeg","thumburl":"https://c/nyc.jpg"}]},
            {"title":"File:WPVG icon 2016.svg","imagerepository":"local","imageinfo":[{"mime":"image/svg+xml","thumburl":"https://e/icon.png"}]},
            {"title":"File:Mario Kart World Cover Artwork.png","imagerepository":"local","imageinfo":[{"mime":"image/png","url":"https://e/cover.png"}]},
            {"title":"File:Mario Kart World Knockout Tour.jpeg","imagerepository":"local","imageinfo":[{"mime":"image/jpeg","url":"https://e/knockout.jpeg"}]}]}}"""
        assertEquals(listOf("https://e/knockout.jpeg"), GameScreenshots.wikiShots(body, "Mario_Kart_World_Cover_Artwork.png"))
    }
}
