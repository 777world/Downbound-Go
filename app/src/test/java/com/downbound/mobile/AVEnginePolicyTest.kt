package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class AVEnginePolicyTest {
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
        assertEquals(EngineMode.NATIVE,AVEnginePolicy.effective(EngineMode.NATIVE,"YouTube"))
    }
    @Test fun otherProvidersKeepCompatibility() {
        for(provider in listOf("YouTube","Reddit","Direct link")) assertEquals(EngineMode.AUTO,AVEnginePolicy.effective(EngineMode.AUTO,provider))
    }
}