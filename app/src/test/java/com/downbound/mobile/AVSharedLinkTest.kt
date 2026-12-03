package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class AVSharedLinkTest {
    @Test fun selectsPostOverUnrelatedCaptionLink() {
        val post="https://x.com/example/status/123?s=20"
        assertEquals(post,AVSharedLink.select(listOf("See https://example.org and ($post).")))
    }
    @Test fun recognizesFacebookShareAndShortLinks() {
        val post="https://www.facebook.com/share/r/abc/"
        assertEquals(post,AVSharedLink.select(listOf("https://example.org",post)))
        assertEquals("https://fb.watch/abc/",AVSharedLink.select(listOf("Video https://fb.watch/abc/")))
    }
    @Test fun rejectsCredentialsAndNonHttps() {
        assertNull(AVSharedLink.select(listOf("http://x.com/a/status/1 https://x.com@evil.example/a")))
    }
    @Test fun keepsDirectLinks() {
        assertEquals("https://example.org/a.mp4",AVSharedLink.select(listOf("https://example.org/a.mp4")))
    }
    @Test fun missingEmbedFallsThrough() {
        assertNull(AVOptionalPublicView.read<String> { throw AVPublicHttpException(404) })
        assertEquals("ok",AVOptionalPublicView.read { "ok" })
    }
    @Test(expected=AVSourceUnavailable::class) fun accessRefusalDoesNotFallThrough() {
        AVOptionalPublicView.read<String> { throw AVSourceUnavailable() }
    }
    @Test(expected=AVPublicHttpException::class) fun rateLimitDoesNotFallThrough() {
        AVOptionalPublicView.read<String> { throw AVPublicHttpException(429) }
    }
}