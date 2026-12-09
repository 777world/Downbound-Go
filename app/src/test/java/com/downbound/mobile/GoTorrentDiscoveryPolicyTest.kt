package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoTorrentDiscoveryPolicyTest {
    @Test fun parallelAnnouncementsAreBoundedAndPublicOnly() {
        assertFalse(GoTorrentPolicy.parallelTrackerTiers(false, 15))
        assertFalse(GoTorrentPolicy.parallelTrackerTiers(true, 1))
        assertTrue(GoTorrentPolicy.parallelTrackerTiers(true, 2))
        assertTrue(GoTorrentPolicy.parallelTrackerTiers(true, 15))
        assertTrue(GoTorrentPolicy.parallelTrackerTiers(true, 16))
        assertFalse(GoTorrentPolicy.parallelTrackerTiers(true, 17))
        assertFalse(GoTorrentPolicy.parallelTrackerTiers(true, -1))
    }

    @Test fun discoveryStatsRoundTripAndOldRecordsRemainReadable() {
        val legacy = GoTorrentStats("Downloading", 100, 10, 3, 2, 8, 5, 4, null, null, 60)
        assertEquals(legacy, GoTorrentStats.decode(legacy.encode()))
        val extended = legacy.copy(dhtNodes = 32, incoming = false)
        assertEquals(extended, GoTorrentStats.decode(extended.encode()))
        assertEquals(extended.copy(incoming = true), GoTorrentStats.decode(extended.copy(incoming = true).encode()))
    }
}