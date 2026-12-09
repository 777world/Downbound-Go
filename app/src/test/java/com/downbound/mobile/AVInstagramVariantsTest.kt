package com.downbound.mobile

import com.downbound.mobile.core.media.MediaVariantPolicy
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVInstagramVariantsTest {
    private val url="https://www.instagram.com/reel/AbC/"
    private fun page(raw:String)=Jsoup.parse("<script type=\"application/json\">"+raw+"</script>")
    @Test fun ranksKnownVariantsAndPreservesDurationAndCreator(){
        val result=AVPostParser.parse(page("""{"shortcode":"AbC","media_type":2,"video_duration":8.747,"user":{"username":"example"},"video_versions":[{"width":320,"height":180,"url":"https://s.fbcdn.net/low.mp4"},{"width":1280,"height":720,"url":"https://s.fbcdn.net/high.mp4"}],"video_url":"https://s.fbcdn.net/other.mp4"}"""),url)!!
        assertEquals("https://s.fbcdn.net/high.mp4",result.items.single().url)
        assertEquals(listOf("https://s.fbcdn.net/low.mp4","https://s.fbcdn.net/other.mp4"),result.items.single().alternatives)
        assertEquals(8747L,result.items.single().durationMs)
        assertEquals("example",result.creator)
    }
    @Test(expected=AVSourceUnavailable::class) fun rejectsNestedPrivateAccount(){
        AVPostParser.parse(page("""{"shortcode":"AbC","owner":{"is_private":true},"video_url":"https://s.fbcdn.net/video.mp4"}"""),url)
    }
    @Test fun boundsInvalidHints(){
        assertEquals(0L,MediaVariantPolicy.area(Int.MAX_VALUE,100))
        assertEquals(921600L,MediaVariantPolicy.area(1280,720))
        assertEquals(0L,MediaVariantPolicy.durationMs(Double.NaN))
        assertEquals(0L,MediaVariantPolicy.durationMs(-1.0))
        assertEquals(0L,MediaVariantPolicy.durationMs(90000.0))
    }
    @Test fun respectsCancellation(){
        Thread.currentThread().interrupt()
        try{
            AVPostParser.parse(page("""{"shortcode":"AbC","video_url":"https://s.fbcdn.net/video.mp4"}"""),url)
            fail("Expected cancellation")
        }catch(e:InterruptedException){assertFalse(AVEnginePolicy.mayFallback(e))}
        finally{Thread.interrupted()}
    }
    @Test fun metadataLimitIsTerminal(){
        assertFalse(AVEnginePolicy.mayFallback(AVMetadataLimit()))
    }
}
