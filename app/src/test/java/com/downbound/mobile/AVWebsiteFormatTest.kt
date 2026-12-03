package com.downbound.mobile
import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*

class AVWebsiteFormatTest {
    private val page="https://example.org/watch/123"
    @Test fun resolvesWebmOnlyPage() {
        val doc=Jsoup.parse("""<video src="/movie.webm"></video>""",page)
        assertEquals("webm",AVWebsite.parse(doc,page)!!.items.single().format)
    }
    @Test fun resolvesDeclaredExtensionlessVideo() {
        val doc=Jsoup.parse("""<video><source src="/download/123" type="video/mp4"></video>""",page)
        assertEquals("mp4",AVWebsite.parse(doc,page)!!.items.single().format)
    }
    @Test fun keepsEquivalentSourcesRatherThanDuplicateItems() {
        val doc=Jsoup.parse("""<video><source src="/movie.mp4"><source src="/backup.mp4"><source src="/other.webm"></video>""",page)
        val result=AVWebsite.parse(doc,page)!!.items.single()
        assertEquals(listOf("https://example.org/backup.mp4"),result.alternatives)
    }
    @Test fun rejectsWrongWebmSignature() {
        val bytes=byteArrayOf(0x1a,0x45,0xdf.toByte(),0xa3.toByte(),0,0,0,0)
        assertTrue(AVCandidateSelection.matches("Video","video/webm",bytes,8,"webm"))
        assertFalse(AVCandidateSelection.matches("Video","video/mp4",bytes,8,"webm"))
        assertFalse(AVCandidateSelection.matches("Video","video/webm",ByteArray(8),8,"webm"))
    }
}
