package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test

class AVFailureTest {
    @Test fun missingVideoIsNotProofOfLoginRequirement() {
        assertEquals("The public page did not expose downloadable media.", AVFailure.message(Exception("No video found. Check if this post is accessible without being logged-in.")))
    }
    @Test fun distinguishesNetworkAndAccessErrors() {
        assertEquals("The source server returned an error.",AVFailure.message(Exception("HTTP Error 500: Domain Not Found")))
        assertEquals("The source could not be found.",AVFailure.message(Exception("Public page HTTP 404")))
        assertEquals("This source requires access that Downbound does not have.",AVFailure.message(AVSourceUnavailable()))
        assertEquals("The platform is limiting requests. Try later.",AVFailure.message(Exception("HTTP 429")))
    }
    @Test fun statusCodesRequireContextAndPreserveRefusals() {
        assertNull(AVFailure.httpStatus(Exception("https://example.org/clip403?token=429")))
        assertEquals("The published media did not pass validation.",AVFailure.message(Exception("The published media could not be accessed for direct transfer.")))
        assertEquals(403,AVFailure.httpStatus(Exception("HTTP Error 403: Forbidden")))
        assertEquals(429,AVFailure.httpStatus(java.util.concurrent.ExecutionException(AVPublicHttpException(429))))
        assertFalse(AVEnginePolicy.mayFallback(Exception("HTTP Error 403: Forbidden")))
        assertFalse(AVEnginePolicy.mayFallback(Exception("HTTP Error 429: Too Many Requests")))
        assertTrue(AVEnginePolicy.mayFallback(Exception("https://example.org/clip403")))
        assertNull(AVFailure.alternate(EngineMode.NATIVE,"AV Engine","The source refused the media request."))
    }
    @Test fun actualHttpStatusTakesPrecedenceOverTimeoutText() {
        assertEquals("The source refused the media request.",AVFailure.message(Exception("Previous timeout",AVPublicHttpException(403))))
        assertFalse(AVEnginePolicy.mayFallback(AVPublicHttpException(404)))
        assertFalse(AVEnginePolicy.mayFallback(AVPublicHttpException(410)))
        assertEquals("The source did not respond in time.",AVFailure.message(java.net.SocketTimeoutException()))
    }
    @Test fun noRetryOfSameEngineAfterAutomatic() {
        assertNull(AVFailure.alternate(EngineMode.AUTO,"yt-dlp","The public page did not expose downloadable media."))
        assertEquals(EngineMode.NATIVE,AVFailure.alternate(EngineMode.YTDLP,"yt-dlp","The public page did not expose downloadable media."))
        assertEquals(EngineMode.YTDLP,AVFailure.alternate(EngineMode.NATIVE,"AV Engine","The public page did not expose downloadable media."))
    }
    @Test fun doesNotOfferRetryForRestrictions() {
        assertNull(AVFailure.alternate(EngineMode.NATIVE,"AV Engine","This source requires access that Downbound does not have."))
    }
    @Test fun neverIncludesSensitiveUrl() {
        assertFalse(AVFailure.message(Exception("https://example.org/?secret=123")).contains("secret"))
    }
    @Test fun explicitNativeModeDoesNotSilentlyChangeEngines() {
        assertEquals("This platform requires yt-dlp.",AVFailure.message(Exception("YouTube requires yt-dlp.")))
        assertEquals(EngineMode.YTDLP,AVFailure.alternate(EngineMode.NATIVE,"AV Engine","This platform requires yt-dlp."))
    }
    @Test fun explicitProviderAuthenticationStopsFallbackWithoutExposingRawError() {
        for(msg in listOf("Account authentication is required. Use cookies", "The web client only works when logged-in.", "Authentication required")) {
            val e=Exception(msg)
            assertEquals("This source requires access that Downbound does not have.",AVFailure.message(e))
            assertFalse(AVEnginePolicy.mayFallback(e))
        }
        assertTrue(AVEnginePolicy.mayFallback(Exception("No video found. Check if this post is accessible without being logged-in.")))
        assertTrue(AVEnginePolicy.mayFallback(Exception("https://example.org/?q=authentication%20required")))
    }
    @Test fun recognizesConnectionFailure() {
        assertEquals("Could not connect to the source server.", AVFailure.message(java.net.ConnectException()))
    }
}
