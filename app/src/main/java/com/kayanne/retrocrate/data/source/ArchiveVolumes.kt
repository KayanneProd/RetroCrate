package com.kayanne.retrocrate.data.source

// Big releases are split into volumes because file hosts cap upload sizes. These are the naming
// conventions of the archivers themselves (format facts, not a list of games or sites):
//   - RAR 3+:   name.part1.rar, name.part2.rar, …  (or part01, part001)
//   - RAR 2:    name.rar, name.r00, name.r01, …
//   - Split:    name.7z.001, name.zip.001, name.nsp.001, …  (7-Zip/HJSplit byte splits)
// A set is downloaded whole and opened as one archive, so it lands like any other game.
object ArchiveVolumes {

    enum class Kind { RAR_PARTS, RAR_OLD, SPLIT }

    data class Volume(val setName: String, val index: Int, val kind: Kind)

    private val RAR_PARTS = Regex("(?i)^(.+)\\.part0*(\\d+)\\.rar$")
    private val RAR_OLD_NEXT = Regex("(?i)^(.+)\\.r(\\d{2,3})$")
    private val RAR_OLD_FIRST = Regex("(?i)^(.+)\\.rar$")
    private val SPLIT = Regex("^(.+)\\.(\\d{3})$")

    // The volume a file name is, or null if it isn't one. A bare "name.rar" is volume 0 of an old-style
    // set only when its .r00 siblings exist, so it's reported here and [setOf] decides.
    fun of(filename: String): Volume? {
        val name = filename.substringAfterLast('/').substringAfterLast('\\')
        RAR_PARTS.find(name)?.let { return Volume(it.groupValues[1].lowercase(), it.groupValues[2].toInt(), Kind.RAR_PARTS) }
        RAR_OLD_NEXT.find(name)?.let { return Volume(it.groupValues[1].lowercase(), it.groupValues[2].toInt() + 1, Kind.RAR_OLD) }
        SPLIT.find(name)?.let { return Volume(it.groupValues[1].lowercase(), it.groupValues[2].toInt(), Kind.SPLIT) }
        RAR_OLD_FIRST.find(name)?.let { return Volume(it.groupValues[1].lowercase(), 0, Kind.RAR_OLD) }
        return null
    }

    // Every file in [all] that belongs to the same set as [picked], in volume order; just [picked]
    // when it isn't part of a set (a lone .rar is a whole archive, not volume 0).
    fun <T> setOf(picked: T, all: List<T>, name: (T) -> String): List<T> {
        val volume = of(name(picked)) ?: return listOf(picked)
        val members = all
            .mapNotNull { item -> of(name(item))?.takeIf { it.setName == volume.setName && sameFamily(it.kind, volume.kind) }?.let { item to it } }
            .distinctBy { it.second.index }
            .sortedBy { it.second.index }
        if (members.size < 2) return listOf(picked)
        return members.map { it.first }
    }

    // True when these names form one multi-volume set.
    fun isSet(names: List<String>): Boolean {
        if (names.size < 2) return false
        val volumes = names.map { of(it) ?: return false }
        return volumes.map { it.setName }.distinct().size == 1 && volumes.map { it.index }.distinct().size == names.size
    }

    // The names in volume order (the first is the one an archiver opens).
    fun ordered(names: List<String>): List<String> = names.sortedBy { of(it)?.index ?: Int.MAX_VALUE }

    fun isSplit(names: List<String>): Boolean = names.isNotEmpty() && names.all { of(it)?.kind == Kind.SPLIT }

    // What a byte split joins back into: "Game.nsp.001" → "Game.nsp".
    fun joinedName(firstVolume: String): String = firstVolume.replace(SPLIT, "$1")

    // The name the whole set goes by, for matching it to a game: "Game.part1.rar" → "Game.rar",
    // "Game.r00" → "Game.rar", "Game.7z.001" → "Game.7z". Not a volume → unchanged.
    fun setDisplayName(filename: String): String {
        val name = filename.substringAfterLast('/').substringAfterLast('\\')
        RAR_PARTS.find(name)?.let { return it.groupValues[1] + ".rar" }
        RAR_OLD_NEXT.find(name)?.let { return it.groupValues[1] + ".rar" }
        SPLIT.find(name)?.let { return it.groupValues[1] }
        return name
    }

    private fun sameFamily(a: Kind, b: Kind) = a == b
}
