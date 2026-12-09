package com.downbound.mobile.core.media

import org.junit.Assert.*
import org.junit.Test

class MediaRouteProfileTest {
    @Test fun distinguishesPublicLinkShapesWithoutRetainingIdentifiers() {
        val p=MediaRouteProfile
        assertEquals("facebook.group",p.bucket("Facebook","www.facebook.com","/groups/123/posts/456"))
        assertEquals("facebook.group",p.bucket("Facebook","m.facebook.com","/groups/999/posts/000"))
        assertEquals("facebook.share",p.bucket("Facebook","fb.watch","/secret-token"))
        assertEquals("facebook.reel",p.bucket("Facebook","facebook.com","/reel/123"))
        assertEquals("instagram.reel",p.bucket("Instagram","instagram.com","/reel/abc"))
        assertEquals("tiktok.share",p.bucket("TikTok","vm.tiktok.com","/abc"))
        assertEquals("x.post",p.bucket("X","x.com","/person/status/123"))
        assertEquals("youtube.short",p.bucket("YouTube","youtube.com","/shorts/abcdef"))
        assertEquals("other",p.bucket("Other","unknown.test","/private"))
    }
}
