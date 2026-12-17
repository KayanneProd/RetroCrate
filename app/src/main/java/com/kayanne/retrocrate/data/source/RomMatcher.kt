package com.kayanne.retrocrate.data.source

import com.kayanne.retrocrate.domain.model.Platform
import java.text.Normalizer

// Pure, network-free matching logic shared by every RomSource. This is the fix for the long-
// standing "Internet Archive handed back a random file" bug: instead of grabbing the first file
// with a ROM extension out of a multi-game item, we score each candidate against the game we
// actually want and reject anything that isn't a confident match.
object RomMatcher {

    // A file we might download. Sources adapt their listing rows to this.
    data class Candidate(val filename: String, val sizeBytes: Long?)

    // Below this score we'd rather return nothing than risk the wrong game. Honest "not found"
    // beats silently downloading Mario Party when the user asked for Mario Kart.
    private const val MATCH_THRESHOLD = 0.85

    // Every console's own file types plus the archives a ROM usually comes wrapped in, built from
    // extensionsFor so a new console's formats count everywhere without a second list to keep.
    val ROM_EXTENSIONS: Set<String> by lazy {
        Platform.entries.flatMapTo(HashSet()) { extensionsFor(it) } + ARCHIVE_WRAPPERS
    }

    // Generic archive wrappers — a ROM of any platform can hide inside one, so they can't be typed
    // by extension. They're only ever a fallback, behind a file that carries this platform's own
    // extension.
    private val ARCHIVE_WRAPPERS = setOf("zip", "7z", "rar")

    // The bare-ROM extensions that belong to each platform. The single guard against downloading the
    // wrong console's version of a multi-platform title (e.g. an N64 request grabbing the Game Boy
    // Color "A Bug's Life" .gbc). Disc systems share container extensions (.iso/.bin/.cue/.chd), which
    // is unavoidable and fine — title + item matching disambiguates those; the cartridge systems that
    // actually collide on title are cleanly separated here.
    fun extensionsFor(platform: Platform): Set<String> = when (platform) {
        Platform.NES -> setOf("nes", "fds", "unf")
        Platform.SNES -> setOf("smc", "sfc")
        Platform.N64 -> setOf("z64", "n64", "v64")
        Platform.GAMECUBE -> setOf("iso", "gcm", "gcz", "rvz")
        Platform.WII -> setOf("iso", "wbfs", "rvz", "wad", "gcz")
        Platform.WII_U -> setOf("wud", "wux", "wua")
        Platform.SWITCH -> setOf("nsp", "xci", "nsz", "xcz")
        // Switch 2 dumps circulate as .nup (NXBrew's "NUP ROM") as well as the Switch containers.
        Platform.SWITCH_2 -> setOf("nup", "nsp", "xci", "nsz", "xcz")
        Platform.GAME_BOY -> setOf("gb")
        Platform.GAME_BOY_COLOR -> setOf("gbc")
        Platform.GAME_BOY_ADVANCE -> setOf("gba", "srl")
        Platform.VIRTUAL_BOY -> setOf("vb")
        Platform.NINTENDO_DS -> setOf("nds", "dsi", "srl")
        Platform.NINTENDO_3DS -> setOf("3ds", "cci", "cxi", "cia")
        Platform.GENESIS -> setOf("md", "smd", "gen", "32x", "bin")
        Platform.SEGA_MASTER_SYSTEM -> setOf("sms")
        Platform.GAME_GEAR -> setOf("gg")
        Platform.SEGA_CD -> setOf("iso", "bin", "cue", "chd", "img")
        Platform.SEGA_32X -> setOf("32x", "bin", "md", "smd")
        Platform.SATURN -> setOf("sat", "cue", "bin", "iso", "chd", "img")
        Platform.DREAMCAST -> setOf("cdi", "gdi", "chd")
        Platform.TURBOGRAFX_16 -> setOf("pce", "bin", "cue", "chd", "iso")
        Platform.ATARI_2600 -> setOf("a26", "bin")
        Platform.ATARI_5200 -> setOf("a52", "bin")
        Platform.ATARI_7800 -> setOf("a78", "bin")
        Platform.ATARI_LYNX -> setOf("lnx", "lyx")
        Platform.ATARI_JAGUAR -> setOf("j64", "jag", "bin")
        Platform.THREEDO -> setOf("iso", "bin", "cue", "chd", "img")
        Platform.PS1 -> setOf("bin", "cue", "img", "pbp", "chd", "iso")
        Platform.PS2 -> setOf("iso", "bin", "cue", "chd", "cso")
        // Disc images, or PSN packages. Folder (JB) dumps only ever come wrapped in an archive.
        Platform.PS3 -> setOf("iso", "pkg")
        Platform.PSP -> setOf("iso", "cso", "pbp", "chd")
        Platform.PS_VITA -> setOf("vpk")
        // Disc images, bare executables, and Xenia's packed .zar.
        Platform.XBOX_360 -> setOf("iso", "xex", "zar")
    }

