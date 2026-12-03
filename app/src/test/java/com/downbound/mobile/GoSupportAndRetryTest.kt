package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoSupportAndRetryTest {
    @Test fun supportCadence() {
        val d=GoSupportPolicy.DAY
        assertTrue(GoSupportPolicy.due(true,0,d,0,0,false))
        assertFalse(GoSupportPolicy.due(false,0,d,0,0,false))
        assertFalse(GoSupportPolicy.due(true,d,2*d,9,20,false))
        assertFalse(GoSupportPolicy.due(true,d,3*d,2,20,false))
        assertFalse(GoSupportPolicy.due(true,d,3*d,9,4,false))
        assertTrue(GoSupportPolicy.due(true,d,3*d,3,5,false))
        assertFalse(GoSupportPolicy.due(true,d,3*d,3,5,true))
        assertTrue(GoSupportPolicy.due(true,d,8*d,3,5,true))
    }
    @Test fun retryDirection() {
        assertEquals(EngineMode.YTDLP,GoRetryPolicy.alternate(GoRetryPolicy.mode("NATIVE")))
        assertEquals(EngineMode.NATIVE,GoRetryPolicy.alternate(GoRetryPolicy.mode("YTDLP")))
        assertEquals(EngineMode.YTDLP,GoRetryPolicy.mode("AUTO","yt-dlp"))
        assertEquals(EngineMode.AUTO,GoRetryPolicy.mode("AUTO"))
        assertEquals("Automatic",GoRetryPolicy.label(EngineMode.AUTO))
        assertFalse(GoRetryPolicy.canAlternate("No downloadable media was found.","YouTube"))
        assertTrue(GoRetryPolicy.canAlternate("No downloadable media was found.","Instagram"))
        assertTrue(GoRetryPolicy.canRetry(true,false,0))
        assertFalse(GoRetryPolicy.canRetry(true,false,1))
        assertTrue(GoRetryPolicy.canRetry(false,true,0))
        assertFalse(GoRetryPolicy.canAlternate("The platform is limiting requests. Try later."))
    }
    @Test fun notificationTitleFallback() {
        assertEquals("video.mp4",GoNoticeText.title("-", "video.mp4","Instagram"))
        assertEquals("Instagram",GoNoticeText.title(" ","-","Instagram"))
        assertEquals("Actual title",GoNoticeText.title("Actual   title","video.mp4","X"))
    }
}
