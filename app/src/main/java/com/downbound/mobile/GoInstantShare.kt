package com.downbound.mobile

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object GoShareInput {
    fun read(intent:Intent):String? {
        val candidates=mutableListOf<String>()
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let(candidates::add)
        intent.getStringExtra(Intent.EXTRA_SUBJECT)?.let(candidates::add)
        intent.dataString?.let(candidates::add)
        intent.clipData?.let { clip ->
            for(i in 0 until minOf(clip.itemCount,8)) {
                clip.getItemAt(i).text?.toString()?.let(candidates::add)
                clip.getItemAt(i).uri?.toString()?.let(candidates::add)
            }
        }
        return AVSharedLink.select(candidates)
    }
}

/** Share receiver has no content view. Only Android's notification permission may appear. */
class GoInstantShareActivity:ComponentActivity() {
    private var submitted=false
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { submit() }
    override fun attachBaseContext(newBase:Context) { super.attachBaseContext(AppLanguage.wrap(newBase)) }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        submitted=savedInstanceState?.getBoolean("submitted") ?: false
        if(submitted){finish();return}
        if(Build.VERSION.SDK_INT>=33 &&
            ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
            !getSharedPreferences("downbound_preferences",0).getBoolean("notification_prompted",false)) {
            getSharedPreferences("downbound_preferences",0).edit().putBoolean("notification_prompted",true).apply()
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else submit()
    }
    override fun onSaveInstanceState(outState:Bundle) {
        outState.putBoolean("submitted",submitted)
        super.onSaveInstanceState(outState)
    }
    private fun submit() {
        if(submitted)return
        submitted=true
        val url=runCatching{AVEngine.normalize(GoShareInput.read(intent).orEmpty())}.getOrDefault("")
        if(intent.action!=Intent.ACTION_SEND || !AVEngine.valid(url) || TorrentInput.isLink(url) || url.length>8192) {
            Toast.makeText(this,trText(this,if(TorrentInput.isLink(url)) "Use Downbound Go to select torrent files." else "Enter a valid HTTPS URL."),Toast.LENGTH_SHORT).show()
            finish();return
        }
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { GoInstantQueue.enqueue(applicationContext,url) }
                if(!androidx.core.app.NotificationManagerCompat.from(this@GoInstantShareActivity).areNotificationsEnabled())
                    Toast.makeText(this@GoInstantShareActivity,trText(this@GoInstantShareActivity,"Enable notifications to see download progress."),Toast.LENGTH_SHORT).show()
            } catch(e:Exception) {
                Toast.makeText(this@GoInstantShareActivity,trText(this@GoInstantShareActivity,"Quick download failed"),Toast.LENGTH_SHORT).show()
            } finally {finish()}
        }
    }
}

internal object GoInstantQueue {
    private val lock=Any()
    fun enqueue(c:Context,url:String,overrideMode:EngineMode?=null,retryKey:Long?=null)=synchronized(lock) {
        require(AVEngine.valid(url) && !TorrentInput.isLink(url))

        val store=AVStore(c)
        val existing=store.list().firstOrNull { (_,j)->j.optBoolean("instantResolve") && j.optString("source")==url &&
            j.optInt("status") in listOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING) }
        if(existing!=null)return@synchronized
        val id=-(java.util.UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val provider=classifyLink(url)?.provider ?: "Direct link"
        val mode=AVEnginePolicy.effective(overrideMode ?: AVPreferences.mode(c),provider)
        val request=OneTimeWorkRequestBuilder<GoInstantWorker>()
            .setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("go_instant").build()
        val title=trText(c,"Go \u00b7 Quick download")
        store.put(id,JSONObject().put("title",title).put("mediaTitle",title).put("source",url).put("url",url)
            .put("provider",provider).put("engine",mode.name).put("instantResolve",true).put("retrySingle",retryKey!=null && store.read(retryKey)?.let { it.optBoolean("quickSingle") || it.optBoolean("retrySingle") }==true)
            .put("status",DownloadManager.STATUS_PENDING).put("total",-1).put("bytes",0)
            .put("created",System.currentTimeMillis()).put("work",request.id.toString()))
        try {
            // Publish before scheduling: a fast worker must not leave a stale preparation notification.
            GoInstantNotice.post(c,id,request.id,provider,trText(c,"Finding available media"),false,mode.name)
            WorkManager.getInstance(c).enqueue(request).result.get()
        } catch(e:Exception) {GoInstantNotice.cancel(c,id);store.delete(id);throw e}
        if(retryKey!=null) { store.delete(retryKey);GoInstantNotice.cancel(c,retryKey) }
    }
    fun retry(c:Context,key:Long,expectedWork:String,choice:String)=synchronized(lock) {
        val j=AVStore(c).read(key)?:return@synchronized
        if(j.optInt("status")!=DownloadManager.STATUS_FAILED || j.optString("work")!=expectedWork ||
            !GoRetryPolicy.canRetry(j.optBoolean("instantResolve"),j.optBoolean("quickSingle"),j.optJSONArray("queuedIndices")?.length()?:0))return@synchronized
        val failed=GoRetryPolicy.mode(j.optString("engine"),j.optString("attemptEngine"))
        val mode=when(choice){"same"->failed;"alternate"->GoRetryPolicy.alternate(failed);else->return@synchronized}
        if(choice=="alternate" && !GoRetryPolicy.canAlternate(j.optString("detail"),j.optString("provider")))return@synchronized
        val source=j.optString("source")
        val canonical=AVShareHandoff.canonical(source,j.optString("canonicalSource"))
        enqueue(c,canonical.ifBlank{source},mode,key)
    }
}