    // A compressed archive is never larger than the ROM inside it, so if an opaque `.zip`/`.7z`/`.rar`
    // already exceeds a cartridge platform's largest possible ROM, it cannot be that platform's game —
    // it's a different console's version of the same title (an N64 request matching a ~460 MB
    // PlayStation "A Bug's Life" disc). Caps are generous (well above the largest real cartridge) and
    // only gate the archive fallback, where extension can't prove platform. Disc-based and large-cart
    // platforms have no useful upper bound → no gate (null); unknown sizes are allowed through.
    private fun maxCartridgeBytes(platform: Platform): Long? {
        val mb = 1024L * 1024L
        return when (platform) {
            Platform.NES -> 8 * mb
            Platform.SNES -> 16 * mb
            Platform.N64 -> 128 * mb
            Platform.GAME_BOY -> 8 * mb
            Platform.GAME_BOY_COLOR -> 16 * mb
            Platform.GAME_BOY_ADVANCE -> 64 * mb
            Platform.VIRTUAL_BOY -> 4 * mb
            Platform.GENESIS -> 16 * mb
            Platform.SEGA_MASTER_SYSTEM -> 8 * mb
            Platform.GAME_GEAR -> 8 * mb
            Platform.SEGA_32X -> 8 * mb
            Platform.TURBOGRAFX_16 -> 8 * mb
            Platform.ATARI_2600 -> 4 * mb
            Platform.ATARI_5200 -> 4 * mb
            Platform.ATARI_7800 -> 4 * mb
            Platform.ATARI_LYNX -> 4 * mb
            Platform.ATARI_JAGUAR -> 32 * mb
            Platform.NINTENDO_DS -> 1024 * mb
            Platform.NINTENDO_3DS, Platform.GAMECUBE, Platform.WII, Platform.WII_U,
            Platform.SWITCH, Platform.SWITCH_2, Platform.SATURN, Platform.DREAMCAST, Platform.SEGA_CD,
            Platform.THREEDO, Platform.PS1, Platform.PS2, Platform.PS3, Platform.PSP, Platform.PS_VITA,
            Platform.XBOX_360 -> null
        }
    }

    fun isPlausibleSize(sizeBytes: Long?, platform: Platform): Boolean {
        val cap = maxCartridgeBytes(platform) ?: return true
        return sizeBytes == null || sizeBytes <= cap
    }

    fun hasRomExtension(filename: String): Boolean =
        extensionOf(filename) in ROM_EXTENSIONS

    // True when two game titles are the same game, tolerating article position, punctuation, and
    // "&"/"and" differences. Used to find a game by title in a source's own catalog listing.
    fun titlesMatch(a: String, b: String): Boolean {
        val na = normalizeTitle(stripParentheticals(a))
        val nb = normalizeTitle(stripParentheticals(b))
        if (na.isBlank() || nb.isBlank()) return false
        if (na == nb) return true
        return jaccard(na.split(' ').toSet(), nb.split(' ').toSet()) >= MATCH_THRESHOLD
    }

    // True when an archive item's title names exactly this game. Once its bracketed tags, console
    // names, file formats, regions and version numbers are set aside, every word left must be one of
    // the game's own words. "Breath of the Wild Logo" leaves "logo", so a 3D print, soundtrack or
    // mod that borrows a game's name is not taken for the game, without keeping a list of such words.
    fun itemNamesGame(itemTitle: String, gameTitle: String): Boolean {
        val game = normalizeTitle(stripParentheticals(gameTitle))
        val gameWords = game.split(' ').toSet()
        val itemWords = withoutConsoleNames(normalizeTitle(stripParentheticals(itemTitle).replace(VERSION, " ")), game)
            .split(' ').filter { it.isNotBlank() }
        if (!itemWords.filter { it !in gameWords }.all { isTagWord(it) }) return false
        // What's left is the game's own words; it must still be the whole game, not a fragment.
        return titlesMatch(itemWords.filter { it in gameWords }.joinToString(" "), gameTitle)
    }

