package com.downbound.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkClassifierTest {
    @Test
    fun recognizesPrioritySocialPlatforms() {
        assertEquals("TikTok", classifyLink("https://www.tiktok.com/@creator/video/123")?.provider)
        assertEquals("Instagram", classifyLink("https://www.instagram.com/p/abc/")?.provider)
        assertEquals("YouTube", classifyLink("https://youtu.be/abc123")?.provider)
    }

    @Test
    fun recognizesAdditionalSupportedProviders() {
        assertEquals("Facebook", classifyLink("https://www.facebook.com/reel/123")?.provider)
        assertEquals("X", classifyLink("https://x.com/user/status/123")?.provider)
        assertEquals("Reddit", classifyLink("https://redd.it/abc123")?.provider)
        assertEquals("Pinterest", classifyLink("https://pin.it/abc123")?.provider)
        assertEquals("Threads", classifyLink("https://www.threads.net/@user/post/123")?.provider)
    }

    @Test
    fun treatsUnknownHttpsHostsAsDirectLinks() {
        val result = classifyLink("https://cdn.example.com/files/video.mp4")
        assertEquals("Direct link", result?.provider)
        assertFalse(result?.requiresExtractor ?: true)
    }

    @Test
    fun rejectsInsecureAndNonWebSchemes() {
        assertNull(classifyLink("http://example.com/file.zip"))
        assertNull(classifyLink("ftp://example.com/file.zip"))
        assertNull(classifyLink("javascript:alert(1)"))
    }

    @Test
    fun doesNotMatchLookalikeDomains() {
        val result = classifyLink("https://notinstagram.com/p/abc")
        assertEquals("Direct link", result?.provider)
        assertFalse(result?.requiresExtractor ?: true)
    }

    @Test
    fun rejectsMalformedOrHostlessUrls() {
        assertNull(classifyLink("not a url"))
        assertNull(classifyLink("https:///missing-host"))
    }

    @Test
    fun normalizesHostAndWhitespace() {
        val result = classifyLink("  https://WWW.TIKTOK.COM/@creator/video/123  ")
        assertEquals("tiktok.com", result?.host)
        assertTrue(result?.requiresExtractor ?: false)
    }
}
