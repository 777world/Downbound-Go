package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test

class AVHlsTest {
    private val base="https://example.org/hls/index.m3u8"
    @Test fun resolvesOrderedSegments() {
        val p=AVHls.parse("#EXTM3U\n#EXTINF:2.0,\na.ts\n#EXTINF:2.0,\n../b.ts\n#EXT-X-ENDLIST",base)
        assertEquals(listOf("https://example.org/hls/a.ts","https://example.org/b.ts"),p.segments)
        assertEquals(4000L,p.durationMs)
    }
    @Test fun acceptsExtensionlessSegmentButChecksTransportBytes() {
        val p=AVHls.parse("#EXTM3U\n#EXTINF:2,\nsegment?id=1\n#EXT-X-ENDLIST",base)
        assertEquals(listOf("https://example.org/hls/segment?id=1"),p.segments)
        val bytes=ByteArray(376)
        bytes[0]=0x47;bytes[188]=0x47
        assertTrue(AVHls.transportPrefix(bytes,376))
        assertFalse(AVHls.transportPrefix(bytes,187))
        bytes[188]=0
        assertFalse(AVHls.transportPrefix(bytes,376))
        assertFalse(AVHls.transportPrefix("<html>bad stream</html>".toByteArray(),23))
    }
    @Test fun directSessionRefreshIsNarrowlyScoped() {
        assertTrue(AVHls.canRefreshDirect(base,base,"hls-ts",""))
        assertFalse(AVHls.canRefreshDirect(base,base+"?token=other","hls-ts",""))
        assertFalse(AVHls.canRefreshDirect(base,base,"hls-ts","https://example.org/"))
        assertFalse(AVHls.canRefreshDirect(base,base,"mp4",""))
        assertFalse(AVHls.canRefreshDirect("https://example.org/a.mp4","https://example.org/a.mp4","hls-ts",""))
    }
    @Test fun endListCanAppearBeforeTrailingTags() {
        val p=AVHls.parse("#EXTM3U\n#EXTINF:2,\na.ts\n#EXT-X-ENDLIST\n# harmless comment",base)
        assertEquals(1,p.segments.size)
    }
    @Test fun rejectsDuplicateEndListAndMasterEndList() {
        assertTrue(runCatching{AVHls.parse("#EXTM3U\n#EXTINF:2,\na.ts\n#EXT-X-ENDLIST\n#EXT-X-ENDLIST",base)}.isFailure)
        assertTrue(runCatching{AVHls.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nchild.m3u8\n#EXT-X-ENDLIST",base)}.isFailure)
    }
    @Test fun mediaRedirectPreservesOrigin() {
        assertEquals("https://example.org/hls/new.m3u8",AVMediaRedirect.next(base,"new.m3u8"))
        assertEquals("https://example.org/video.ts",AVMediaRedirect.next(base,"/video.ts"))
        for(target in listOf("http://example.org/","https://other.example/a","https://example.org:8443/a","https://user@example.org/a","https://example.org/a#b")){
            try{AVMediaRedirect.next(base,target);fail("Expected unsafe redirect")}catch(e:AVUnsafeUrl){}
        }
    }
    @Test fun tracksFractionalSegmentDuration() {
        val p=AVHls.parse("#EXTM3U\n#EXTINF:2.25,\na.ts\n#EXTINF:1.125,\nb.ts\n#EXT-X-ENDLIST",base)
        assertEquals(3375L,p.durationMs)
    }
    @Test fun parsesMasterQuality() {
        val p=AVHls.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\nhigh.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=500000\nlow.m3u8",base)
        assertEquals(2000000L,p.variants.maxOf{it.bandwidth})
    }
    @Test(expected=AVSourceUnavailable::class) fun rejectsEncryption() {
        AVHls.parse("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n#EXTINF:2,\na.ts\n#EXT-X-ENDLIST",base)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsLivePlaylist() {
        AVHls.parse("#EXTM3U\n#EXTINF:2,\na.ts",base)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsCrossOriginSegments() {
        AVHls.parse("#EXTM3U\n#EXTINF:2,\nhttps://untrusted.example/a.ts\n#EXT-X-ENDLIST",base)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsMissingSegment() {
        AVHls.parse("#EXTM3U\n#EXTINF:2,\n#EXT-X-ENDLIST",base)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsFragmentedMp4() {
        AVHls.parse("#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:2,\na.m4s\n#EXT-X-ENDLIST",base)
    }
}
