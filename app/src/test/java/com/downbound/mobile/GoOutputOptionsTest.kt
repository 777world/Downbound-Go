package com.downbound.mobile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class GoOutputOptionsTest {
    @Test fun missingPlaylistEntriesDoNotShiftIndices() {
        val node=JSONObject("""{"entries":[null,{"id":"b"},null,{"id":"d"}]}""")
        assertEquals(listOf(1,3),GoOutputOptions.indexedEntries(node).map{it.first})
        assertEquals(listOf("b","d"),GoOutputOptions.indexedEntries(node).map{it.second.getString("id")})
    }
    @Test fun qualityChoicesComeFromRealVideoFormats() {
        val node=JSONObject("""{"formats":[{"height":2160,"vcodec":"vp9"},{"height":1080,"vcodec":"avc1"},{"height":1080,"vcodec":"av01"},{"height":720,"vcodec":"none"},{"height":4320,"vcodec":"vp9","has_drm":true}]}""")
        assertEquals(listOf(2160,1080),GoOutputOptions.heights(node))
        assertEquals("bv*[height=2160]+ba/b[height=2160]",GoOutputOptions.selector(2160))
    }
    @Test fun subtitleLanguagesAreValidatedAndDistinguished() {
        val node=JSONObject("""{"subtitles":{"en":[{"ext":"vtt","url":"https://example.org/en","name":"English"}],"invalid.*":[{"ext":"vtt","url":"https://example.org/a"}],"live_chat":[{"ext":"vtt","url":"https://example.org/b"}]},"automatic_captions":{"ar":[{"ext":"vtt","url":"https://example.org/ar","name":"Arabic"}],"en":[{"ext":"vtt","url":"https://example.org/auto","name":"English"}]}}""")
        val tracks=GoOutputOptions.subtitles(node)
        assertEquals(3,tracks.size)
        assertEquals("sub:manual:en",GoOutputOptions.subtitleFormat(tracks.first()))
        assertEquals(true to "ar",GoOutputOptions.parseSubtitle("sub:auto:ar"))
        assertNull(GoOutputOptions.parseSubtitle("sub:auto:.*"))
        assertNull(GoOutputOptions.parseSubtitle("sub:auto:en,all"))
    }
}
