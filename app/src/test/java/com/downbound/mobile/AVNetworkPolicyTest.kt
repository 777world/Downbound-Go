package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
class AVNetworkPolicyTest {
    @Test fun validatesOnlyNormalHttpsAuthority() {
        assertTrue(AVNetworkPolicy.valid("https://example.org/file.mp4"))
        assertTrue(AVNetworkPolicy.valid("https://example.org:443/video"))
        for(url in listOf("http://example.org","https://user@example.org/","https://example.org:8443/","https://example.org/a b"))
            assertFalse(AVNetworkPolicy.valid(url))
    }
    @Test fun privateAndSharedAddressesAreNotPublic() {
        for(ip in listOf("127.0.0.1","10.1.2.3","192.168.1.2","169.254.1.2","100.64.0.1","198.18.0.1","::1","fc00::1","fe80::1"))
            assertFalse(ip,AVNetworkPolicy.publicAddress(InetAddress.getByName(ip)))
        assertTrue(AVNetworkPolicy.publicAddress(InetAddress.getByName("8.8.8.8")))
        assertTrue(AVNetworkPolicy.publicAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }
    @Test fun recoveryIdentityIsExactAndBoundToProvider() {
        val alias="https://www.facebook.com/share/r/abc/"
        assertEquals("facebook:123",AVSessionRecovery.identity(alias,"https://www.facebook.com/reel/123/"))
        assertNull(AVSessionRecovery.identity(alias,"https://evil.example/reel/123/"))
        assertNull(AVSessionRecovery.identity(alias,"https://www.facebook.com/share/r/other/"))
        assertEquals("facebook:123",AVSessionRecovery.identity("https://www.facebook.com/reel/123/",""))
        assertNull(AVSessionRecovery.identity("https://www.facebook.com/reel/123/","https://www.facebook.com/reel/999/"))
    }

    @Test fun dnsAnswersAreValidatedOnceAndPinnedForTransport() {
        val publicIp = InetAddress.getByName("8.8.8.8")
        val reboundIp = InetAddress.getByName("127.0.0.1")
        var lookups = 0
        val approved = AVNetworkPolicy.resolvePublic("media.example") {
            lookups++
            if (lookups == 1) arrayOf(publicIp) else arrayOf(reboundIp)
        }
        val dns = AVNetworkPolicy.pinnedDns("media.example", approved)
        assertEquals(listOf(publicIp), dns.lookup("media.example"))
        assertEquals(1, lookups)
    }

    @Test fun pinnedDnsRejectsUnexpectedHostsAndPrivateAnswers() {
        val publicIp = InetAddress.getByName("8.8.8.8")
        val dns = AVNetworkPolicy.pinnedDns("media.example", listOf(publicIp))
        try {
            dns.lookup("internal.example")
            fail("Expected unpinned host rejection")
        } catch (_: java.net.UnknownHostException) {
        }
        try {
            AVNetworkPolicy.resolvePublic("media.example") {
                arrayOf(publicIp, InetAddress.getByName("192.168.1.1"))
            }
            fail("Expected mixed public/private DNS rejection")
        } catch (_: AVUnsafeUrl) {
        }
    }

    @Test fun documentationAndReservedAddressesAreNotPublic() {
        for (ip in listOf("192.0.2.1", "198.51.100.1", "203.0.113.1", "240.0.0.1", "2001:db8::1", "2002::1", "3fff::1")) {
            assertFalse(ip, AVNetworkPolicy.publicAddress(InetAddress.getByName(ip)))
        }
        assertTrue(AVNetworkPolicy.publicAddress(InetAddress.getByName("2001:4860:4860::8888")))
    }
}