    // True when a title names this console and not a longer console name that contains it: "Wii U"
    // items aren't Wii collections, "PlayStation 2" items aren't PlayStation ones. Derived from the
    // Platform names, so a new platform needs nothing here.
    fun titleNamesPlatform(title: String, platform: Platform): Boolean {
        val t = " ${normalizeTitle(title)} "
        val own = " ${normalizeTitle(platform.displayName)} "
        if (own !in t) return false
        return Platform.entries.asSequence()
            .map { " ${normalizeTitle(it.displayName)} " }
            .filter { it != own && own in it }
            .none { it in t }
    }

    private fun isTagWord(word: String): Boolean =
        word in TAG_WORDS || YEAR.matches(word)

    // Takes console names out of a normalized item title as whole phrases, so their numbers go with
    // them: "Halo 3 Xbox 360" leaves "halo 3", "Mario Kart World Switch 2" leaves "mario kart world".
    // A bare number is never a tag on its own, or "Kill It With Fire 2" would pass for the first game.
    // A console name that is part of the game's own title ("Nintendo Switch Sports") stays.
    private fun withoutConsoleNames(item: String, game: String): String {
        var s = " $item "
        for (phrase in CONSOLE_PHRASES) {
            if (" $phrase " in " $game ") continue
            s = s.replace(" $phrase ", " ")
        }
        return s.trim()
    }

    // Every console's name, and the name without its maker ("Switch 2", "PlayStation 3") when that
    // still has a word in it ("Xbox 360" doesn't shorten to a bare "360"). Longest first.
    private val CONSOLE_PHRASES: List<String> by lazy {
        Platform.entries.flatMap { platform ->
            val words = normalizeTitle(platform.displayName).split(' ')
            val tail = words.drop(1)
            listOfNotNull(
                words.joinToString(" "),
                tail.joinToString(" ").takeIf { tail.isNotEmpty() && tail.any { w -> w.any(Char::isLetter) } },
            )
        }.distinct().sortedByDescending { it.length }
    }

    // Words an item title adds around a game's name that say how it's packaged, not what it is:
    // console names (from Platform), file formats (from ROM_EXTENSIONS) and dump/region vocabulary.
    private val TAG_WORDS: Set<String> by lazy {
        Platform.entries.flatMap { normalizeTitle(it.displayName).split(' ') }.filter { w -> w.any(Char::isLetter) }.toSet() +
            ROM_EXTENSIONS + DUMP_WORDS
    }
    private val DUMP_WORDS = setOf(
        "rom", "roms", "dump", "dumps", "usa", "us", "eur", "eu", "europe", "jpn", "jp", "japan",
        "world", "pal", "ntsc", "en", "multi",
    )
    // "v1.6", "1.0.2", "v3": a dump's version, taken out before the title is split into words.
    private val VERSION = Regex("(?i)\\bv\\d+(\\.\\d+)*\\b|\\b\\d+(\\.\\d+)+\\b")
    private val YEAR = Regex("(19|20)\\d\\d")

    // Picks the single best file for the requested game on the requested platform, or null if
    // nothing clears the bar.
    // 1. Exact No-Intro/Redump filename match always wins (can't be the wrong game).
    // 2. Otherwise score the normalized title against each candidate and take the best — but only if
    //    it clears MATCH_THRESHOLD.
    // Platform is enforced first: only files carrying this platform's own extension are considered,
    // so an N64 request can never resolve to the Game Boy Color copy of the same title. Generic
    // archives (.zip/.7z/.rar), which can't be platform-typed by extension, are tried only when no
    // native-extension file matches.
    fun bestMatch(
        title: String,
        platform: Platform,
        romFileName: String?,
        preferredRegion: String,
        candidates: List<Candidate>,
    ): Candidate? {
        val platformExts = extensionsFor(platform)
        val native = candidates.filter { extensionOf(it.filename) in platformExts }
        val archives = candidates.filter {
            extensionOf(it.filename) in ARCHIVE_WRAPPERS && isPlausibleSize(it.sizeBytes, platform)
        }
        return matchWithin(native, title, romFileName, preferredRegion)
            ?: matchWithin(archives, title, romFileName, preferredRegion)
    }

    private fun matchWithin(
        roms: List<Candidate>,
        title: String,
        romFileName: String?,
        preferredRegion: String,
    ): Candidate? {
        if (roms.isEmpty()) return null

        if (romFileName != null) {
            roms.firstOrNull { it.filename.equals(romFileName, ignoreCase = true) }
                ?.let { return it }
            // Some hosts wrap the ROM in a zip: "Super Mario 64 (USA).z64" -> "...(USA).z64.zip"
            // or zip the bare title. Match on the romFileName's base too.
            val romBase = normalizeTitle(stripExtension(romFileName))
            roms.firstOrNull { normalizeTitle(stripExtension(it.filename)) == romBase }
                ?.let { return it }
        }

        val target = normalizeTitle(title)
        if (target.isBlank()) return null

        // Among files that clear the bar, take the best score; break ties by region so an English/USA
        // copy always wins over Europe/Japan when both match equally well.
        val scored = roms
            .map { it to scoreTitle(target, preferredRegion, it.filename) }
            .filter { it.second >= MATCH_THRESHOLD }
            .sortedWith(
                compareByDescending<Pair<Candidate, Double>> { it.second }
                    .thenBy { regionRank(it.first.filename) },
            )

        return scored.firstOrNull()?.first
    }

