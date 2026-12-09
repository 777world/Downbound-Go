package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoTorrentPiecePolicyTest {
    @Test fun onlyLargePublicNonSequentialTransfersPreferPartials() {
        assertTrue(GoTorrentPolicy.preferPartialPieces(true,false,1024*1024))
        assertTrue(GoTorrentPolicy.preferPartialPieces(true,false,8*1024*1024))
        assertFalse(GoTorrentPolicy.preferPartialPieces(true,false,1024*1024-1))
        assertFalse(GoTorrentPolicy.preferPartialPieces(false,false,2*1024*1024))
        assertFalse(GoTorrentPolicy.preferPartialPieces(true,true,2*1024*1024))
        assertFalse(GoTorrentPolicy.preferPartialPieces(true,false,-1))
    }
    @Test fun receivedBytesNeverOverstateTotalOrUndercountCompletedPieces() {
        assertEquals(20L,GoTorrentPolicy.receivedProgress(20,10,100))
        assertEquals(30L,GoTorrentPolicy.receivedProgress(20,30,100))
        assertEquals(100L,GoTorrentPolicy.receivedProgress(20,Long.MAX_VALUE,100))
        assertEquals(0L,GoTorrentPolicy.receivedProgress(-1,-2,100))
        assertEquals(0L,GoTorrentPolicy.receivedProgress(20,30,0))
    }
    @Test fun receivedCounterIsOptionalAndRoundTrips() {
        val legacy=GoTorrentStats("Downloading",10,0,3,2,5,3,2,null,null,null)
        assertNull(GoTorrentStats.decode(legacy.encode())?.receivedBytes)
        assertEquals(legacy.copy(receivedBytes=1234),GoTorrentStats.decode(legacy.copy(receivedBytes=1234).encode()))
    }
}