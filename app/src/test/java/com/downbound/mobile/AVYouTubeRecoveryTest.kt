package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class AVYouTubeRecoveryTest {
    private val source="https://youtu.be/eRsGyueVLvQ"
    private val canonical="https://www.youtube.com/watch?v=eRsGyueVLvQ"
    private val media=AVMedia("Open film","https://r1.googlevideo.com/videoplayback?itag=137","Video",false,
        format="mp4",quality=720,durationMs=12000,sessionId="session",
        audioUrl="https://r1.googlevideo.com/videoplayback?itag=140")
    @Test fun exactCanonicalIdentity(){
        assertEquals("youtube:eRsGyueVLvQ",AVSessionRecovery.identity(source,canonical))
        assertNull(AVSessionRecovery.identity(source,"https://www.youtube.com/watch?v=abcdefghijk"))
        assertNull(AVSessionRecovery.identity(source,"https://example.org"))
    }
    private fun compatible(item:AVMedia=media,quality:Int=720,pair:Boolean=true,audioOnly:Boolean=false)=
        AVSessionRecovery.youtubeCompatible(quality,12000,"mp4",pair,audioOnly,item)
    @Test fun preservesPairAndExactQuality(){
        assertTrue(compatible())
        assertFalse(compatible(media.copy(quality=360)))
        assertFalse(compatible(media.copy(audioUrl=null)))
        assertFalse(compatible(media.copy(sessionId=null)))
        assertFalse(compatible(media.copy(durationMs=60000)))
        assertFalse(compatible(media.copy(durationMs=0)))
        assertFalse(compatible(media.copy(extractor=true)))
        assertTrue(compatible(media.copy(quality=360),quality=0,audioOnly=true))
    }
    @Test fun rejectsUnsafeOrChallengeBearingRefresh(){
        assertFalse(compatible(media.copy(audioUrl="https://example.org/videoplayback?itag=140")))
        assertFalse(compatible(media.copy(audioUrl=media.url)))
        assertFalse(compatible(media.copy(audioUrl="https://r1.googlevideo.com/videoplayback?n=opaque")))
        assertFalse(AVYouTubeProvider.validStreamUrl("https://r1.googlevideo.com/videoplayback?itag=137&itag=140"))
    }
}
