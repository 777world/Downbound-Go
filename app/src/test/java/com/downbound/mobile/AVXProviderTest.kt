package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*

class AVXProviderTest {
    private val source="https://x.com/example/status/123"
    private fun page(json:String)=Jsoup.parse("<script type=\"application/json\">"+json+"</script>")
    @Test fun exactPostAndHighestQuality() {
        val doc=page("""{"posts":[{"id_str":"999","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/wrong.jpg"}]},{"id_str":"123","text":"Example #demo","mediaDetails":[{"type":"video","media_url_https":"https://pbs.twimg.com/poster.jpg","video_info":{"variants":[{"content_type":"video/mp4","bitrate":100,"url":"https://video.twimg.com/low.mp4"},{"content_type":"video/mp4","bitrate":200,"url":"https://video.twimg.com/high.mp4"}]}}]}]}""")
        val result=AVXProvider.parse(doc,source)!!
        assertEquals("https://video.twimg.com/high.mp4",result.items.single().url)
        assertEquals(listOf("https://video.twimg.com/low.mp4"),result.items.single().alternatives)
        assertEquals(listOf("#demo"),result.tags)
    }
    @Test fun preservesMixedPostOrder() {
        val doc=page("""{"id_str":"123","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/a.jpg"},{"type":"video","video_info":{"variants":[{"content_type":"video/mp4","url":"https://video.twimg.com/b.mp4"}]}}]}""")
        assertEquals(listOf("Image","Video"),AVXProvider.parse(doc,source)!!.items.map { it.kind })
    }
    @Test fun rejectsUnrelatedAndLookalike() {
        assertNull(AVXProvider.parse(page("""{"id_str":"999","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/a.jpg"}]}"""),source))
        assertNull(AVXProvider.parse(page("""{"id_str":"123","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com.evil.example/a.jpg"}]}"""),source))
    }
    @Test(expected=AVSourceUnavailable::class) fun rejectsProtectedPost() {
        AVXProvider.parse(page("""{"id_str":"123","user":{"protected":true},"mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/a.jpg"}]}"""),source)
    }
    @Test(expected=AVSourceUnavailable::class) fun conflictingRestrictedPostIsTerminal() {
        AVXProvider.parse(page("""{"posts":[{"id_str":"123","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/a.jpg"}]},{"id_str":"123","user":{"protected":true}}]}"""),source)
    }
    @Test fun recognizesPublishedHlsVariant() {
        val result=AVXProvider.parse(page("""{"id_str":"123","mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/a.jpg"},{"type":"video","video_info":{"variants":[{"content_type":"application/x-mpegURL","url":"https://video.twimg.com/a.m3u8"}]}}]}"""),source)
        assertEquals("hls-ts",result!!.items[1].format)
    }
}
