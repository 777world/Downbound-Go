package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class TorrentInputTest {
    @Test fun acceptsV1V2AndLocalSelectionPaths() {
        assertTrue(TorrentInput.isMagnet("magnet:?xt=urn:btih:"+"a".repeat(40)))
        assertTrue(TorrentInput.isMagnet("magnet:?xt=urn:btmh:1220"+"a".repeat(64)))
        assertTrue(TorrentInput.isLink("https://example.org/file.torrent?x=1"))
        assertTrue(TorrentInput.safeRelative("folder/file.bin"))
    }
    @Test fun rejectsMalformedMagnetsAndUnsafePaths() {
        assertFalse(TorrentInput.isMagnet("magnet:?xt=urn:btih:invalid"))
        assertFalse(TorrentInput.isLink("http://example.org/file.torrent"))
        for(p in listOf("../file","a/../b","C:/file","/absolute","a\\b","a//b"))assertFalse(p,TorrentInput.safeRelative(p))
    }
    @Test fun recognizesMagnetWithoutRoutingToMediaExtractor() {
        val magnet="magnet:?xt=urn:btih:"+"a".repeat(40)
        assertEquals(magnet,AVEngine.normalize(magnet))
        assertEquals("Torrent",classifyLink(magnet)?.provider)
        assertEquals(magnet,AVSharedLink.select(listOf(magnet)))
    }
    @Test fun explicitPeerHintsAreBoundedAndNumeric() {
        val m="magnet:?xt=urn:btih:"+"a".repeat(40)
        assertEquals(listOf("10.0.2.2" to 47861),TorrentInput.peerHints(m+"&x.pe=10.0.2.2%3A47861"))
        assertTrue(TorrentInput.peerHints(m+"&x.pe=localhost%3A12345&x.pe=127.0.0.1%3A12345&x.pe=8.8.8.8%3A80&x.pe=999.9.9.9%3A6000").isEmpty())
    }
}
