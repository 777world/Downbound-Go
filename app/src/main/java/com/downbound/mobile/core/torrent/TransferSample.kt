package com.downbound.mobile.core.torrent

/** Bounded numeric observations only: no peer address, client, or torrent identifier. */
internal enum class PeerTransport { TCP, UTP, WEB }

internal data class PeerSample(
    val transport: PeerTransport,
    val payloadBps: Int,
    val pendingDiskBytes: Int,
    val pendingRequests: Int,
    val targetRequests: Int,
    val diskBlocked: Boolean
)

internal data class TransferSample(
    val tcpPeers: Int,
    val utpPeers: Int,
    val webPeers: Int,
    val tcpBps: Long,
    val utpBps: Long,
    val webBps: Long,
    val productive: Int,
    val pendingDiskBytes: Long,
    val pendingRequests: Long,
    val targetRequests: Long,
    val diskBlocked: Int
) {
    companion object {
        fun aggregate(peers: Iterable<PeerSample>): TransferSample {
            val counts = IntArray(PeerTransport.entries.size)
            val rates = LongArray(counts.size)
            var productive = 0
            var disk = 0L
            var requests = 0L
            var target = 0L
            var blocked = 0
            for (peer in peers) {
                val index = peer.transport.ordinal
                val rate = peer.payloadBps.coerceAtLeast(0)
                counts[index]++
                rates[index] += rate.toLong()
                if (rate > 0) productive++
                disk += peer.pendingDiskBytes.coerceAtLeast(0).toLong()
                requests += peer.pendingRequests.coerceAtLeast(0).toLong()
                target += peer.targetRequests.coerceAtLeast(0).toLong()
                if (peer.diskBlocked) blocked++
            }
            return TransferSample(counts[0], counts[1], counts[2], rates[0], rates[1], rates[2],
                productive, disk, requests, target, blocked)
        }
    }
}
