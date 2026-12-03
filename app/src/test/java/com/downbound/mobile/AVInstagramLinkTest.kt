package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup

class AVInstagramLinkTest {
    @Test fun canonicalizesReelsAndUsernamePermalinks() {
        assertEquals("https://www.instagram.com/reel/AbC/", AVEngine.normalize("https://www.instagram.com/reels/AbC/?igsh=123"))
        assertEquals("https://www.instagram.com/reel/AbC/", AVEngine.normalize("https://www.instagram.com/example/reel/AbC/?utm_source=share"))
        assertEquals("https://www.instagram.com/p/AbC/", AVEngine.normalize("https://www.instagram.com/p/AbC/?img_index=2"))
    }
    @Test fun preservesOpaqueShareToken() {
        val alias="https://www.instagram.com/share/reel/Token_123/?igsh=123"
        assertTrue(AVInstagramLink.isAlias(alias))
        assertNull(AVInstagramLink.id(alias))
        assertEquals(alias,AVEngine.normalize(alias))
    }
    @Test fun prefersSharedReelOverProfileOrCaptionUrl() {
        val url="https://www.instagram.com/reels/AbC/"
        assertEquals(url,AVSharedLink.select(listOf("https://www.instagram.com/user/", "See https://example.com and "+url)))
    }
    @Test fun verifiesExactIdentity() {
        assertTrue(AVInstagramLink.samePost("https://www.instagram.com/reels/AbC/","https://www.instagram.com/reel/AbC/"))
        assertFalse(AVInstagramLink.samePost("https://www.instagram.com/reel/AbC/","https://www.instagram.com/reel/aBc/"))
        assertNull(AVInstagramLink.id("https://instagram.com.evil.com/reel/AbC/"))
        assertNull(AVInstagramLink.id("https://www.instagram.com/reels/"))
        assertNull(AVInstagramLink.id("https://www.instagram.com/reel/AbC/embed/"))
    }
    @Test fun refusesReelPosterWithoutVideo() {
        val doc=Jsoup.parse("""<script type="application/json">{"code":"AbC","display_url":"https://s.cdninstagram.com/a.jpg"}</script>""")
        assertNull(AVPostParser.parse(doc,"https://www.instagram.com/reel/AbC/"))
    }
    @Test fun matchesReelVideoVariants() {
        val doc=Jsoup.parse("""<script type="application/json">{"items":[{"code":"Other","video_url":"https://s.fbcdn.net/wrong.mp4"},{"code":"AbC","media_type":2,"video_versions":[{"url":"https://s.fbcdn.net/right.mp4"}]}]}</script>""")
        assertEquals("https://s.fbcdn.net/right.mp4",AVPostParser.parse(doc,"https://www.instagram.com/reel/AbC/")!!.items.single().url)
    }
    @Test fun detectsExplicitCopyrightFlag() {
        val inner=org.json.JSONObject("""{"context":{"shortcode":"AbC","copyright_blocked":true}}""")
        val outer=org.json.JSONObject().put("contextJSON",inner.toString())
        assertTrue(AVPostParser.instagramBlocked(Jsoup.parse("<script>s.handle("+outer+");</script>"),"https://www.instagram.com/reel/AbC/"))
    }
}
