package com.kayanne.retrocrate.data.source.debrid

import java.net.URLEncoder

// One torrent result from an indexer. `infoHash` is what a debrid service needs to check its cache
// and unlock a direct link; `magnet` wraps it with a name and trackers for adding. `trackers` are the
// indexer site's own (Nyaa's torrents are seeded on Nyaa's tracker, not the public ones); the
// public list (PublicTrackers) is added after them.
data class TorrentCandidate(
    val name: String,
    val infoHash: String,
    val sizeBytes: Long?,
    val seeders: Int,
    val trackers: List<String> = emptyList(),
) {
    val magnet: String
        get() {
            val dn = URLEncoder.encode(name, "UTF-8")
            val tr = (trackers + PublicTrackers.current).distinct()
                .joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
            return "magnet:?xt=urn:btih:$infoHash&dn=$dn$tr"
        }
}