internal object GoRetryPolicy {
    fun mode(engine:String,attempt:String=""):EngineMode = when {
        attempt.equals("yt-dlp",true) || engine.startsWith("yt-dlp",true) || engine=="YTDLP" -> EngineMode.YTDLP
        engine=="AUTO" -> EngineMode.AUTO
        else -> EngineMode.NATIVE
    }
    fun alternate(mode:EngineMode)=if(mode==EngineMode.YTDLP) EngineMode.NATIVE else EngineMode.YTDLP
    fun canRetry(resolve:Boolean,single:Boolean,queued:Int)=(resolve && queued==0) || single
    fun canAlternate(reason:String,provider:String?=null)=provider!="YouTube" && reason !in setOf(
        "This source requires access that Downbound does not have.",
        "The platform is limiting requests. Try later.",
        "The source could not be found.",
        "The source refused the media request."
    )
    fun label(mode:EngineMode)=when(mode){EngineMode.AUTO->"Automatic";EngineMode.NATIVE->"AV Engine";EngineMode.YTDLP->"yt-dlp"}
}

/** Private receiver; immutable intents carry only a stored job ID, not arbitrary links. */
class GoRetryReceiver:android.content.BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!="com.downbound.mobile.RETRY_DOWNLOAD")return
        val key=intent.getLongExtra("key",0)
        val work=intent.getStringExtra("work")?:return
        val choice=intent.getStringExtra("choice")?:return
        val pending=goAsync()
        Thread {
            try { GoInstantQueue.retry(context.applicationContext,key,work,choice) }
            catch(e:Exception) { android.util.Log.w("AVEngine","Could not schedule notification retry",e) }
            finally { pending.finish() }
        }.start()
    }
}

