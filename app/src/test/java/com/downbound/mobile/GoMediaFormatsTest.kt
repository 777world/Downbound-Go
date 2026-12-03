package com.downbound.mobile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class GoMediaFormatsTest {
    @Test fun sourceFormatsAreRealAndDeduplicated(){
        val node=JSONObject("""{"formats":[
        {"format_id":"a","url":"https://example.org/a","ext":"m4a","vcodec":"none","acodec":"aac"},
        {"format_id":"v1","url":"https://example.org/v","ext":"mp4","width":1080,"height":1920,"vcodec":"av01","acodec":"none","filesize_approx":123456,"tbr":805},
        {"format_id":"v2","url":"https://example.org/v2","ext":"mp4","width":1080,"height":1920,"vcodec":"av01","acodec":"none","filesize_approx":123456,"tbr":805},
        {"format_id":"m","url":"https://example.org/m","ext":"mp4","width":1280,"height":720,"vcodec":"avc1","acodec":"aac"},
        {"format_id":"bad","url":"https://example.org/b","ext":"mp4","height":4320,"vcodec":"vp9","acodec":"none","has_drm":true}]}""")
        val rows=GoMediaFormats.parse(node)
        assertEquals(listOf("v2","m"),rows.map{it.id})
        assertEquals("1080 × 1920",rows.first().dimensions)
        assertTrue(rows.first().separateAudio);assertTrue(rows.first().estimated)
        assertEquals(123456L,rows.first().bytes)
        assertEquals(0L,rows.last().bytes)
        assertEquals("bv[format_id='v2']+ba",GoMediaFormats.selector(rows.first().key))
        assertEquals("b[format_id='m']",GoMediaFormats.selector(rows.last().key))
    }
    @Test fun numericIdsRemainStringsInYtdlpFilters(){
        assertEquals("bv[format_id='232']+ba",GoMediaFormats.selector("fmt:v:232"))
        assertEquals("b[format_id='18']",GoMediaFormats.selector("fmt:m:18"))
        assertNull(GoMediaFormats.selector("fmt:v:232'"))
    }
    @Test fun blocksExpressionInjectionAndMissingAudio(){
        assertNull(GoMediaFormats.selector("fmt:v:1+best"))
        assertNull(GoMediaFormats.selector("fmt:m:all[height=1]"))
        assertNull(GoMediaFormats.selector("fmt:m:"))
        val node=JSONObject("""{"formats":[{"format_id":"v","url":"https://example.org/v","ext":"mp4","height":720,"vcodec":"avc1","acodec":"none"}]}""")
        assertTrue(GoMediaFormats.parse(node).isEmpty())
    }
    @Test fun codecLabelsDoNotGuessUnknownFamilies(){
        assertEquals("AV1",GoMediaFormats.codecLabel("av01.0.08M.08"))
        assertEquals("H.264",GoMediaFormats.codecLabel("avc1.640028"))
        assertEquals("AAC",GoMediaFormats.codecLabel("mp4a.40.2"))
        assertEquals("mp4a.69",GoMediaFormats.codecLabel("mp4a.69"))
        assertEquals("custom",GoMediaFormats.codecLabel("custom"))
    }
    @Test fun durationsDoNotInventMissingValues(){
        assertEquals("",GoMediaFormats.duration(0))
        assertEquals("0:11",GoMediaFormats.duration(11791))
        assertEquals("1:01:01",GoMediaFormats.duration(3661000))
    }
}
