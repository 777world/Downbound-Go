package com.downbound.mobile.core.torrent

import org.junit.Assert.*
import org.junit.Test

class TransferSampleTest {
    @Test fun aggregatesTransportAndPressureWithoutIntegerOverflow() {
        val peers = listOf(
            PeerSample(PeerTransport.TCP, Int.MAX_VALUE, 100, 4, 8, true),
            PeerSample(PeerTransport.TCP, Int.MAX_VALUE, 200, 3, 5, false),
            PeerSample(PeerTransport.UTP, 100, 10, 1, 2, false),
            PeerSample(PeerTransport.WEB, 0, 0, 0, 0, false)
        )
        val sample = TransferSample.aggregate(peers)
        assertEquals(2, sample.tcpPeers)
        assertEquals(1, sample.utpPeers)
        assertEquals(1, sample.webPeers)
        assertEquals(2L * Int.MAX_VALUE, sample.tcpBps)
        assertEquals(100L, sample.utpBps)
        assertEquals(3, sample.productive)
        assertEquals(310L, sample.pendingDiskBytes)
        assertEquals(8L, sample.pendingRequests)
        assertEquals(15L, sample.targetRequests)
        assertEquals(1, sample.diskBlocked)
    }

    @Test fun invalidCountersAreClampedAndEmptySnapshotsAreSafe() {
        val sample = TransferSample.aggregate(listOf(PeerSample(PeerTransport.TCP, -1, -2, -3, -4, false)))
        assertEquals(0L, sample.tcpBps)
        assertEquals(0L, sample.pendingDiskBytes)
        assertEquals(0L, sample.pendingRequests)
        assertEquals(0L, sample.targetRequests)
        assertEquals(0, sample.productive)
        assertEquals(0, TransferSample.aggregate(emptyList()).tcpPeers)
    }
}
