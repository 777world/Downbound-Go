package com.downbound.mobile

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationCompat
import org.json.JSONObject

internal object GoCompletionNotice {
    private const val CHANNEL="av_complete"
    private const val GROUP="downbound.completed"
    const val EXTRA_ID="completed_job_id"
    fun primary(mime:String)=when {
        mime.startsWith("video/") -> "Play"
        mime.startsWith("audio/") -> "Listen"
        mime.startsWith("image/") -> "View"
        else -> "Open file"
    }
    private fun action(c:Context,key:Long,choice:String):PendingIntent {
        val i=Intent(c,GoCompletedActionActivity::class.java).setAction("com.downbound.mobile.COMPLETE."+choice)
            .setData(Uri.parse("downbound-action://completed/"+key+"/"+choice)).putExtra(EXTRA_ID,key)
        return PendingIntent.getActivity(c,0,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun library(c:Context,key:Long):PendingIntent {
        val i=Intent(c,MainActivity::class.java).setAction("com.downbound.mobile.LIBRARY")
            .setData(Uri.parse("downbound-action://library/"+key)).putExtra(EXTRA_ID,key)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(c,0,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    @Synchronized fun post(c:Context,key:Long,j:JSONObject,file:String,size:Long,mime:String) {
        val manager=c.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26) manager.createNotificationChannel(NotificationChannel(CHANNEL,"Completed downloads",NotificationManager.IMPORTANCE_DEFAULT))
        val title=GoNoticeText.title(j.optString("mediaTitle"),file,j.optString("provider"))
        val detail=j.optString("provider")+" \u00b7 "+android.text.format.Formatter.formatShortFileSize(c,size)
        val child=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_av_notification)
            .setContentTitle(trText(c,"Download complete")).setContentText(title).setSubText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title+"\n"+detail))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setOnlyAlertOnce(true)
            .setGroup(GROUP).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .setContentIntent(action(c,key,"open"))
            .addAction(0,trText(c,primary(mime)),action(c,key,"open"))
            .addAction(0,trText(c,"View in library"),library(c,key))
            .addAction(0,trText(c,"Share"),action(c,key,"share"))
            .build()
        manager.notify("go-completed-"+key,0x415644,child)
        val count=manager.activeNotifications.count{it.tag?.startsWith("go-completed-")==true}
        val summary=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_av_notification)
            .setContentTitle(trText(c,"Completed downloads")).setContentText(trText(c,"View in library"))
            .setNumber(count).setGroup(GROUP).setGroupSummary(true).setOnlyAlertOnce(true).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(library(c,0)).build()
        manager.notify("go-completed-summary",0x415645,summary)
    }
}

class GoCompletedActionActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val key=intent.getLongExtra(GoCompletionNotice.EXTRA_ID,0)
        val job=AVStore(this).read(key)
        val uri=job?.optString("uri")?.let(Uri::parse)
        if(job==null || job.optInt("status")!=DownloadManager.STATUS_SUCCESSFUL || uri?.scheme!="content") {
            Toast.makeText(this,trText(this,"File is no longer available."),Toast.LENGTH_SHORT).show();finish();return
        }
        val mime=job.optString("mime","application/octet-stream")
        val share=intent.action=="com.downbound.mobile.COMPLETE.share"
        val target=if(share) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri) else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
        target.clipData=ClipData.newRawUri("Download",uri)
        target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(if(share)Intent.createChooser(target,trText(this,"Share")) else target) }
        catch(e:Exception) {
            Toast.makeText(this,trText(this,"No app can open this file."),Toast.LENGTH_SHORT).show()
            startActivity(Intent(this,MainActivity::class.java).setAction("com.downbound.mobile.LIBRARY")
                .putExtra(GoCompletionNotice.EXTRA_ID,key).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } finally {finish()}
    }
}
