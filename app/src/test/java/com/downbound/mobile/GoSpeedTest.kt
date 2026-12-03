package com.downbound.mobile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GoSpeedTest {
    @Test fun canonicalizesOnlyExactYouTubeVideoLinks() {
        val expected="https://www.youtube.com/watch?v=KWYO6FiYZ4g"
        assertEquals(expected,GoOutputOptions.videoKey("https://youtu.be/KWYO6FiYZ4g?si=example"))
        assertEquals(expected,GoOutputOptions.videoKey("https://www.youtube.com/watch?v=KWYO6FiYZ4g&list=PL123"))
        assertEquals(expected,GoOutputOptions.videoKey("https://www.youtube.com/shorts/KWYO6FiYZ4g"))
        assertNull(GoOutputOptions.videoKey("https://youtube.com.example.org/watch?v=KWYO6FiYZ4g"))
        assertNull(GoOutputOptions.videoKey("https://www.youtube.com/playlist?list=PL123"))
        assertNull(GoOutputOptions.videoKey("https://youtu.be:8443/KWYO6FiYZ4g"))
    }
    private val source="""{"id":"demo","title":"Demo","url":"https://example.org/video","formats":[{"url":"https://example.org/video","format_id":"18","vcodec":"avc1","acodec":"aac"}],"requested_formats":[{"url":"https://example.org/video"}],"requested_subtitles":{"en":{"url":"https://example.org/en"}},"subtitles":{"en":[{"url":"https://example.org/en","ext":"vtt"}]},"automatic_captions":{"en":[{"url":"https://example.org/auto","ext":"vtt"}],"ar":[{"url":"https://example.org/ar","ext":"vtt"}]}}"""
    @Test fun snapshotReselectsOutputWithoutPriorChoices() {
        val output=JSONObject(AVYtdlpPlan.forOutput(source,null)!!)
        assertFalse(output.has("requested_formats"))
        assertFalse(output.has("requested_subtitles"))
        assertFalse(output.has("automatic_captions"))
        assertFalse(output.has("subtitles"))
        assertEquals("18",output.getJSONArray("formats").getJSONObject(0).getString("format_id"))
    }
    @Test fun snapshotKeepsExactlySelectedCaptionTrack() {
        val output=JSONObject(AVYtdlpPlan.forOutput(source,true to "en")!!)
        assertFalse(output.has("subtitles"))
        val tracks=output.getJSONObject("automatic_captions")
        assertEquals(1,tracks.length())
        assertEquals("https://example.org/auto",tracks.getJSONArray("en").getJSONObject(0).getString("url"))
        assertNull(AVYtdlpPlan.forOutput(source,false to "ar"))
    }
    @Test fun refusesProtectedOrAuthenticatedPlan() {
        val protected=JSONObject(source).put("has_drm",true).toString()
        assertNull(AVYtdlpPlan.forOutput(protected,null))
        val withAuth=JSONObject(source).put("http_headers",JSONObject().put("Authorization","test")).toString()
        assertNull(AVYtdlpPlan.forOutput(withAuth,null))
    }
}
