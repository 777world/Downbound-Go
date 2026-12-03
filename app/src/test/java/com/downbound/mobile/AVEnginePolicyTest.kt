package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class AVEnginePolicyTest {
    @Test fun defaultUsesNativeForSocialAndHybridForYouTube() {
        assertEquals(EngineMode.NATIVE,AVEnginePolicy.defaultMode)
        assertEquals(EngineMode.NATIVE,AVEnginePolicy.effective(AVEnginePolicy.defaultMode,"Instagram"))
        assertEquals(EngineMode.AUTO,AVEnginePolicy.effective(AVEnginePolicy.defaultMode,"YouTube"))
    }
    @Test fun automaticSocialFallsBackButExplicitChoiceRemainsStrict() {
        for(provider in listOf("Facebook","Instagram","TikTok","X")) {
            assertEquals(EngineMode.AUTO,AVEnginePolicy.effective(EngineMode.AUTO,provider))
            assertEquals(EngineMode.NATIVE,AVEnginePolicy.effective(EngineMode.NATIVE,provider))
            assertNull(AVEnginePolicy.alternate(EngineMode.AUTO,provider,"AV Engine","No downloadable media was found by this engine."))
            assertEquals(EngineMode.YTDLP,AVEnginePolicy.alternate(EngineMode.NATIVE,provider,"AV Engine","No downloadable media was found by this engine."))
        }
    }
    @Test fun fallbackStopsAtActualAccessDenialsAndCancellation() {
        assertTrue(AVEnginePolicy.mayFallback(IllegalStateException("No explicit media")))
        assertTrue(AVEnginePolicy.mayFallback(java.net.SocketTimeoutException()))
        assertFalse(AVEnginePolicy.mayFallback(AVSourceUnavailable()))
        assertFalse(AVEnginePolicy.mayFallback(InterruptedException()))
        assertFalse(AVEnginePolicy.mayFallback(java.util.concurrent.CancellationException()))
        for(status in listOf(401,403,404,410,429,451)) {
            assertFalse(AVEnginePolicy.mayFallback(AVPublicHttpException(status)))
            assertFalse(AVEnginePolicy.mayFallback(java.util.concurrent.ExecutionException(AVPublicHttpException(status))))
        }
        assertFalse(AVEnginePolicy.mayFallback(AVUnsafeUrl()))
        assertTrue(AVEnginePolicy.mayFallback(java.util.concurrent.ExecutionException(java.net.SocketTimeoutException())))
    }
    @Test fun explicitEngineChoiceIsPreserved() {
        assertEquals(EngineMode.YTDLP,AVEnginePolicy.effective(EngineMode.YTDLP,"Facebook"))
        assertEquals(EngineMode.AUTO,AVEnginePolicy.effective(EngineMode.NATIVE,"YouTube"))
        assertNull(AVEnginePolicy.alternate(EngineMode.AUTO,"YouTube","yt-dlp","No downloadable media was found."))
        assertNull(AVEnginePolicy.alternate(EngineMode.YTDLP,"YouTube","yt-dlp","No downloadable media was found."))
    }
    @Test fun otherProvidersKeepCompatibility() {
        for(provider in listOf("YouTube","Reddit","Direct link")) assertEquals(EngineMode.AUTO,AVEnginePolicy.effective(EngineMode.AUTO,provider))
    }
}