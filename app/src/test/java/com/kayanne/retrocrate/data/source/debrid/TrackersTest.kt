package com.kayanne.retrocrate.data.source.debrid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackersTest {

    @Test
    fun `reads the trackers out of a site's magnet link`() {
        val magnet = "magnet:?xt=urn:btih:fe1f&dn=x&tr=http%3A%2F%2Fnyaa.tracker.wf%3A7777%2Fannounce" +
            "&tr=udp%3A%2F%2Fopen.stealth.si%3A80%2Fannounce"
        assertEquals(
            listOf("http://nyaa.tracker.wf:7777/announce", "udp://open.stealth.si:80/announce"),
            NyaaIndexer.trackersIn(magnet),
        )
    }

    @Test
    fun `parses the public list and puts the site's trackers first in the magnet`() {
        val list = PublicTrackers.parse("udp://a:1/announce\n\nudp://b:2/announce\n\nudp://a:1/announce\n")
        assertEquals(listOf("udp://a:1/announce", "udp://b:2/announce"), list)
        val magnet = TorrentCandidate("Game", "abc", null, 1, trackers = listOf("http://site/announce")).magnet
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:abc&dn=Game&tr=http%3A%2F%2Fsite%2Fannounce"))
    }
}
