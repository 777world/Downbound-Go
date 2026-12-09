package com.downbound.mobile.core.torrent

import org.junit.Assert.*
import org.junit.Test

class TorrentRuntimePolicyTest {
    private val p = TorrentRuntimePolicy
    @Test fun resourceBudgetPreservesNormalSpeed() {
        assertEquals(160,p.budget(1,false,false,false,4000,100).peers)
        assertEquals(100,p.budget(2,false,false,false,4000,100).peers)
        assertEquals(64,p.budget(1,true,false,false,4000,100).peers)
        assertEquals(48,p.budget(1,false,false,false,200,100).peers)
        assertEquals(48,p.budget(1,false,true,false,4000,100).peers)
        assertEquals(8*1024*1024,p.budget(1,false,false,true,4000,100).diskBytes)
        assertEquals(160,p.budget(1,false,false,false,Long.MAX_VALUE,0).peers)
    }
    @Test fun recoveryDoesNotOscillate() {
        val high=p.budget(1,false,false,false,4000,100)
        val low=p.budget(1,false,true,false,4000,100)
        val c=TorrentRuntimePolicy.BudgetController(high)
        assertEquals(low,c.update(low))
        assertEquals(low,c.update(high))
        assertEquals(low,c.update(high))
        assertEquals(low,c.update(low))
        assertEquals(low,c.update(high))
        assertEquals(low,c.update(high))
        assertEquals(high,c.update(high))
    }
    @Test fun retryIsBoundedAndRejectsPermanentFailures() {
        for(i in 0..2)assertTrue(p.retryStartup(i,true))
        assertFalse(p.retryStartup(3,true))
        assertFalse(p.retryStartup(-1,true))
        assertFalse(p.retryStartup(0,false))
    }
}
