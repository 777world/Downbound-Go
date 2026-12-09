package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVPostParserTest {
    @Test fun matchesTikTokPhotoPostAndPreservesOrder() {
        val doc=Jsoup.parse("""<script type="application/json">{"items":[{"id":"999","imagePost":{"images":[{"imageURL":{"urlList":["https://a.tiktokcdn.com/wrong.jpg"]}}]}},{"id":"123","desc":"Photos","imagePost":{"images":[{"imageURL":{"urlList":["https://a.tiktokcdn.com/one.jpg"]}},{"imageURL":{"urlList":["https://a.tiktokcdn.com/two.jpg"]}}]}}]}</script>""")
        val result=AVPostParser.parse(doc,"https://www.tiktok.com/@test/photo/123")
        assertNotNull(result)
        assertEquals(listOf("https://a.tiktokcdn.com/one.jpg","https://a.tiktokcdn.com/two.jpg"),result!!.items.map{it.url})
        assertEquals(listOf("Image","Image"),result.items.map{it.kind})
    }
    @Test fun matchesInstagramMixedCarousel() {
        val doc=Jsoup.parse("""<script type="application/json">{"shortcode":"AbC","carousel_media":[{"media_type":1,"display_url":"https://s.cdninstagram.com/a.jpg"},{"media_type":2,"video_url":"https://s.fbcdn.net/b.mp4","display_url":"https://s.cdninstagram.com/b.jpg"}]}</script>""")
        val result=AVPostParser.parse(doc,"https://www.instagram.com/p/AbC/")
        assertNotNull(result)
        assertEquals(listOf("Image","Video"),result!!.items.map{it.kind})
    }
    @Test fun rejectsUnrelatedAndUntrustedAssets() {
        val doc=Jsoup.parse("""<script type="application/json">{"items":[{"shortcode":"Wrong","display_url":"https://s.cdninstagram.com/a.jpg"},{"shortcode":"AbC","display_url":"https://cdninstagram.com.evil.example/a.jpg"}]}</script>""")
        assertNull(AVPostParser.parse(doc,"https://www.instagram.com/p/AbC/"))
    }
    @Test fun doesNotMistakeVideoPosterForDownloadableVideo() {
        val doc=Jsoup.parse("""<script type="application/json">{"shortcode":"AbC","is_video":true,"display_url":"https://s.cdninstagram.com/a.jpg"}</script>""")
        assertNull(AVPostParser.parse(doc,"https://www.instagram.com/reel/AbC/"))
    }
    @Test fun permitsObservedTikTokVideoHostAndRejectsLookalike() {
        val url="https://www.tiktok.com/@test/video/123"
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","video":{"downloadAddr":"https://v16-webapp-prime.tiktok.com/media/example.mp4"}}</script>""")
        assertEquals("https://v16-webapp-prime.tiktok.com/media/example.mp4",AVPostParser.parse(doc,url)?.items?.single()?.url)
        val evil=Jsoup.parse("""<script type="application/json">{"id":"123","video":{"downloadAddr":"https://v16-webapp-prime.tiktok.com.evil.example/media/example.mp4"}}</script>""")
        assertNull(AVPostParser.parse(evil,url))
    }
    @Test fun rejectsExplicitlyPrivatePost() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","privateItem":true,"video":{"downloadAddr":"https://v16-webapp-prime.tiktok.com/media/example.mp4"}}</script>""")
        assertAccessDenied { AVPostParser.parse(doc,"https://www.tiktok.com/@test/video/123") }
    }
    @Test fun parsesPublicInstagramEmbedEnvelope() {
        val inner=org.json.JSONObject().put("gql_data",org.json.JSONObject().put("shortcode_media",org.json.JSONObject("""{"shortcode":"AbC","edge_sidecar_to_children":{"edges":[{"node":{"is_video":false,"display_url":"https://s.cdninstagram.com/a.jpg"}},{"node":{"is_video":true,"video_url":"https://s.fbcdn.net/b.mp4"}}]}}""")))
        val outer=org.json.JSONObject().put("contextJSON",inner.toString())
        val doc=Jsoup.parse("<script>s.handle("+outer.toString()+");</script>")
        assertEquals(listOf("Image","Video"),AVPostParser.parse(doc,"https://www.instagram.com/p/AbC/")!!.items.map{it.kind})
    }
    @Test fun doesNotResolveCopyrightBlockedEmbed() {
        val inner=org.json.JSONObject("""{"context":{"shortcode":"AbC","copyright_blocked":true},"gql_data":{"shortcode_media":{"shortcode":"AbC","is_video":true,"video_url":"https://s.fbcdn.net/b.mp4"}}}""")
        val outer=org.json.JSONObject().put("contextJSON",inner.toString())
        assertAccessDenied { AVPostParser.parse(Jsoup.parse("<script>s.handle("+outer.toString()+");</script>"),"https://www.instagram.com/p/AbC/") }
    }
    @Test fun acceptsStructuredDownloadAddress() {
        val doc=Jsoup.parse("""<script type="application/json">{"aweme_id":"123","video":{"download_addr":{"url_list":["https://untrusted.example/ignored.mp4","https://v16-webapp-prime.tiktok.com/valid.mp4"]}}}</script>""")
        assertEquals("https://v16-webapp-prime.tiktok.com/valid.mp4",AVPostParser.parse(doc,"https://www.tiktok.com/@test/video/123")?.items?.single()?.url)
    }
    @Test fun doesNotOfferDisabledDownloads() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","item_control":{"can_download":false},"video":{"downloadAddr":"https://v16-webapp-prime.tiktok.com/valid.mp4"}}</script>""")
        assertAccessDenied { AVPostParser.parse(doc,"https://www.tiktok.com/@test/video/123") }
    }
    @Test fun conflictingPublicNodeDoesNotOverrideRestriction() {
        val doc=Jsoup.parse("""<script type="application/json">{"items":[{"id":"123","video":{"downloadAddr":"https://a.tiktokcdn.com/test.mp4"}},{"id":"123","downloadDisabled":true}]}</script>""")
        assertAccessDenied { AVPostParser.parse(doc,"https://www.tiktok.com/@test/video/123") }
    }
    private fun assertAccessDenied(block:()->Unit) {
        try { block();fail("Expected terminal access denial") }
        catch(e:AVSourceUnavailable){assertFalse(AVEnginePolicy.mayFallback(e))}
    }
    @Test fun rejectsIncompletePhotoCarousel() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","imagePost":{"images":[{"imageURL":{"urlList":["https://a.tiktokcdn.com/one.jpg"]}},{"imageURL":{"urlList":["https://bad.example/two.jpg"]}}]}}</script>""")
        assertNull(AVPostParser.parse(doc,"https://www.tiktok.com/@test/photo/123"))
    }
    @Test fun acceptsAlternativePhotoSchema() {
        val doc=Jsoup.parse("""<script type="application/json">{"aweme_id":"123","image_post_info":{"images":[{"display_image":{"url_list":["https://a.tiktokcdn.com/one.jpg"]}},{"display_image":{"url_list":["https://a.tiktokcdn.com/two.jpg"]}}]}}</script>""")
        assertEquals(2,AVPostParser.parse(doc,"https://www.tiktok.com/@test/photo/123")?.items?.size)
    }
}
