package com.downbound.mobile.core.torrent

import org.junit.Assert.*
import org.junit.Test

class AdaptiveTorrentPolicyTest {
    @Test fun growsOnlyOnNativeOverheadWarningsAndRespectsCooldown() {
        val p = AdaptiveTorrentPolicy()
        assertEquals(256,p.uploadLimit(0,true,true,false,0,4000000))
        assertEquals(512,p.uploadLimit(15000,true,true,false,1,4000000))
        assertEquals(512,p.uploadLimit(30000,true,true,false,8,5000000))
        assertEquals(512,p.uploadLimit(45000,true,true,false,8,5000000))
        assertEquals(512,p.uploadLimit(60000,true,true,false,8,5000000))
        assertEquals(1024,p.uploadLimit(75000,true,true,false,1,5000000))
        assertEquals(1024,p.uploadLimit(90000,true,true,false,20,6000000))
        assertEquals(256,p.uploadLimit(105000,true,false,false,20,6000000))
    }
    @Test fun learnsAndRollsBackClearlyWorseTrial() {
        val p=AdaptiveTorrentPolicy()
        p.uploadLimit(0,true,true,false,0,8000000)
        assertEquals(512,p.uploadLimit(15000,true,true,false,1,8000000))
        assertEquals(512,p.uploadLimit(30000,true,true,false,0,1000000))
        assertEquals(512,p.uploadLimit(45000,true,true,false,0,1000000))
        assertEquals(256,p.uploadLimit(60000,true,true,false,0,1000000))
        assertEquals(256,p.uploadLimit(75000,true,true,false,10,1000000))
        assertEquals(256,p.uploadLimit(90000,true,true,false,10,1000000))
        assertEquals(512,p.uploadLimit(180000,true,true,false,10,1000000))
    }
    @Test fun respectsManualAndResourceConstraints() {
        val p=AdaptiveTorrentPolicy(128)
        assertEquals(128,p.uploadLimit(0,false,true,false,5,5000000))
        assertEquals(128,p.uploadLimit(0,true,true,true,5,5000000))
    }
    @Test fun discoveryIsBoundedAndDoesNotDisturbPrivateOrHealthyTransfers() {
        val p=AdaptiveTorrentPolicy()
        repeat(3){assertFalse(p.discoveryDue(it*15000L,true,false,false,1024,2))}
        assertTrue(p.discoveryDue(45000,true,false,false,1024,2))
        repeat(20){assertFalse(p.discoveryDue(60000+it*1000L,true,false,false,1024,2))}
        repeat(4){assertFalse(p.discoveryDue(400000L+it*15000L,false,false,false,0,1))}
        repeat(4){assertFalse(p.discoveryDue(500000L+it*15000L,true,false,false,1000000,2))}
        repeat(4){assertFalse(p.discoveryDue(600000L+it*15000L,true,false,false,1000,0))}
        repeat(3){assertFalse(p.discoveryDue(700000L+it*15000L,true,false,false,1000,2))}
        assertTrue(p.discoveryDue(745000,true,false,false,1000,2))
    }
}
