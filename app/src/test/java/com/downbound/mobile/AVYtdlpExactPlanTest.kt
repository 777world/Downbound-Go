package com.downbound.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AVYtdlpExactPlanTest {
    private fun metadata():JSONObject = JSONObject("""{
      "id":"test","title":"Authorized fixture","availability":"public",
      "formats":[
        {"format_id":"18","height":360,"width":640,"ext":"mp4","vcodec":"avc1","acodec":"mp4a","url":"https://example.org/v.mp4"},
        {"format_id":"137","height":1080,"width":1920,"ext":"mp4","vcodec":"avc1","acodec":"none","url":"https://example.org/h.mp4"},
        {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a","url":"https://example.org/a.m4a"}
      ],"requested_formats":[{"format_id":"18","url":"https://example.org/v.mp4"}]
    }""")
    @Test fun matchesExactSelectedFormatAndStripsPreviousChoice() {
        val n=metadata()
        val merged=AVYtdlpPlan.forOutput(n.toString(),null,"fmt:m:18")
        assertNotNull(merged)
        assertFalse(JSONObject(merged!!).has("requested_formats"))
        assertNotNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:v:137"))
        assertNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:m:137"))
        assertNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:v:999"))
        assertNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:v:137+ba"))
    }
    @Test fun rejectsPrivateAndRestrictedMetadata() {
        for(value in listOf("private","premium_only","subscriber_only","needs_auth")){
            val n=metadata().put("availability",value)
            assertTrue(AVYtdlpPlan.restricted(n))
            assertNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:m:18"))
        }
        val n=metadata()
        n.getJSONArray("formats").getJSONObject(0).put("http_headers",JSONObject().put("Authorization","fixture"))
        assertNull(AVYtdlpPlan.forOutput(n.toString(),null,"fmt:m:18"))
    }
}
