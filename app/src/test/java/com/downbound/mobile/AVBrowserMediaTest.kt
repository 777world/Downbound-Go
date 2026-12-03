package com.downbound.mobile
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Test
import org.junit.Assert.*

class AVBrowserMediaTest {
    private fun payload(vararg urls:String)=JSONObject.quote(JSONObject().put("title","Example").put("urls",JSONArray(urls.toList())).toString())
    @Test fun selectsPublicVideoHosts() {
        val r=AVBrowserMedia.parse(payload("https://video.twimg.com/a.mp4","https://video.twimg.com.evil.example/x.mp4","https://video.twimg.com/a.mp4"),"https://x.com/example/status/123")
        assertEquals(listOf("https://video.twimg.com/a.mp4"),r!!.items.map { it.url })
    }
    @Test fun rejectsBlobAndCredentials() {
        assertNull(AVBrowserMedia.parse(payload("blob:https://example.org/a","https://user@example.org/a.mp4","http://example.org/a.mp4"),"https://example.org/page"))
    }
    @Test fun recognizesFacebookMedia() {
        assertNotNull(AVBrowserMedia.parse(payload("https://s.fbcdn.net/a.mp4"),"https://www.facebook.com/reel/123/"))
    }
    @Test fun rejectsInvalidPayload() {
        assertNull(AVBrowserMedia.parse("null","https://example.org/page"))
    }
}
