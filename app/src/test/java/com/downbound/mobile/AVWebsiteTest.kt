package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*

class AVWebsiteTest {
    private val page="https://example.org/watch/123"
    @Test fun resolvesRelativePublicMp4() {
        val doc=Jsoup.parse("""<title>Sample</title><video poster="/poster.jpg"><source src="/movie.mp4" type="video/mp4"></video>""",page)
        val result=AVWebsite.parse(doc,page)!!
        assertEquals("https://example.org/movie.mp4",result.items.single().url)
        assertEquals("https://example.org/poster.jpg",result.items.single().thumbnail)
    }
    @Test fun doesNotTreatPosterAsVideo() {
        assertNull(AVWebsite.parse(Jsoup.parse("""<video poster="/poster.jpg"></video>""",page),page))
    }
    @Test fun rejectsUnrelatedCanonicalMetadata() {
        assertNull(AVWebsite.parse(Jsoup.parse("""<meta property="og:url" content="https://example.org/other"><meta property="og:video" content="https://example.org/movie.mp4">""",page),page))
    }
    @Test(expected=AVSourceUnavailable::class) fun respectsDownloadRestriction() {
        AVWebsite.parse(Jsoup.parse("""<video controlslist="nodownload" src="/movie.mp4"></video>""",page),page)
    }
    @Test fun rejectsBlobAndInsecureMedia() {
        assertNull(AVWebsite.parse(Jsoup.parse("""<video src="blob:https://example.org/id"></video><video src="http://example.org/movie.mp4"></video>""",page),page))
    }
    @Test fun identifiesDirectFileTypes() {
        assertTrue(AVWebsite.looksLikeFile("https://example.org/movie.mp4?x=1"))
        assertFalse(AVWebsite.looksLikeFile(page))
        assertTrue(AVWebsite.isFileMime("video/mp4"))
        assertFalse(AVWebsite.isFileMime("text/html;charset=UTF-8"))
    }
    @Test fun selectsPublishedHlsWhenNoMp4Exists() {
        val doc=Jsoup.parse("""<video><source src="/index.m3u8" type="application/vnd.apple.mpegurl"></video>""",page)
        assertEquals("hls-ts",AVWebsite.parse(doc,page)!!.items.single().format)
    }
}