    // Lower = more preferred. Always favour English/USA, then other English regions (Europe/UK/AU),
    // then unknown, with Japanese/other-language last — used to pick a region when several match.
    fun regionRank(filename: String): Int {
        val f = filename.lowercase()
        return when {
            "(usa" in f || "(u)" in f || "(us," in f || "(en)" in f || "(en," in f || "(world" in f -> 0
            "(europe" in f || "(eu" in f || "(e)" in f || "(uk" in f || "(australia" in f -> 1
            "(japan" in f || "(j)" in f || "(jpn" in f || "(jp" in f || "(korea" in f || "(china" in f -> 3
            else -> 2
        }
    }

    // 0.0 (no relation) … 1.0 (normalized titles identical). Region match is a small tie-breaker
    // bonus so USA wins over Japan when both otherwise match.
    fun scoreTitle(normalizedTarget: String, preferredRegion: String, candidateFilename: String): Double {
        val candidateTitle = normalizeTitle(stripParentheticals(stripExtension(candidateFilename)))
        if (candidateTitle.isBlank()) return 0.0

        val base = when {
            candidateTitle == normalizedTarget -> 1.0
            else -> jaccard(normalizedTarget.split(' ').toSet(), candidateTitle.split(' ').toSet())
        }
        if (base < MATCH_THRESHOLD) return base

        val regionBonus = if (candidateFilename.contains(preferredRegion, ignoreCase = true)) 0.001 else 0.0
        return (base + regionBonus).coerceAtMost(1.0)
    }

    // Normalizes a game title for comparison: lower-cased, articles moved to front, punctuation
    // flattened to spaces, "&" spelled out. "Legend of Zelda, The" and "The Legend of Zelda"
    // both become "the legend of zelda".
    // Every catalog pass (ranking, collections, regional copies, search) normalizes the same tens of
    // thousands of titles, so each answer is kept. Bounded: a catalog's worth, then it starts over.
    private val normalized = java.util.concurrent.ConcurrentHashMap<String, String>()
    private const val NORMALIZED_CAP = 200_000

    fun normalizeTitle(raw: String): String {
        normalized[raw]?.let { return it }
        val result = computeNormalizedTitle(raw)
        if (normalized.size >= NORMALIZED_CAP) normalized.clear()
        normalized[raw] = result
        return result
    }

    private fun computeNormalizedTitle(raw: String): String {
        // Accents folded, so "Pokémon" is "pokemon" and not "pok mon".
        var s = ACCENTS.replace(Normalizer.normalize(raw, Normalizer.Form.NFD), "").lowercase().trim()
        s = s.replace("&", " and ")
        // No-Intro comma-article form, also before a subtitle: "Legend of Zelda, The" and
        // "Legend of Zelda, The - Ocarina of Time" -> "the legend of zelda …"
        COMMA_ARTICLE.find(s)?.let { m ->
            s = "${m.groupValues[2]} ${m.groupValues[1]}${m.groupValues[3]}"
        }
        // Runs of anything else become one space, so no doubled spaces remain.
        return NON_ALNUM.replace(s, " ").trim()
    }

    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val ACCENTS = Regex("\\p{Mn}+")
    private val COMMA_ARTICLE = Regex("^(.*?),\\s*(the|a|an)(\\s+-\\s+.*)?$")

    private fun stripParentheticals(s: String): String =
        s.replace(PARENTHETICAL, " ").trim()

    private val PARENTHETICAL = Regex("[\\(\\[][^\\)\\]]*[\\)\\]]")

    private fun stripExtension(filename: String): String {
        var name = filename
        // Peel wrapper + format extensions: "game.z64.zip" -> "game".
        while (true) {
            val ext = extensionOf(name)
            if (ext.isEmpty() || ext !in ROM_EXTENSIONS) break
            name = name.substringBeforeLast('.')
        }
        return name
    }

    private fun extensionOf(filename: String): String =
        filename.substringAfterLast('.', "").lowercase().trim()

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return intersection / union
    }
}
