package com.kayanne.retrocrate.data.source.series

import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection

/** The catalog's collections, and which games are in each. */
data class CatalogCollections(
    val collections: List<GameCollection>,
    val members: Map<String, List<Game>>,
) {
    companion object {
        val EMPTY = CatalogCollections(emptyList(), emptyMap())
    }
}

/**
 * Groups the catalog into its game series (see [GameSeries]). A series becomes a collection once
 * the catalog has enough of its games to browse. When two series hold nearly the same games (a
 * franchise and its one game series), only the bigger one is shown.
 */
object SeriesCollections {

    private const val MIN_MEMBERS = 3
    private const val SAME_GAMES = 0.8   // overlap at which two series are the same collection
    private const val MAX_COVERS = 4

    fun build(games: List<Game>, index: SeriesIndex): CatalogCollections {
        if (games.isEmpty() || index.isEmpty) return CatalogCollections.EMPTY
        val bySeries = LinkedHashMap<Series, MutableList<Game>>()
        for (game in games) {
            for (series in index.seriesOf(game.title)) bySeries.getOrPut(series) { ArrayList() }.add(game)
        }
        val candidates = bySeries.filterValues { it.size >= MIN_MEMBERS }
            .entries.sortedByDescending { it.value.size }

        val kept = ArrayList<Pair<Series, List<Game>>>()
        val keptIds = ArrayList<Set<String>>()
        for ((series, members) in candidates) {
            val ids = members.mapTo(HashSet()) { it.id }
            if (keptIds.none { overlap(ids, it) >= SAME_GAMES }) {
                kept.add(series to members)
                keptIds.add(ids)
            }
        }
        // Series that ran across many consoles first (Mario, Mega Man), then the biggest.
        val ordered = kept.sortedWith(
            compareByDescending<Pair<Series, List<Game>>> { (_, m) -> m.mapTo(HashSet()) { it.platform }.size }
                .thenByDescending { it.second.size },
        )
        return CatalogCollections(
            collections = ordered.map { (series, members) ->
                GameCollection(
                    id = series.id,
                    name = series.name,
                    size = members.size,
                    coverArtUrls = newestFirst(members).mapNotNull { it.boxArtUrl }.distinct().take(MAX_COVERS),
                )
            },
            members = ordered.associate { (series, members) -> series.id to newestFirst(members) },
        )
    }

    private fun newestFirst(games: List<Game>): List<Game> =
        games.sortedWith(compareByDescending<Game> { it.releaseYear ?: 0 }.thenBy { it.title })

    // Shared games over all games of the two: a sub-series (Mario Kart inside Mario) scores low and
    // stays its own collection; a franchise and its game series that hold the same games score high.
    private fun overlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val shared = a.count { it in b }.toDouble()
        return shared / (a.size + b.size - shared)
    }
}
