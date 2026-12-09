package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class AVNativeProbeTest {
    @Test fun temporaryFailureUsesEquivalentCandidate() {
        val seen=mutableListOf<String>()
        assertEquals("b",AVCandidateSelection.choose(listOf("a","b")) {
            seen.add(it)
            if(it=="a")throw java.net.SocketTimeoutException()
            AVCandidateSelection.Outcome.VALID
        })
        assertEquals(listOf("a","b"),seen)
    }
    @Test fun preservesTransportFailureAfterExhaustion() {
        try {
            AVCandidateSelection.choose(listOf("a","b")) {
                if(it=="a")throw AVPublicHttpException(503)
                AVCandidateSelection.Outcome.BROKEN
            }
            fail("Expected transport error")
        } catch(e:AVPublicHttpException){assertEquals(503,e.status)}
    }
    @Test fun terminalDenialNeverTriesAlternate() {
        for(status in listOf(401,403,404,410,429,451)){
            var attempts=0
            try {
                AVCandidateSelection.choose(listOf("a","b")){
                    attempts++;throw AVPublicHttpException(status)
                }
                fail("Expected denial")
            } catch(e:AVPublicHttpException){assertEquals(status,e.status)}
            assertEquals(1,attempts)
        }
    }
    @Test fun verifiesRangeFraming() {
        assertEquals(32,AVProbeResponse.expectedBytes(206,"bytes 0-31/1000","identity",32))
        assertEquals(16,AVProbeResponse.expectedBytes(206,"bytes 0-15/16",null,16))
        assertNull(AVProbeResponse.expectedBytes(206,"bytes 32-63/1000",null,32))
        assertNull(AVProbeResponse.expectedBytes(206,null,null,32))
        assertNull(AVProbeResponse.expectedBytes(206,"bytes 0-31/1000",null,31))
        assertNull(AVProbeResponse.expectedBytes(206,"bytes 0-32/1000",null,33))
        assertNull(AVProbeResponse.expectedBytes(200,null,"gzip",100))
        assertEquals(32,AVProbeResponse.expectedBytes(200,null,null,100))
    }
    @Test fun enforcesExactPostIdentityIncludingWatchQuery() {
        assertFalse(AVPostIdentity.samePage("https://www.facebook.com/watch/?v=123","https://www.facebook.com/watch/?v=999"))
        assertTrue(AVPostIdentity.samePage("https://www.facebook.com/watch/?v=123","https://www.facebook.com/reel/123/"))
        assertFalse(AVPostIdentity.samePage("https://x.com/a/status/123","https://x.com/a/status/999"))
        assertFalse(AVPostIdentity.samePage("https://www.facebook.com/groups/1/posts/2","https://www.facebook.com/groups/1/posts/3"))
        assertTrue(AVPostIdentity.samePage("https://www.facebook.com/groups/1/posts/2","https://www.facebook.com/groups/1/posts/2"))
        try {
            AVPostIdentity.requireConsistent("https://www.tiktok.com/@a/video/123","https://www.tiktok.com/@a/video/999")
            fail("Expected identity rejection")
        } catch(e:AVSourceUnavailable){assertFalse(AVEnginePolicy.mayFallback(e))}
    }
    @Test fun prioritizesSocialPostOverCaptionUrl() {
        val t="https://www.tiktok.com/@a/video/123"
        assertEquals(t,AVSharedLink.select(listOf("See https://example.org and "+t)))
    }
}
