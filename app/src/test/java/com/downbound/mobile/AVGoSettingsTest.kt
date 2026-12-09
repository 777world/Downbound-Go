package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class AVGoSettingsTest {
    @Test fun clipboardOnlyAcceptsSecureUrl() {
        assertEquals("https://example.org/video",AVGoSettings.clipboardUrl(" https://example.org/video "))
        assertNull(AVGoSettings.clipboardUrl("password 1234"))
        assertNull(AVGoSettings.clipboardUrl("http://example.org"))
        assertNull(AVGoSettings.clipboardUrl("https://example.org@evil.test"))
        assertNull(AVGoSettings.clipboardUrl("https://example.org/ some text"))
    }
    @Test fun updateOnlyAcceptsNewerStableVersion() {
        assertTrue(AVYtdlpUpdates.newer("2026.12.01","2026.11.23"))
        assertFalse(AVYtdlpUpdates.newer("2026.11.23","2026.11.23"))
        assertFalse(AVYtdlpUpdates.newer("2026.10.01","2026.11.23"))
        assertFalse(AVYtdlpUpdates.newer("2026.12.01.123456","2026.11.23"))
        assertTrue(AVYtdlpUpdates.shouldInstall("2026.12.07.232651",AVYtdlpUpdates.BUNDLED,true))
        assertFalse(AVYtdlpUpdates.shouldInstall("2026.12.02.233149","2026.11.23",false))
        assertFalse(AVYtdlpUpdates.shouldInstall("2026.11.22.123456","2026.11.23",true))
        assertTrue(AVYtdlpUpdates.shouldInstall(AVYtdlpUpdates.BUNDLED,"2026.12.07.232651",false))
        assertFalse(AVYtdlpUpdates.shouldInstall("2026.11.22","2026.12.02.233149",false))
        assertFalse(AVYtdlpUpdates.shouldInstall("2026.12.02.233149","2026.12.02.233149",true))
    }
}