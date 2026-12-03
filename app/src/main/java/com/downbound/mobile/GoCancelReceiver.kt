package com.downbound.mobile

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Explicit notification cancellation is distinct from OS/work constraints stopping a worker. */
class GoCancelReceiver:BroadcastReceiver() {
    companion object {
        private const val ACTION="com.downbound.mobile.CANCEL_DOWNLOAD"
        fun intent(c:Context,key:Long,work:String):PendingIntent {
            val i=Intent(c,GoCancelReceiver::class.java).setAction(ACTION)
                .setData(Uri.parse("downbound://cancel/"+key)).putExtra("key",key).putExtra("work",work)
            return PendingIntent.getBroadcast(c,key.hashCode(),i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=ACTION)return
        val key=intent.getLongExtra("key",0)
        val work=intent.getStringExtra("work")?:return
        val pending=goAsync()
        Thread {
            try {
                val c=context.applicationContext
                val job=AVStore(c).read(key)
                if(key<0 && job!=null && job.optString("provider")!="Torrent" &&
                    job.optString("work")==work &&
                    job.optInt("status") in listOf(android.app.DownloadManager.STATUS_PENDING,android.app.DownloadManager.STATUS_RUNNING)) {
                    DownloadRepository(c).remove(key)
                }
            } finally {pending.finish()}
        }.start()
    }
}
