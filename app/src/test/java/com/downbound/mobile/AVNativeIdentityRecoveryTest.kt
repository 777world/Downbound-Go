package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVNativeIdentityRecoveryTest {
    @Test fun groupPermalinksRetainGroupAndPostIdentity() {
        val a="https://www.facebook.com/groups/example/posts/123/"
        val b="https://www.facebook.com/groups/example/permalink/123/"
        assertTrue(AVPostIdentity.samePage(a,b))
        assertEquals(b,AVShareHandoff.canonical(a,b))
        assertEquals("facebook-group:example:123",AVSessionRecovery.identity(a,b))
        assertFalse(AVPostIdentity.samePage(a,"https://www.facebook.com/groups/other/posts/123/"))
        assertFalse(AVPostIdentity.samePage(a,"https://www.facebook.com/watch/?v=123"))
        assertNull(AVSessionRecovery.identity(a,"https://www.facebook.com/groups/example/posts/999/"))
        assertEquals(a,AVSharedLink.select(listOf("https://example.org",a)))
    }
    @Test fun tiktokRecoveryIsBoundToExactPost() {
        val a="https://www.tiktok.com/@test/video/123"
        val b="https://www.tiktok.com/@test/video/999"
        val short="https://vm.tiktok.com/Example/"
        assertEquals(a,AVShareHandoff.canonical(short,a))
        assertEquals("tiktok:123",AVSessionRecovery.identity(short,a))
        assertNull(AVSessionRecovery.identity(a,b))
        assertNull(AVSessionRecovery.identity(short,""))
        assertNull(AVPostIdentity.tiktokId("https://www.tiktok.com/@test/video/123abc"))
    }
    @Test fun xRecoveryRejectsContradictoryCanonical() {
        val a="https://x.com/example/status/123"
        assertEquals("x:123",AVSessionRecovery.identity(a,"https://twitter.com/example/status/123"))
        assertNull(AVSessionRecovery.identity(a,"https://x.com/example/status/456"))
        assertNull(AVSessionRecovery.identity(a,"https://example.org/status/123"))
    }
    @Test fun tiktokDurationIsConvertedToMilliseconds() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","video":{"duration":12.5,"downloadAddr":"https://a.tiktokcdn.com/video.mp4"}}</script>""")
        assertEquals(12500L,AVPostParser.parse(doc,"https://www.tiktok.com/@test/video/123")!!.items.single().durationMs)
    }
    @Test fun xDurationIsPreserved() {
        val doc=Jsoup.parse("""<script type="application/json">{"id_str":"123","mediaDetails":[{"type":"video","video_info":{"duration_millis":12345,"variants":[{"content_type":"video/mp4","url":"https://video.twimg.com/a.mp4"}]}}]}</script>""")
        assertEquals(12345L,AVXProvider.parse(doc,"https://x.com/example/status/123")!!.items.single().durationMs)
    }
    @Test(expected=AVSourceUnavailable::class) fun restrictedCarouselChildStopsWholePost() {
        val doc=Jsoup.parse("""<script type="application/json">{"shortcode":"AbC","carousel_media":[{"media_type":1,"display_url":"https://s.cdninstagram.com/a.jpg"},{"media_type":2,"has_drm":true,"video_url":"https://s.fbcdn.net/b.mp4"}]}</script>""")
        AVPostParser.parse(doc,"https://www.instagram.com/p/AbC/")
    }
}
