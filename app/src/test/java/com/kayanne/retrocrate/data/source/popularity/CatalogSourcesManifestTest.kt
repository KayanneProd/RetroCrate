package com.kayanne.retrocrate.data.source.popularity

import com.kayanne.retrocrate.data.source.LibretroThumbnails
import com.kayanne.retrocrate.data.source.consoles.WikipediaConsoleCatalog
import com.kayanne.retrocrate.data.source.libretro.LibretroCatalogSource
import com.kayanne.retrocrate.data.source.openvgdb.OpenVgdbSource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The weekly popularity job (tools/popularity) must look up the same platforms the app catalogs.
 * Rather than keep a second copy of those lists by hand, this test writes them from the app's own
 * code to tools/popularity/catalog_sources.json, and fails if the committed copy is stale.
 *
 * To refresh it after changing platforms: run the tests with -DupdateManifest (or just commit the
 * file this test writes to build/catalog_sources.json).
 */
class CatalogSourcesManifestTest {

    private fun expected(): String {
        val systems = OpenVgdbSource.SYSTEM_SHORT_NAMES
        val repos = LibretroCatalogSource.PLATFORMS.mapNotNull { LibretroThumbnails.REPO_FOR[it] }
        val consoles = WikipediaConsoleCatalog.PLATFORMS.map { it.displayName }
        fun list(items: List<String>) = items.joinToString(",\n    ", "[\n    ", "\n  ]") { "\"$it\"" }
        return "{\n  \"openvgdbSystems\": ${list(systems)},\n  \"libretroRepos\": ${list(repos)},\n  \"wikipediaConsoles\": ${list(consoles)}\n}\n"
    }

    @Test
    fun popularityJobLooksUpTheSamePlatformsAsTheApp() {
        val manifest = File("../tools/popularity/catalog_sources.json")
        val want = expected()
        File("build/catalog_sources.json").apply { parentFile?.mkdirs() }.writeText(want)
        if (System.getProperty("updateManifest") != null) manifest.writeText(want)
        assertEquals(
            "tools/popularity/catalog_sources.json is out of date: copy app/build/catalog_sources.json over it",
            want,
            manifest.takeIf { it.exists() }?.readText(),
        )
    }
}
