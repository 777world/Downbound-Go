package com.downbound.mobile

import org.jsoup.Jsoup
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AVYouTubeProviderTest {
    private val source="https://www.youtube.com/watch?v=eRsGyueVLvQ"
    private fun response():JSONObject=JSONObject()
        .put("playabilityStatus",JSONObject().put("status","OK"))
        .put("videoDetails",JSONObject().put("videoId","eRsGyueVLvQ").put("title","Open film").put("author","Creator").put("lengthSeconds","12"))
        .put("streamingData",JSONObject().put("formats",org.json.JSONArray().put(JSONObject()
            .put("mimeType","video/mp4; codecs=\"avc1.42001e, mp4a.40.2\"")
            .put("width",640).put("height",360).put("url","https://r1.googlevideo.com/videoplayback?itag=18"))))
    private fun page(n:JSONObject)=Jsoup.parse("<script>var ytInitialPlayerResponse = "+n.toString()+";</script>")
    private fun format(n:JSONObject)=n.getJSONObject("streamingData").getJSONArray("formats").getJSONObject(0)
    @Test fun directlyPublishedCombinedFormatIsNative(){
        val r=AVYouTubeProvider.parse(page(response()),source)!!
        assertFalse(r.items.single().extractor)
        assertEquals(360,r.items.single().quality)
        assertEquals(12000L,r.items.single().durationMs)
        assertEquals(360,GoMediaSelection.jobs(r,setOf(0),"media",false,0,null,emptySet()).single().quality)
    }
    @Test fun missingCombinedFormatsReturnsNoNativeResult(){
        val n=response();n.getJSONObject("streamingData").remove("formats")
        assertNull(AVYouTubeProvider.parse(page(n),source))
    }
    @Test fun refusesChallengeAndUntrustedUrls(){
        for(u in listOf("https://r1.googlevideo.com/videoplayback?n=challenge","https://googlevideo.com.bad.example/videoplayback?itag=18","https://r1.googlevideo.com/videoplayback?%6e=challenge")){
            val n=response();format(n).put("url",u)
            assertNull(AVYouTubeProvider.parse(page(n),source))
        }
        val n=response();format(n).put("signatureCipher","opaque")
        assertNull(AVYouTubeProvider.parse(page(n),source))
    }
    @Test fun refusesSeparateAndProtectedFormats(){
        val n=response();format(n).put("mimeType","video/mp4; codecs=\"avc1.42001e\"")
        assertNull(AVYouTubeProvider.parse(page(n),source))
        val m=response();format(m).put("drmFamilies",org.json.JSONArray().put("WIDEVINE"))
        assertNull(AVYouTubeProvider.parse(page(m),source))
    }
    @Test(expected=AVSourceUnavailable::class) fun requiresMatchingVideoId(){
        val n=response();n.getJSONObject("videoDetails").put("videoId","abcdefghijk")
        AVYouTubeProvider.parse(page(n),source)
    }
    @Test(expected=AVSourceUnavailable::class) fun stopsAtLoginRequirement(){
        val n=response();n.getJSONObject("playabilityStatus").put("status","LOGIN_REQUIRED")
        AVYouTubeProvider.parse(page(n),source)
    }
}
