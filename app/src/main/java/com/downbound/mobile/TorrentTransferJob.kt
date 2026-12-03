package com.downbound.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker.Result
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object TorrentTransferNotice {
    fun build(c:Context,id:Int,torrentId:Long,workId:String,title:String,bytes:Long,total:Long,detail:String):ForegroundInfo {
        val nm=c.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel(
            "torrent_transfer","Torrent downloads",NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null,null);enableVibration(false);setShowBadge(false)
            })
        val n=NotificationCompat.Builder(c,"torrent_transfer").setSmallIcon(R.drawable.ic_av_notification)
            .setContentTitle(title.take(100)).setContentText(detail).setSubText("Downbound Go")
            .setOnlyAlertOnce(true).setSilent(true).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setProgress(100,(if(total>0)bytes*100.0/total else 0.0).toInt().coerceIn(0,100),total<=0)
            .addAction(0,trText(c,"Pause"),TorrentPauseReceiver.intent(c,torrentId,workId))
            .setContentIntent(PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        return if(Build.VERSION.SDK_INT>=29)ForegroundInfo(id,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id,n)
    }
}

/** Android 14+ long user-initiated transfers. No Activity holds the native session. */
@RequiresApi(34)
class TorrentTransferJob:JobService() {
    private data class Running(val stopped:AtomicBoolean=AtomicBoolean(false))
    private val running=mutableMapOf<Int,Running>() // main-thread confined
    private val main=Handler(Looper.getMainLooper())
    companion object {
        private val executor=Executors.newFixedThreadPool(4)
        private const val NS="downbound-torrents"
        private fun scheduler(c:Context)=c.getSystemService(JobScheduler::class.java).forNamespace(NS)
        internal fun scheduled(c:Context):Set<Pair<Long,String>> =
            scheduler(c).allPendingJobs.map{it.extras.getLong("torrentId") to it.extras.getString("workId").orEmpty()}.toSet()
        internal fun schedule(c:Context,id:Long,work:String,unmetered:Boolean,remaining:Long,wifiOnly:Boolean=false) {
            val js=scheduler(c)
            val used=js.allPendingJobs.map{it.id}.toSet()
            var jid=(id.hashCode() and Int.MAX_VALUE).coerceAtLeast(1)
            while(jid in used)jid=if(jid==Int.MAX_VALUE)1 else jid+1
            val info=JobInfo.Builder(jid,ComponentName(c,TorrentTransferJob::class.java))
                .setUserInitiated(true)
                .setRequiredNetwork(GoTorrentPreferences.request(wifiOnly,unmetered))
                .setEstimatedNetworkBytes(remaining.coerceAtLeast(0),JobInfo.NETWORK_BYTES_UNKNOWN.toLong())
                .setBackoffCriteria(30000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setExtras(PersistableBundle().apply{putLong("torrentId",id);putString("workId",work)})
                .build()
            check(js.schedule(info)==JobScheduler.RESULT_SUCCESS){"Android could not schedule the torrent. Open Downbound and try again."}
        }
        internal fun cancel(c:Context,id:Long) {
            val js=scheduler(c)
            js.allPendingJobs.filter{it.extras.getLong("torrentId")==id}.forEach{js.cancel(it.id)}
        }
    }
    override fun onStartJob(params:JobParameters):Boolean {
        val torrentId=params.extras.getLong("torrentId")
        val work=params.extras.getString("workId")?:return false
        val state=Running()
        running[params.jobId]?.stopped?.set(true)
        running[params.jobId]=state
        val notice=TorrentTransferNotice.build(this,params.jobId,torrentId,work,"Torrent download",0,0,"Preparing transfer")
        setNotification(params,notice.notificationId,notice.notification,JOB_END_NOTIFICATION_POLICY_REMOVE)
        val c=applicationContext
        executor.execute {
            val result=runCatching {
                TorrentRunner(c,torrentId,work,{state.stopped.get()},
                    { if(!state.stopped.get()) c.getSystemService(NotificationManager::class.java).notify(it.notificationId,it.notification) },
                    params.jobId,{ info-> main.post { if(running[params.jobId]===state && !state.stopped.get())
                        c.getSystemService(NotificationManager::class.java).notify(info.notificationId,info.notification) } }).run()
            }.getOrElse { Result.retry() }
            main.post {
                if(running[params.jobId]===state) {
                    running.remove(params.jobId)
                    if(!state.stopped.get())jobFinished(params,result==Result.retry())
                }
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        running.remove(params.jobId)?.stopped?.set(true)
        // User stop is never restarted. System interruption may retry from the checkpoint.
        return params.stopReason!=JobParameters.STOP_REASON_USER
    }
    override fun onDestroy() {
        running.values.forEach{it.stopped.set(true)}
        running.clear()
        super.onDestroy()
    }
}