internal object GoInstantNotice {
    private const val CHANNEL="go_instant"
    fun id(key:Long)= (key.hashCode() and 0x0fffffff) or 0x60000000
    private fun retryIntent(c:Context,key:Long,work:java.util.UUID,choice:String):PendingIntent {
        val intent=Intent(c,GoRetryReceiver::class.java).setAction("com.downbound.mobile.RETRY_DOWNLOAD")
            .setData(Uri.parse("downbound-retry://job/$key/$work/$choice"))
            .putExtra("key",key).putExtra("work",work.toString()).putExtra("choice",choice)
        return PendingIntent.getBroadcast(c,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun build(c:Context,key:Long,work:java.util.UUID,provider:String,detail:String,failed:Boolean,engine:String=""):android.app.Notification {
        val nm=c.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel(CHANNEL,trText(c,"Go \u00b7 Quick download"),NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val job=if(failed) AVStore(c).read(key) else null
        val mode=GoRetryPolicy.mode(engine,job?.optString("attemptEngine").orEmpty())
        val subtitle=provider+" \u00b7 "+GoRetryPolicy.label(mode)
        val b=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_av_notification)
            .setContentTitle(trText(c,if(failed)"Quick download failed" else "Go \u00b7 Quick download"))
            .setContentText(detail).setSubText(subtitle).setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(open).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(!failed).setAutoCancel(failed).setCategory(if(failed) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_PROGRESS)
        if(!failed)b.setProgress(0,0,true).addAction(0,trText(c,"Cancel"),WorkManager.getInstance(c).createCancelPendingIntent(work))
        else if(job!=null && GoRetryPolicy.canRetry(job.optBoolean("instantResolve"),job.optBoolean("quickSingle"),job.optJSONArray("queuedIndices")?.length()?:0)) {
            b.addAction(0,trText(c,"Retry"),retryIntent(c,key,work,"same"))
            if(GoRetryPolicy.canAlternate(job.optString("detail"),provider)) {
                b.addAction(0,trText(c,if(mode==EngineMode.YTDLP)"Try AV Engine" else "Try yt-dlp"),retryIntent(c,key,work,"alternate"))
            }
        }
        return b.build()
    }
    fun post(c:Context,key:Long,work:java.util.UUID,provider:String,detail:String,failed:Boolean,engine:String="") {
        runCatching{c.getSystemService(NotificationManager::class.java).notify(id(key),build(c,key,work,provider,detail,failed,engine))}
    }
    fun cancel(c:Context,key:Long){c.getSystemService(NotificationManager::class.java).cancel(id(key))}
}

class GoInstantWorker(context:Context,params:WorkerParameters):Worker(context,params) {
    private val c=applicationContext
    private val key=inputData.getLong("id",0)
    private val store=AVStore(c)
    override fun getForegroundInfo():ForegroundInfo {
        val j=store.read(key)
        val n=GoInstantNotice.build(c,key,id,j?.optString("provider") ?: "Downbound Go",trText(c,"Finding available media"),false,j?.optString("engine").orEmpty())
        return if(Build.VERSION.SDK_INT>=29)ForegroundInfo(GoInstantNotice.id(key),n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(GoInstantNotice.id(key),n)
    }
    override fun doWork():Result {
        val job=store.read(key)?:return Result.success()
        val source=job.optString("source")
        val provider=job.optString("provider")
        fun fail(e:Throwable):Result {
            if(!isStopped && store.read(key)?.optString("work")==id.toString()){
                val reason=AVFailure.message(e)
                job.put("status",DownloadManager.STATUS_FAILED).put("detail",reason)
                if(store.updateExisting(key,job))GoInstantNotice.post(c,key,id,provider,trText(c,reason),true,job.optString("engine"))
            }
            return Result.failure()
        }
        return try {
            if(isStopped)return Result.failure()
            job.put("status",DownloadManager.STATUS_RUNNING).put("detail",trText(c,"Finding available media"))
            check(store.updateExisting(key,job))
            GoInstantNotice.post(c,key,id,provider,trText(c,"Finding available media"),false,job.optString("engine"))
            val mode=EngineMode.valueOf(job.optString("engine"))
            val result=AVEngine.inspect(c,source,mode,forceRefresh=true) { engine ->
                job.put("attemptEngine",engine)
                check(store.updateExisting(key,job))
                GoInstantNotice.post(c,key,id,provider,trText(c,"Finding available media"),false,engine)
            }
            require(result.items.isNotEmpty())
            if(job.optBoolean("retrySingle")) require(result.items.size==1) { "The alternate engine returned multiple items. Open Downbound Go to select media." }
            job.put("canonicalSource",result.canonicalSource)
            check(store.updateExisting(key,job))
            val repo=DownloadRepository(c)
            val done=job.optJSONArray("queuedIndices")?:org.json.JSONArray()
            val completed=(0 until done.length()).map{done.optInt(it)}.toMutableSet()
            result.items.forEachIndexed { index,media ->
                check(!isStopped && store.read(key)!=null)
                if(index !in completed){
                    repo.enqueue(media,result,quickSingle=result.items.size==1,quickShare=true)
                    done.put(index)
                    job.put("queuedIndices",done)
                    check(store.updateExisting(key,job))
                }
            }
            store.delete(key)
            GoInstantNotice.cancel(c,key)
            android.util.Log.i("AVEngine","Instant share queued provider="+provider+" count="+result.items.size+" engine="+result.engine)
            Result.success()
        } catch(e:LinkageError){fail(e)}
        catch(e:Exception){fail(e)}
    }
    override fun onStopped() {
        store.read(key)?.takeIf { it.optString("work")==id.toString() }?.let { j->
            j.put("status",DownloadManager.STATUS_FAILED).put("detail",trText(c,"Quick download cancelled"))
            store.updateExisting(key,j)
        }
        GoInstantNotice.cancel(c,key)
        super.onStopped()
    }
}
