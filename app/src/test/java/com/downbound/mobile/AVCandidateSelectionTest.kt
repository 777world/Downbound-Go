package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVCandidateSelectionTest {
    @Test fun selectsSecondPublishedResourceWhenFirstBroken() {
        val attempted=mutableListOf<String>()
        val selected=AVCandidateSelection.choose(listOf("a","b","c")) {
            attempted.add(it)
            if(it=="b") AVCandidateSelection.Outcome.VALID else AVCandidateSelection.Outcome.BROKEN
        }
        assertEquals("b",selected)
        assertEquals(listOf("a","b"),attempted)
    }
    @Test fun stopsAtAccessRefusal() {
        val attempted=mutableListOf<String>()
        try {
            AVCandidateSelection.choose(listOf("a","b")) {
                attempted.add(it)
                AVCandidateSelection.Outcome.REFUSED
            }
            fail("Must stop")
        } catch(e:AVSourceUnavailable) { assertEquals(listOf("a"),attempted) }
    }
    @Test fun boundedAndDeduplicated() {
        val attempted=mutableListOf<String>()
        assertNull(AVCandidateSelection.choose(listOf("a","a","b","c","d")) {
            attempted.add(it);AVCandidateSelection.Outcome.BROKEN
        })
        assertEquals(listOf("a","b","c"),attempted)
    }
    @Test fun rejectsHtmlEvenWithImageMime() {
        val html="<html>not an image</html>".toByteArray()
        assertFalse(AVCandidateSelection.matches("Image","image/jpeg",html,html.size))
        val jpeg=byteArrayOf(-1,-40,-1,-32,0,0,0,0)
        assertTrue(AVCandidateSelection.matches("Image","image/jpeg",jpeg,jpeg.size))
        val mp4=byteArrayOf(0,0,0,24,102,116,121,112)
        assertTrue(AVCandidateSelection.matches("Video","video/mp4",mp4,mp4.size))
        assertFalse(AVCandidateSelection.matches("Image","image/jpeg",mp4,mp4.size))
    }
    @Test fun preservesAlternateAddressesForExactPhoto() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","imagePost":{"images":[{"imageURL":{"urlList":["https://a.tiktokcdn.com/one.jpg","https://b.tiktokcdn.com/one.jpg","https://untrusted.example/one.jpg"]}},{"imageURL":{"urlList":["https://a.tiktokcdn.com/two.jpg"]}}]}}</script>""")
        val result=AVPostParser.parse(doc,"https://www.tiktok.com/@test/photo/123")!!
        assertEquals(2,result.items.size)
        assertEquals(listOf("https://b.tiktokcdn.com/one.jpg"),result.items.first().alternatives)
        assertEquals("https://a.tiktokcdn.com/two.jpg",result.items.last().url)
    }
}
