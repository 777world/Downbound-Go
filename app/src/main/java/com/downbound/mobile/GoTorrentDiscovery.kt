package com.downbound.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionParams
import com.frostwire.jlibtorrent.SettingsPack
import com.frostwire.jlibtorrent.Vectors
import com.frostwire.jlibtorrent.swig.session_handle
import com.frostwire.jlibtorrent.swig.session_params

/** Short-lived, in-process DHT routing state; never persists peer IPs or restores settings.
 * Separate private sessions and changed networks cannot consume this cache. */
internal object GoTorrentDiscovery {
    private data class Snapshot(val network:Long,val timestamp:Long,val bytes:ByteArray)
    private var snapshot:Snapshot?=null
    private const val MAX_STATE=512*1024
    fun network(c:Context):Long?=c.getSystemService(ConnectivityManager::class.java).activeNetwork?.networkHandle
    @Synchronized fun params(settings:SettingsPack,network:Long?,public:Boolean):SessionParams {
        val cached=snapshot?.takeIf{public && network!=null && it.network==network &&
            SystemClock.elapsedRealtime()-it.timestamp in 0..600000L}
        if(cached!=null) {
            val result=runCatching{SessionParams(cached.bytes).apply{setSettings(settings)}}.getOrNull()
            if(result!=null){android.util.Log.i("GoTorrent","Reused in-memory DHT routing state");return result}
            snapshot=null
        }
        return SessionParams(settings)
    }
    @Synchronized fun remember(manager:SessionManager?,network:Long?,current:Long?,public:Boolean) {
        if(!public || network==null || network!=current || manager==null)return
        runCatching {
            if(!manager.isDhtRunning || manager.dhtNodes()<=0L)return@runCatching
            val flags=session_handle.save_dht_state
            val state=manager.swig().session_state(flags)
            try {
                val v=session_params.write_session_params_buf(state,flags)
                try {
                    if(v.size in 1..MAX_STATE)
                        snapshot=Snapshot(network,SystemClock.elapsedRealtime(),Vectors.byte_vector2bytes(v))
                } finally {v.delete()}
            } finally {state.delete()}
        }
    }
}
