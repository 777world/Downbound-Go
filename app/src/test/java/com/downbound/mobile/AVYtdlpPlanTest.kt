package com.downbound.mobile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class AVYtdlpPlanTest {
    @Test fun acceptsPublicVideo() {
        assertTrue(AVYtdlpPlan.eligible(JSONObject("""{"id":"1","title":"Test","url":"https://example.org/v.mp4"}""")))
    }
    @Test fun nullAvailabilityDoesNotPreventPublicPlanReuse() {
        assertTrue(AVYtdlpPlan.eligible(JSONObject("""{"id":"1","title":"Test","url":"https://example.org/v.mp4","availability":null}""")))
    }
    @Test fun rejectsProtectedOrAuthenticatedOrPlaylistMetadata() {
        for(extra in listOf("\"has_drm\":true","\"is_live\":true","\"cookies\":\"secret\"","\"http_headers\":{\"Authorization\":\"secret\"}","\"entries\":[]","\"formats\":[{\"url\":\"http://example.org/v.mp4\"}]"))
            assertFalse(extra,AVYtdlpPlan.eligible(JSONObject("""{"id":"1","title":"Test","url":"https://example.org/v.mp4",$extra}""")))
    }
}