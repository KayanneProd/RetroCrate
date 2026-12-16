package com.kayanne.retrocrate.data.source.ddl

import com.kayanne.retrocrate.domain.model.Platform
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NxbrewSourceTest {

    // The hosts come from the debrid services' own lists; MultiUp isn't on either, so its rows drop.
    @Before
    fun hosts() {
        HosterLinks.useForTest(
            mapOf(
                "Real-Debrid" to listOf("1fichier.com", "mega.nz", "drive.google.com", "file.al", "drop.download"),
                "Premiumize" to listOf("1fichier.com", "datanodes.to"),
            ),
        )
    }

    @Test
    fun `a label names a host when a word or the whole label is the host's name`() {
        assertEquals("1fichier.com", HosterLinks.domainFor("1Fichier"))
        assertEquals("mega.nz", HosterLinks.domainFor("MEGA"))
        assertEquals("drive.google.com", HosterLinks.domainFor("Google Drive"))
        assertEquals("datanodes.to", HosterLinks.domainFor("Data Nodes"))
        assertNull(HosterLinks.domainFor("Download"))
        assertNull(HosterLinks.domainFor("MultiUp"))
    }

    @Test
    fun `a captured url is a host only when a service unlocks it`() {
        assertTrue(HosterLinks.isHosterUrl("https://1fichier.com/?abc"))
        assertTrue(HosterLinks.isHosterUrl("https://www.mega.nz/file/x"))
        assertFalse(HosterLinks.isHosterUrl("https://ads.example.com/1fichier.com"))
        assertFalse(HosterLinks.isHosterUrl("https://multiup.io/x"))
    }

    @Test
    fun `hosts more services unlock sort first`() {
        assertEquals(2, HosterLinks.supportCount("1Fichier"))
        assertEquals(1, HosterLinks.supportCount("DataNodes"))
    }

    // Mirrors NXBrew's real markup: two regions, each with a base section (host in <strong>, anchor
    // "Download") and update/DLC sections (hosts as comma-separated anchor text). MultiUp is a gateway
    // we intentionally can't unlock, so it should never survive.
    private val deadCellsHtml = """
        <article>
        <p><strong>Download Links</strong></p>
        <p><strong>Region Asia [0100FC000AEF0000]</strong></p>
        <p><strong>Base Game NSP (444 MB)</strong></p>
        <p><strong>DataNodes</strong><br><a href="https://ouo.io/asia1">Download</a></p>
        <p><strong>1Fichier</strong><br><a href="https://ouo.io/asia2">Download</a></p>
        <p><strong>MultiUp</strong><br><a href="https://ouo.io/asia3">Download</a></p>
        <p><strong>Update 1.25.0 (v2686976)</strong></p>
        <p><a href="https://ouo.io/asiau1">DataNodes</a>, <a href="https://ouo.io/asiau2">1Fichier</a></p>
        <p><strong>DLC Pack (5 DLCs)</strong></p>
        <p><a href="https://ouo.io/asiad1">DataNodes</a>, <a href="https://ouo.io/asiad2">1Fichier</a></p>
        <p><strong>Region USA [0100646009FBE000]</strong></p>
        <p><strong>Base Game NSP (443 MB)</strong></p>
        <p><strong>DataNodes</strong><br><a href="https://ouo.io/usa1">Download</a></p>
        <p><strong>1Fichier</strong><br><a href="https://ouo.io/usa2">Download</a></p>
        <p><strong>MultiUp</strong><br><a href="https://ouo.io/usa3">Download</a></p>
        <p><strong>Update 1.25.0 (v3014656)</strong></p>
        <p><a href="https://ouo.io/usau1">DataNodes</a>, <a href="https://ouo.io/usau2">1Fichier</a></p>
        <p><strong>DLC Pack (5 DLCs)</strong></p>
        <p><a href="https://ouo.io/usad1">DataNodes</a>, <a href="https://ouo.io/usad2">1Fichier</a></p>
        </article>
    """.trimIndent()

    private val tomodachiHtml = """
        <article>
        <p><strong>Download Links</strong></p>
        <p><strong>Base Game XCI (6.58 GB)</strong></p>
        <p><strong>DataNodes</strong><br><a href="https://ouo.io/b1">Download</a></p>
        <p><strong>1Fichier</strong><br><a href="https://ouo.io/b2">Download</a></p>
        <p><strong>Update v1.0.1 (v65536)</strong></p>
        <p><a href="https://ouo.io/u1a">DataNodes</a>, <a href="https://ouo.io/u1b">1Fichier</a></p>
        <p><strong>Update v1.0.2 (v131072)</strong></p>
        <p><a href="https://ouo.io/u2a">DataNodes</a>, <a href="https://ouo.io/u2b">1Fichier</a></p>
        <p><strong>Update 1.0.3 (v196608)</strong></p>
        <p><a href="https://ouo.io/u3a">DataNodes</a>, <a href="https://ouo.io/u3b">1Fichier</a></p>
        </article>
    """.trimIndent()

    @Test
    fun `prefers USA region and drops other regions`() {
        val files = NxbrewSource.parseFiles(Jsoup.parse(deadCellsHtml))
        assertTrue(files.isNotEmpty())
        assertTrue(files.all { it.region == "USA" })
    }

    @Test
    fun `drops the MultiUp gateway host`() {
        val files = NxbrewSource.parseFiles(Jsoup.parse(deadCellsHtml))
        assertFalse(files.any { it.host == "MultiUp" })
        assertTrue(files.any { it.host == "1Fichier" })
        assertTrue(files.any { it.host == "DataNodes" })
    }

    @Test
    fun `splits base update and dlc sections`() {
        val files = NxbrewSource.parseFiles(Jsoup.parse(deadCellsHtml))
        val sections = files.map { it.section }.toSet()
        assertEquals(setOf(NxbrewSection.BASE, NxbrewSection.UPDATE, NxbrewSection.DLC), sections)
    }

    @Test
    fun `keeps each update version as a distinct variant`() {
        val files = NxbrewSource.parseFiles(Jsoup.parse(tomodachiHtml))
        val updateVariants = files.filter { it.section == NxbrewSection.UPDATE }.map { it.variantLabel }.distinct()
        assertEquals(3, updateVariants.size)
        assertTrue(files.all { it.region == null })
    }

    @Test
    fun `matches the same game with format noise on the result`() {
        assertTrue(
            NxbrewSource.titleCovered("Kill It With Fire Switch NSP (eShop)", "Kill It With Fire"),
        )
    }

    @Test
    fun `does not match a numbered sequel to the base game`() {
        assertFalse(
            NxbrewSource.titleCovered("Kill It With Fire 2 Switch NSP", "Kill It With Fire"),
        )
    }

    @Test
    fun `matches a sequel to the correct sequel query`() {
        assertTrue(
            NxbrewSource.titleCovered("Kill It With Fire 2 Switch NSP", "Kill It With Fire 2"),
        )
    }

    @Test
    fun `does not match the base game to a sequel query`() {
        assertFalse(
            NxbrewSource.titleCovered("Kill It With Fire Switch NSP", "Kill It With Fire 2"),
        )
    }

    @Test
    fun `distinguishes roman-numeral sequels`() {
        assertTrue(NxbrewSource.titleCovered("Bayonetta II NSP", "Bayonetta II"))
        assertFalse(NxbrewSource.titleCovered("Bayonetta II NSP", "Bayonetta"))
    }

    @Test
    fun `a version string on the base game does not count as a sequel number`() {
        assertTrue(
            NxbrewSource.titleCovered("Kill It With Fire Switch NSP + Update v1.0.1", "Kill It With Fire"),
        )
    }

    @Test
    fun `rejects an unrelated title`() {
        assertFalse(
            NxbrewSource.titleCovered("Super Mario Odyssey Switch NSP", "Kill It With Fire"),
        )
    }

    @Test
    fun `search term strips punctuation that breaks NXBrew search`() {
        // The "!" made NXBrew's WordPress search return nothing; the game is found without it.
        assertEquals("Kill It With Fire 2", NxbrewSource.searchTerm("Kill It With Fire! 2"))
    }

    @Test
    fun `search term keeps accented letters and drops symbols`() {
        assertEquals("Pokémon Legends Arceus", NxbrewSource.searchTerm("Pokémon Legends: Arceus"))
        assertEquals("Fire Emblem Engage", NxbrewSource.searchTerm("Fire Emblem™ Engage"))
    }

    // Real markup from a big game (Tears of the Kingdom, 16 GB): each host's base game is split into
    // parts, one shortener link per part. MultiUp isn't a host the services unlock, so it drops.
    private val splitPage = """
        <article>
        <p><strong>Base Game NSP (16356.16 MB)</strong></p>
        <p><strong>DataNodes</strong><br><a href="https://ouo.io/dn1">Part1</a>, <a href="https://ouo.io/dn2">Part2</a></p>
        <p><strong>1Fichier</strong><br><a href="https://ouo.io/f2">Part2</a>, <a href="https://ouo.io/f1">Part1</a></p>
        <p><strong>MultiUp</strong><br><a href="https://ouo.io/m1">Part1</a>, <a href="https://ouo.io/m2">Part2</a></p>
        <p><strong>Update v1.4.2</strong></p>
        <p><a href="https://ouo.io/u1">1Fichier</a></p>
        </article>
    """.trimIndent()

    @Test
    fun `a host's parts become one download with every part in order`() {
        val files = NxbrewSource.parseFiles(Jsoup.parse(splitPage))
        val base = files.filter { it.section == NxbrewSection.BASE }
        assertEquals(listOf("1Fichier", "DataNodes"), base.map { it.host }.sorted())
        assertEquals(listOf("https://ouo.io/f1", "https://ouo.io/f2"), base.single { it.host == "1Fichier" }.ouoUrls)
        assertEquals(listOf("https://ouo.io/dn1", "https://ouo.io/dn2"), base.single { it.host == "DataNodes" }.ouoUrls)
        assertEquals(listOf("https://ouo.io/u1"), files.single { it.section == NxbrewSection.UPDATE }.ouoUrls)
    }

    @Test
    fun `reads part labels`() {
        assertEquals(2, NxbrewSource.partNumber("Part2"))
        assertEquals(10, NxbrewSource.partNumber(" part 10 "))
        assertNull(NxbrewSource.partNumber("Download"))
    }

    @Test
    fun `a page title says which switch it is for`() {
        assertEquals(Platform.SWITCH_2, NxbrewSource.consoleOf("Mario Kart World Switch 2 [PC Emulation]"))
        assertEquals(Platform.SWITCH_2, NxbrewSource.consoleOf("Kirby And The Forgotten Land – Nintendo Switch 2 Edition NUP"))
        assertEquals(Platform.SWITCH_2, NxbrewSource.consoleOf("Super Mario Bros.™ Wonder Switch™ 2 Edition"))
        assertEquals(Platform.SWITCH, NxbrewSource.consoleOf("Kirby and the Forgotten Land Switch NSP + Update"))
        assertEquals(Platform.SWITCH, NxbrewSource.consoleOf("Kill It With Fire 2 Switch NSP"))
    }

    @Test
    fun `a listed page whose title matches is the confident pick`() {
        val listed = listOf(
            "https://nxbrew.net/deltarune-switch-nsp-update-eshop/" to "Deltarune Switch NSP + Update 1.07 (eShop)",
            "https://nxbrew.net/undertale-switch-nsp-update-eshop/" to "Undertale Switch NSP + Update (eShop)",
        )
        val games = NxbrewSource.rank(listed, "UNDERTALE", Platform.SWITCH)
        assertEquals(listOf("https://nxbrew.net/undertale-switch-nsp-update-eshop/"), games.map { it.pageUrl })
        assertTrue(games.single().confident)
    }

    @Test
    fun `the published list reads its own format`() {
        val list = NxbrewIndex.parse("""{"generated":"x","games":[{"id":26637,"t":"Undertale Switch NSP","u":"https://nxbrew.net/undertale-switch-nsp-update-eshop/"},{"id":3,"t":"","u":"https://nxbrew.net/x/"}]}""")
        assertEquals(listOf(26637), list.map { it.id })
    }

    @Test
    fun `api search results become page and title pairs`() {
        val posts = NxbrewSource.parsePosts(
            """[{"link":"https:\/\/nxbrew.net\/deltarune-chapter-12-switch-nsp-update-eshop\/","title":{"rendered":"Deltarune Chapter 1&#038;2 Switch NSP"}},{"link":"https:\/\/elsewhere.example\/x-y\/","title":{"rendered":"X"}}]""",
        )
        assertEquals(listOf("https://nxbrew.net/deltarune-chapter-12-switch-nsp-update-eshop/" to "Deltarune Chapter 1&2 Switch NSP"), posts)
    }

    // The API's post body has the same download area as the page, without the site around it.
    @Test
    fun `an api post body gives the same files as the page`() {
        val html = """<p><strong>Download Links</strong></p><div><div><p><strong>Base Game NSP (172 MB)</strong></p></div><div><p><strong>DataNodes</strong><br><a href="https://ouo.io/b1">Download</a></p><p><strong>1Fichier</strong><br><a href="https://ouo.io/b2">Download</a></p></div></div><div><div><p><strong>Update 1.11 (v131072)</strong></p></div><div><p><a href="https://ouo.io/u1">DataNodes</a>, <a href="https://ouo.io/u2">1Fichier</a></p></div></div>"""
        val body = kotlinx.serialization.json.buildJsonArray {
            add(kotlinx.serialization.json.buildJsonObject { put("content", kotlinx.serialization.json.buildJsonObject { put("rendered", kotlinx.serialization.json.JsonPrimitive(html)) }) })
        }.toString()
        val doc = NxbrewSource.postDocument(body, "https://nxbrew.net/undertale-switch-nsp-update-eshop/")!!
        val files = NxbrewSource.parseFiles(doc)
        assertEquals(listOf("1Fichier", "DataNodes"), files.filter { it.section == NxbrewSection.BASE }.map { it.host })
        assertEquals(2, files.count { it.section == NxbrewSection.UPDATE })
        assertNull(NxbrewSource.postDocument("[]", "https://nxbrew.net/x-y/"))
    }
}
