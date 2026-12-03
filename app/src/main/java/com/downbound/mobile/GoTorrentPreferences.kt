package com.downbound.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.edit

/** Defaults apply to new torrents; the active slot limit applies at the next admission. */
internal object GoTorrentPreferences {
    val rates = listOf(0, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768, 65536, 102400)
    private fun prefs(c: Context) = c.getSharedPreferences("torrent_defaults", 0)
    fun wifi(c: Context) = prefs(c).getBoolean("wifi_only", false)
    fun unmetered(c: Context) = prefs(c).getBoolean("unmetered", true)
    fun down(c: Context) = normalizeRate(prefs(c).getInt("down_kib", 0))
    fun up(c: Context) = normalizeRate(prefs(c).getInt("up_kib", 256))
    fun limit(c: Context) = normalizeLimit(prefs(c).getInt("active_limit", 2))
    fun downloadTree(c:Context)=prefs(c).getString("torrent_tree","").orEmpty()
    fun folderLabel(c:Context)=prefs(c).getString("torrent_folder_label","").orEmpty()
    fun setFolder(c:Context,tree:String,label:String) {
        check(prefs(c).edit().putString("torrent_tree",tree).putString("torrent_folder_label",label).commit()){"Could not save torrent folder"}
    }
    fun port(c: Context) = normalizePort(prefs(c).getInt("incoming_port", 0))
    fun setWifi(c: Context, v: Boolean) { prefs(c).edit { putBoolean("wifi_only", v) } }
    fun setUnmetered(c: Context, v: Boolean) { prefs(c).edit { putBoolean("unmetered", v) } }
    fun setDown(c: Context, v: Int) { prefs(c).edit { putInt("down_kib", normalizeRate(v)) } }
    fun setUp(c: Context, v: Int) { prefs(c).edit { putInt("up_kib", normalizeRate(v)) } }
    fun setLimit(c: Context, v: Int) { prefs(c).edit { putInt("active_limit", normalizeLimit(v)) } }
    fun setPort(c: Context, v: Int) { require(v==0 || v in 1024..65535); prefs(c).edit { putInt("incoming_port", v) } }
    fun normalizeRate(v: Int) = v.coerceIn(0, 102400)
    fun normalizeLimit(v: Int) = v.coerceIn(1, 2)
    fun normalizePort(v: Int) = v.takeIf { it in 1024..65535 } ?: 0
    fun listenInterfaces(port: Int): String {
        val p=normalizePort(port)
        return "0.0.0.0:$p,[::]:$p"
    }
    fun networkAllowed(internet: Boolean, wifi: Boolean, unmetered: Boolean, wifiOnly: Boolean, unmeteredOnly: Boolean) =
        internet && (!wifiOnly || wifi) && (!unmeteredOnly || unmetered)
    fun networkReady(c: Context, wifiOnly: Boolean, unmeteredOnly: Boolean): Boolean {
        val cm=c.getSystemService(ConnectivityManager::class.java)
        val caps=cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return networkAllowed(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), wifiOnly, unmeteredOnly)
    }
    fun request(wifiOnly: Boolean, unmeteredOnly: Boolean): NetworkRequest =
        NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).apply {
            if(wifiOnly)addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            if(unmeteredOnly)addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.build()
}

/** Admission is atomic. A fixed listening port requires exclusive native session ownership. */
internal class TorrentSlots {
    private var count=0
    private var exclusive=false
    @Synchronized fun tryAcquire(limit: Int, port: Int): Boolean {
        val fixed=GoTorrentPreferences.normalizePort(port)!=0
        if(exclusive || count>=GoTorrentPreferences.normalizeLimit(limit) || fixed && count>0)return false
        count++
        exclusive=fixed
        return true
    }
    @Synchronized fun release() {
        check(count>0)
        count--
        if(count==0)exclusive=false
    }
}
