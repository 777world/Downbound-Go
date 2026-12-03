package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoTorrentPreferencesTest {
    @Test fun strictWifiIsNotTheSameAsUnmetered() {
        assertFalse(GoTorrentPreferences.networkAllowed(true,false,true,true,false))
        assertTrue(GoTorrentPreferences.networkAllowed(true,true,false,true,false))
        assertFalse(GoTorrentPreferences.networkAllowed(true,true,false,true,true))
        assertFalse(GoTorrentPreferences.networkAllowed(false,true,true,false,false))
    }
    @Test fun limitsAndPortsAreBounded() {
        assertEquals(102400,GoTorrentPreferences.normalizeRate(Int.MAX_VALUE))
        assertEquals(0,GoTorrentPreferences.normalizePort(80))
        assertEquals(0,GoTorrentPreferences.normalizePort(65536))
        assertEquals("0.0.0.0:51413,[::]:51413",GoTorrentPreferences.listenInterfaces(51413))
        assertEquals(2,GoTorrentPreferences.normalizeLimit(99))
    }
    @Test fun fixedPortIsExclusiveAndLimitChangesApplyToAdmission() {
        val slots=TorrentSlots()
        assertTrue(slots.tryAcquire(2,0))
        assertFalse(slots.tryAcquire(2,51413))
        assertTrue(slots.tryAcquire(2,0))
        assertFalse(slots.tryAcquire(2,0))
        slots.release()
        assertFalse(slots.tryAcquire(1,0))
        slots.release()
        assertTrue(slots.tryAcquire(2,51413))
        assertFalse(slots.tryAcquire(2,0))
        slots.release()
        assertTrue(slots.tryAcquire(1,0))
        slots.release()
    }
}
