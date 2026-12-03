package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoMediaSelectionTest {
    private val track=GoSubtitle("en","English",false)
    private val video=AVMedia("Video","https://example.org/post","Video",true,"https://example.org/thumb.jpg",durationMs=1000)
    private val image=AVMedia("Image","https://example.org/other.jpg","Image",false)
    private val f=GoMediaFormat("22",1280,720,"mp4","avc1","aac",500,30.0,1000,false,false)
    private val result=AVAnalysis("Post",listOf(video,image),"",emptyList(),subtitles=listOf(track),formats=listOf(f))
    @Test fun thumbnailOnlyNeverQueuesSubtitles(){
        assertEquals(listOf("Thumbnail"),GoMediaSelection.jobs(result,setOf(0),"thumb",false,0,null,setOf(track)).map{it.kind})
        assertTrue(GoMediaSelection.jobs(result,emptySet(),"media",false,0,null,setOf(track)).isEmpty())
    }
    @Test fun exactChoiceMatchesQueuedSelectorAndQuality(){
        val job=GoMediaSelection.jobs(result,setOf(0),"media",false,0,f,emptySet()).single()
        assertEquals("fmt:m:22",job.format)
        assertEquals(720,job.quality)
        assertNull(job.resolvedUrl)
    }
    @Test fun audioConversionDoesNotSilentlyDiscardImages(){
        val jobs=GoMediaSelection.jobs(result,setOf(0,1),"media",true,720,f,emptySet())
        assertEquals(2,jobs.size);assertTrue(jobs[0].audioOnly);assertFalse(jobs[1].audioOnly)
        assertEquals(0,jobs[0].quality);assertNull(jobs[0].format)
    }
    @Test fun resolutionPreferenceOnlyAppliesWhenAvailable(){
        assertEquals(720,GoMediaSelection.preferredHeight(720,listOf(1080,720)))
        assertEquals(0,GoMediaSelection.preferredHeight(2160,listOf(720)))
    }
}
