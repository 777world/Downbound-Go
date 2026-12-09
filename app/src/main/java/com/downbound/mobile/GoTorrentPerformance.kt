package com.downbound.mobile

import android.util.Log
import com.downbound.mobile.core.torrent.PeerSample
import com.downbound.mobile.core.torrent.PeerTransport
import com.downbound.mobile.core.torrent.TransferSample
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import com.frostwire.jlibtorrent.alerts.PerformanceAlert
import com.frostwire.jlibtorrent.swig.peer_info
import com.frostwire.jlibtorrent.swig.peer_info_vector
import com.frostwire.jlibtorrent.swig.settings_pack
import java.util.concurrent.atomic.AtomicIntegerArray

/** Session-scoped native diagnostics; never changes network limits or records peer identities. */
internal class GoTorrentPerformance(private val manager: SessionManager) : AutoCloseable {
    private val warningTypes = PerformanceAlert.PerformanceWarning.entries
    private val warnings = AtomicIntegerArray(warningTypes.size)
    private var lastSample = Long.MIN_VALUE
    private val listener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(AlertType.PERFORMANCE.swig())
        override fun alert(alert: Alert<*>) {
            if (alert is PerformanceAlert) {
                val index = alert.getWarningCode().ordinal
                warnings.updateAndGet(index) { count -> if (count < Int.MAX_VALUE) count + 1 else count }
            }
        }
    }

    init {
        manager.addListener(listener)
    }

    fun sample(handle: TorrentHandle, now: Long, verifiedBytes: Long, payloadBps: Int, utp: Boolean): Int? {
        if (lastSample != Long.MIN_VALUE && now - lastSample < SAMPLE_MS) return null
        lastSample = now
        try {
            val peers = peer_info_vector()
            val sample = try {
                handle.swig().get_peer_info(peers)
                val utpMask = peer_info.utp_socket.to_int()
                val pendingMask = peer_info.handshake.to_int() or peer_info.connecting.to_int()
                val diskMask = peer_info.bw_disk.to_int()
                val observations = ArrayList<PeerSample>(peers.size)
                for (index in 0 until peers.size) {
                    val peer = peers.get(index)
                    val flags = peer.get_flags()
                    if ((flags and pendingMask) != 0) continue
                    val transport = when {
                        !peer.getConnection_type().eq(peer_info.standard_bittorrent) -> PeerTransport.WEB
                        (flags and utpMask) != 0 -> PeerTransport.UTP
                        else -> PeerTransport.TCP
                    }
                    observations.add(PeerSample(transport, peer.getPayload_down_speed(),
                        peer.getPending_disk_bytes(), peer.getDownload_queue_length(),
                        peer.getTarget_dl_queue_length(), (peer.get_read_state().toInt() and diskMask) != 0))
                }
                TransferSample.aggregate(observations)
            } finally {
                peers.delete()
            }
            val counts = IntArray(warningTypes.size) { warnings.getAndSet(it, 0) }
            val codes = warningTypes.mapNotNull { code ->
                counts[code.ordinal].takeIf { it > 0 }?.let { "${code.name}:$it" }
            }.joinToString(",").ifEmpty { "none" }
            val settings = manager.settings()
            val diskLimit = settings.getInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue())
            val requestLimit = settings.getInteger(settings_pack.int_types.max_out_request_queue.swigValue())
            Log.i("GoTorrentPerf", "mode=${if (utp) "mixed" else "tcp"} verified_bytes=$verifiedBytes payload_bps=$payloadBps " +
                "tcp_peers=${sample.tcpPeers} utp_peers=${sample.utpPeers} web_peers=${sample.webPeers} " +
                "tcp_payload_bps=${sample.tcpBps} utp_payload_bps=${sample.utpBps} web_payload_bps=${sample.webBps} " +
                "productive=${sample.productive} pending_disk_bytes=${sample.pendingDiskBytes} disk_limit=$diskLimit " +
                "disk_blocked=${sample.diskBlocked} pending_requests=${sample.pendingRequests} target_requests=${sample.targetRequests} " +
                "per_peer_request_limit=$requestLimit warnings=$codes")
            return counts[PerformanceAlert.PerformanceWarning.UPLOAD_LIMIT_TOO_LOW.ordinal]
        } catch (e: Exception) {
            Log.w("GoTorrentPerf", "Sample unavailable: ${e.javaClass.simpleName}")
        } catch (e: LinkageError) {
            Log.w("GoTorrentPerf", "Native diagnostics unavailable: ${e.javaClass.simpleName}")
        }
        return null
    }

    override fun close() {
        manager.removeListener(listener)
    }

    companion object {
        private const val SAMPLE_MS = 15000L
    }
}
