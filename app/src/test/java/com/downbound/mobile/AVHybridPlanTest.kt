package com.downbound.mobile

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject

class AVHybridPlanTest {
    private fun fixture()=JSONObject("""{"id":"sample","title":"Public fixture","url":"https://example.org/video.mp4","protocol":"https","ext":"mp4","height":720,"vcodec":"avc1","acodec":"mp4a","formats":[{"url":"https://example.org/video.mp4"}]}""")
    @Test fun acceptsSelectedProgressiveOnly() {
        assertEquals(720,AVHybridPlan.select(fixture(),0)?.height)
        assertEquals(720,AVHybridPlan.select(fixture(),720)?.height)
        assertNull(AVHybridPlan.select(fixture(),1080))
        assertNull(AVHybridPlan.select(fixture().put("acodec","none"),720))
    }
    @Test fun refusesProtectedOrHeaderDependentStreams() {
        assertNull(AVHybridPlan.select(fixture().put("has_drm",true),0))
        assertNull(AVHybridPlan.select(fixture().put("cookies","secret"),0))
        assertNull(AVHybridPlan.select(fixture().put("http_headers",JSONObject().put("User-Agent","Other")),0))
        assertNull(AVHybridPlan.select(fixture().put("protocol","m3u8_native"),0))
        assertNull(AVHybridPlan.select(fixture().put("requested_formats",org.json.JSONArray().put(JSONObject()).put(JSONObject())),0))
    }
}
