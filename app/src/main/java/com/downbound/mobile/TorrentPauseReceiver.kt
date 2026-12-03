package com.downbound.mobile

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/** A private, generation-specific notification action. Never cancel a newer transfer. */
class TorrentPauseReceiver:BroadcastReceiver() {
    companion object {
        private const val ACTION="com.downbound.mobile.PAUSE_TORRENT"
        internal fun intent(c:Context,id:Long,work:String):PendingIntent {
            val data=Uri.Builder().scheme("downbound").authority("torrent-pause")
                .appendPath(id.toString()).appendPath(work).build()
            val i=Intent(c,TorrentPauseReceiver::class.java).setAction(ACTION).setData(data)
                .putExtra("key",id).putExtra("work",work)
            return PendingIntent.getBroadcast(c,0,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=ACTION)return
        val key=intent.getLongExtra("key",0)
        val work=intent.getStringExtra("work")?:return
        if(key>=0 || work.isBlank())return
        val pending=goAsync()
        val c=context.applicationContext
        Thread {
            try { TorrentJobs.pause(c,key,work) }
            catch(e:Exception) { Log.w("Downbound","Torrent pause request failed",e) }
            finally { pending.finish() }
        }.start()
    }
}
