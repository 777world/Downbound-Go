package com.downbound.mobile

import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVXHydrationTest {
    private val source="https://x.com/example/status/123"
    private fun tweet(id:String="123",protected:Boolean=false,status:String="Available",sensitive:Boolean=false):String =
        """{"__typename":"Tweet","rest_id":"$id","legacy":{"possibly_sensitive":$sensitive},"details":{"full_text":"Public video"},"core":{"user_results":{"result":{"privacy":{"protected":$protected},"core":{"screen_name":"example"}}}},"media_entities2":[{"type":"video","ext_media_availability":{"status":"$status"},"video_info":{"duration_millis":12000,"variants":[{"content_type":"video/mp4","bitrate":200,"url":"https://video.twimg.com/$id.mp4"}]}}]}"""
    private fun page(vararg tweets:String):org.jsoup.nodes.Document {
        val json="""{"data":{"posts":[${tweets.joinToString(",")}]}}"""
        val raw="(\$R=>\$R[35].next({kind:1,value:"+JSONObject.quote(json)+"}))(window.fixture)"
        return Jsoup.parse("<script>"+raw+"</script>")
    }
    @Test fun parsesExactPublicHydrationMedia() {
        val r=AVXProvider.parse(page(tweet("999"),tweet()),source)!!
        assertEquals("https://video.twimg.com/123.mp4",r.items.single().url)
        assertEquals(12000L,r.items.single().durationMs)
        assertEquals("Public video",r.title)
        assertEquals("example",r.creator)
    }
    @Test fun neverSelectsReplyMedia() {
        assertNull(AVXProvider.parse(page(tweet("999")),source))
    }
    @Test(expected=AVSourceUnavailable::class) fun deniesProtectedDuplicate() {
        AVXProvider.parse(page(tweet(),tweet(protected=true)),source)
    }
    @Test(expected=AVSourceUnavailable::class) fun deniesUnavailableMedia() {
        AVXProvider.parse(page(tweet(status="Unavailable")),source)
    }
    @Test(expected=AVSourceUnavailable::class) fun deniesSensitivePost() {
        AVXProvider.parse(page(tweet(sensitive=true)),source)
    }
    @Test fun ignoresArbitraryScriptStrings() {
        val json="""{"data":{"posts":[${tweet()}]}}"""
        val doc=Jsoup.parse("<script>other({value:"+JSONObject.quote(json)+"})</script>")
        assertNull(AVXProvider.parse(doc,source))
    }
}
