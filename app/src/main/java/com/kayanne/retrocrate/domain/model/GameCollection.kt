package com.kayanne.retrocrate.domain.model

// A game series in the catalog (Mario Kart, Pokémon, Mega Man), from Wikidata's series data — see
// SeriesCollections. `id` is the series' normalized name, stable from week to week; `name` is how
// Wikidata writes it; `coverArtUrls` are a few member covers for a collage tile.
@kotlinx.serialization.Serializable
data class GameCollection(
    val id: String,
    val name: String,
    val size: Int,
    val coverArtUrls: List<String> = emptyList(),
)
