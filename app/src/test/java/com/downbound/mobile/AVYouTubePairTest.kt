package com.downbound.mobile

import org.json.JSONObject
import org.json.JSONArray
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVYouTubePairTest {
    private val source="https://www.youtube.com/watch?v=eRsGyueVLvQ"
    private fun track(mime:String,id:Int)=JSONObject().put("mimeType",mime)
        .put("url","https://r1.googlevideo.com/videoplayback?itag="+id)
        .put("approxDurationMs","12000").put("bitrate",100000)
    private fun video()=track("video/mp4; codecs=\"avc1.640028\"",137).put("height",720).put("width",1280)
    private fun audio()=track("audio/mp4; codecs=\"mp4a.40.2\"",140)
    private fun parse(vararg tracks:JSONObject,enabled:Boolean=true):AVAnalysis? {
        val n=JSONObject().put("playabilityStatus",JSONObject().put("status","OK"))
            .put("videoDetails",JSONObject().put("videoId","eRsGyueVLvQ").put("title","Open film").put("lengthSeconds","12"))
            .put("streamingData",JSONObject().put("adaptiveFormats",JSONArray(tracks.toList())))
        return AVYouTubeProvider.parse(Jsoup.parse("<script>var ytInitialPlayerResponse = "+n.toString()+";</script>"),source,enabled)
    }
    @Test fun choosesOneCombinedJobFromSeparateTracks(){
        val result=parse(video(),audio())!!
        val job=GoMediaSelection.jobs(result,setOf(0),"media",false,0,null,emptySet()).single()
        assertFalse(job.extractor)
        assertEquals(720,job.quality)
        assertEquals("https://r1.googlevideo.com/videoplayback?itag=140",job.audioUrl)
        assertEquals(12000L,job.durationMs)
    }
    @Test fun requiresBothTracksAndSupportedDevice(){
        assertNull(parse(video()))
        assertNull(parse(audio()))
        assertNull(parse(video(),audio(),enabled=false))
    }
    @Test fun rejectsRestrictedIncompleteOrMismatchedAudio(){
        assertNull(parse(video(),audio().put("signatureCipher","opaque")))
        assertNull(parse(video(),audio().put("hasDrm",true)))
        assertNull(parse(video(),audio().put("approxDurationMs",60000)))
        assertNull(parse(video(),audio().put("audioTrack",JSONObject().put("audioIsDefault",false))))
        assertNull(parse(video(),audio().apply{remove("url")}))
    }
    @Test fun checksAudioPrefix(){
        val bytes=byteArrayOf(0,0,0,24,102,116,121,112)
        assertTrue(AVCandidateSelection.matches("Audio","audio/mp4",bytes,8))
        assertFalse(AVCandidateSelection.matches("Audio","video/mp4",bytes,8))
        assertFalse(AVCandidateSelection.matches("Audio","audio/mp4",ByteArray(8),8))
    }
}
