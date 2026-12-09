package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVFacebookProviderTest {
    private val source="https://www.facebook.com/example/videos/123"
    @Test fun exactVideoThumbnailDoesNotUseOtherPosts() {
        val doc=Jsoup.parse("""<script type="application/json">{"videos":[{"id":"999","thumbnail":"https://s.fbcdn.net/wrong.jpg"},{"id":"123","playable_url":"https://s.fbcdn.net/right.mp4","preferred_thumbnail":{"image":{"uri":"https://s.fbcdn.net/right.jpg"}}}]}</script>""")
        assertEquals("https://s.fbcdn.net/right.jpg",AVFacebookProvider.parse(doc,source)?.items?.single()?.thumbnail)
    }
    @Test fun selectsExactPublicPost() {
        val doc=Jsoup.parse("""<script type="application/json">{"videos":[{"id":"999","playable_url":"https://s.fbcdn.net/other.mp4"},{"id":"123","browser_native_sd_url":"https://s.fbcdn.net/sd.mp4","browser_native_hd_url":"https://s.fbcdn.net/hd.mp4"}]}</script>""")
        assertEquals("https://s.fbcdn.net/hd.mp4",AVFacebookProvider.parse(doc,source)?.items?.single()?.url)
    }
    @Test fun ranksRepresentationsAcrossExactVideoObjects() {
        val doc=Jsoup.parse("""<script type="application/json">{"videos":[{"id":"123","sd_src":"https://s.fbcdn.net/sd.mp4"},{"id":"999","hd_src":"https://s.fbcdn.net/wrong.mp4"},{"id":"123","hd_src":"https://s.fbcdn.net/hd.mp4"}]}</script>""")
        val item=AVFacebookProvider.parse(doc,source)!!.items.single()
        assertEquals("https://s.fbcdn.net/hd.mp4",item.url)
        assertEquals(listOf("https://s.fbcdn.net/sd.mp4"),item.alternatives)
    }
    @Test fun normalizesStructuredTitlesWithoutExposingJson() {
        val a=Jsoup.parse("""<script type="application/json">{"id":"123","title":{"text":"Public video","ranges":[]},"hd_src":"https://s.fbcdn.net/hd.mp4"}</script>""")
        assertEquals("Public video",AVFacebookProvider.parse(a,source)?.title)
        val b=Jsoup.parse("""<script type="application/json">{"id":"123","title":"{\"text\":\"Public video\"}","hd_src":"https://s.fbcdn.net/hd.mp4"}</script>""")
        assertEquals("Public video",AVFacebookProvider.parse(b,source)?.title)
        val c=Jsoup.parse("""<meta property="og:title" content="Fallback title"><script type="application/json">{"id":"123","title":{"ranges":[]},"hd_src":"https://s.fbcdn.net/hd.mp4"}</script>""")
        assertEquals("Fallback title",AVFacebookProvider.parse(c,source)?.title)
    }
    @Test fun rejectsUnrelatedPost() {
        assertNull(AVFacebookProvider.parse(Jsoup.parse("""<script type="application/json">{"id":"999","playable_url":"https://s.fbcdn.net/other.mp4"}</script>"""),source))
    }
    @Test fun rejectsLookalikeHost() {
        assertNull(AVFacebookProvider.parse(Jsoup.parse("""<script type="application/json">{"id":"123","playable_url":"https://s.fbcdn.net.example.org/other.mp4"}</script>"""),source))
    }
    @Test(expected=AVSourceUnavailable::class) fun rejectsRestrictedVideo() {
        AVFacebookProvider.parse(Jsoup.parse("""<script type="application/json">{"id":"123","is_private":true,"playable_url":"https://s.fbcdn.net/other.mp4"}</script>"""),source)
    }
    @Test(expected=AVSourceUnavailable::class) fun identifiesTikTokUnavailableStatus() {
        val doc=Jsoup.parse("""<script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">{"__DEFAULT_SCOPE__":{"webapp.video-detail":{"statusCode":10204,"statusMsg":"status_self_see"}}}</script>""")
        AVPostParser.parse(doc,"https://www.tiktok.com/@example/video/123")
    }
    @Test fun identifiesWatchAndReelLinks() {
        assertEquals("123",AVFacebookProvider.id("https://www.facebook.com/watch/?v=123"))
        assertEquals("123",AVFacebookProvider.id("https://www.facebook.com/reel/123/"))
        assertNull(AVFacebookProvider.id("https://evil.example/reel/123/"))
    }
    @Test fun recognizesCaptionedVideoAndLegacyLink() {
        assertEquals("123",AVFacebookProvider.id("https://www.facebook.com/a/videos/a-caption/123/"))
        assertEquals("123",AVFacebookProvider.id("https://www.facebook.com/video.php?v=123"))
        assertNull(AVFacebookProvider.id("https://www.facebook.com/share/r/abc/?v=123"))
    }
    @Test fun recognizesExactPublicStructuredVideo() {
        val doc=Jsoup.parse("""<script type="application/ld+json">{"id":"123","@type":"VideoObject","contentUrl":"https://s.fbcdn.net/valid.mp4"}</script>""")
        assertEquals("https://s.fbcdn.net/valid.mp4",AVFacebookProvider.parse(doc,source)?.items?.single()?.url)
    }
    @Test fun recognizesExactModernProgressiveDelivery() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","videoDeliveryResponseFragment":{"videoDeliveryResponseResult":{"progressive_urls":[{"progressive_url":"https://s.fbcdn.net/sd.mp4","metadata":{"height":360}},{"progressive_url":"https://s.fbcdn.net/hd.mp4","metadata":{"height":720}}]}}}</script>""")
        assertEquals("https://s.fbcdn.net/hd.mp4",AVFacebookProvider.parse(doc,source)?.items?.single()?.url)
    }
    @Test fun parsesCurrentPublicReelLegacyDeliveryAndDuration() {
        val doc=Jsoup.parse("""<script type="application/json">{"video":{"id":"123","creation_story":{"short_form_video_context":{"video":{"id":"123","playable_duration_in_ms":11791,"first_frame_thumbnail":{"uri":"https://s.fbcdn.net/frame.jpg"}},"playback_video":{"id":"123","length_in_second":11.791,"videoDeliveryLegacyFields":{"id":"123","browser_native_hd_url":"https://s.fbcdn.net/hd.mp4","browser_native_sd_url":"https://s.fbcdn.net/sd.mp4"}}}}}}</script>""")
        val item=AVFacebookProvider.parse(doc,source)!!.items.single()
        assertEquals("https://s.fbcdn.net/hd.mp4",item.url)
        assertEquals("https://s.fbcdn.net/frame.jpg",item.thumbnail)
        assertEquals(11791L,item.durationMs)
    }
    @Test fun legacyDeliveryWithoutMatchingChildCannotSelectWrongReel() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","videoDeliveryLegacyFields":{"id":"999","browser_native_hd_url":"https://s.fbcdn.net/other.mp4"}}</script>""")
        assertNull(AVFacebookProvider.parse(doc,source))
    }
    @Test fun constructsPublicEmbedForExactNumericId() {
        assertEquals("https://www.facebook.com/video/embed?video_id=123",AVFacebookProvider.publicEmbed("123"))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsEmbedParameterInjection() {
        AVFacebookProvider.publicEmbed("123&other=1")
    }
    @Test fun parsesLegacyVideoConfigEnvelope() {
        val doc=Jsoup.parse("""<script>handleServerJS({"instances":[["x",["VideoConfig"],[{"video_id":"123","videoData":[{"hd_src":"https://s.fbcdn.net/hd.mp4","sd_src":"https://s.fbcdn.net/sd.mp4"}]}]] ]});</script>""")
        val item=AVFacebookProvider.parse(doc,source)!!.items.single()
        assertEquals("https://s.fbcdn.net/hd.mp4",item.url)
        assertEquals(listOf("https://s.fbcdn.net/sd.mp4"),item.alternatives)
    }
    @Test fun rejectsLegacyChildWithDifferentId() {
        val doc=Jsoup.parse("""<script>s.handle({"video_id":"123","videoData":[{"video_id":"999","hd_src":"https://s.fbcdn.net/wrong.mp4"}]});</script>""")
        assertNull(AVFacebookProvider.parse(doc,source))
    }
    @Test(expected=AVSourceUnavailable::class) fun rejectsRestrictedLegacyChild() {
        val doc=Jsoup.parse("""<script>s.handle({"video_id":"123","videoData":[{"has_drm":true,"hd_src":"https://s.fbcdn.net/hd.mp4"}]});</script>""")
        AVFacebookProvider.parse(doc,source)
    }
    @Test fun recognizesExplicitPublicHlsField() {
        val doc=Jsoup.parse("""<script type="application/json">{"id":"123","hls_playlist_urls":[{"hls_playlist_url":"https://s.fbcdn.net/index.m3u8"}]}</script>""")
        assertEquals("hls-ts",AVFacebookProvider.parse(doc,"https://www.facebook.com/example/videos/123")!!.items.single().format)
    }
}
