package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoThumbnailTest {
    private fun video(url:String,thumb:String?,session:String?=null)=AVMedia("Video",url,"Video",false,thumb,sessionId=session,referrer="https://example.org/post")
    @Test fun preservesSessionAndSelectsOnlyRequestedVideos(){
        val a=AVAnalysis("Test",listOf(video("https://example.org/1.mp4","https://example.org/1.jpg","session"),video("https://example.org/2.mp4","https://example.org/2.jpg")),"",emptyList())
        val t=GoThumbnail.forSelection(a,setOf(0)).single()
        assertEquals("Thumbnail",t.kind);assertFalse(t.extractor);assertEquals("session",t.sessionId);assertEquals("https://example.org/1.jpg",t.url)
    }
    @Test fun deduplicatesAndRejectsInvalidOrAlreadySelectedImages(){
        val a=AVAnalysis("Test",listOf(video("https://example.org/1.mp4","https://example.org/1.jpg"),video("https://example.org/2.mp4","https://example.org/1.jpg"),video("https://example.org/3.mp4","file:///secret"),AVMedia("Image","https://example.org/2.jpg","Image",false),video("https://example.org/4.mp4","https://example.org/2.jpg")),"",emptyList())
        assertEquals(2,GoThumbnail.forSelection(a,setOf(0,1,2,3,4)).size)
        assertTrue(GoThumbnail.forSelection(a,emptySet()).isEmpty())
    }
    @Test fun notificationPrimaryActionFollowsMime(){
        assertEquals("Play",GoCompletionNotice.primary("video/mp4"))
        assertEquals("View",GoCompletionNotice.primary("image/jpeg"))
        assertEquals("Listen",GoCompletionNotice.primary("audio/mpeg"))
        assertEquals("Open file",GoCompletionNotice.primary("application/pdf"))
    }
    @Test fun separatesRuntimeAndSourceErrors(){
        assertEquals("native-linker",AVFailure.diagnostic(IllegalStateException("CANNOT LINK EXECUTABLE library libpython not found")))
        assertEquals("youtube-js",AVFailure.diagnostic(IllegalStateException("No supported JavaScript runtime could be found")))
        assertEquals("access-required",AVFailure.diagnostic(IllegalStateException("Sign in to confirm you're not a bot")))
    }
}
