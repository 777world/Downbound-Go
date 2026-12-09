package com.downbound.mobile

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.*
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val WAITING = DownloadManager.STATUS_PENDING
private const val RUNNING = DownloadManager.STATUS_RUNNING
private const val PAUSED = DownloadManager.STATUS_PAUSED
private const val COMPLETE = DownloadManager.STATUS_SUCCESSFUL
private const val FAILED = DownloadManager.STATUS_FAILED

private fun downloadSourceKey(job: JSONObject): String {
    val url = job.optString("url").trim()
    if (url.isBlank()) return ""
    return listOf(job.optString("source").trim(), url, job.optString("format").trim()).joinToString("|")
}

internal class AVStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("av_engine_jobs_v1", Context.MODE_PRIVATE)
    fun read(id: Long): JSONObject? = prefs.getString(id.toString(), null)?.let { JSONObject(it) }
    companion object { private val lock=Any() }
    fun put(id: Long, obj: JSONObject) = synchronized(lock) { check(prefs.edit().putString(id.toString(), obj.toString()).commit()) }
    fun updateExisting(id:Long,obj:JSONObject):Boolean = synchronized(lock) {
        if(!prefs.contains(id.toString())) false
        else prefs.edit().putString(id.toString(),obj.toString()).apply{
            if(obj.optInt("status")==COMPLETE){remove("saf_pending:"+id);remove("media_pending:"+id)}
        }.commit()
    }
    fun mutateActive(id:Long,work:String,transform:(JSONObject)->JSONObject):Boolean=synchronized(lock){
        val current=read(id)?:return@synchronized false
        if(!GoTransferControl.owns(current.optString("work"),work,current.optInt("status")))return@synchronized false
        updateExisting(id,transform(current))
    }
    fun mutatePaused(id:Long,work:String,transform:(JSONObject)->JSONObject):Boolean=synchronized(lock){
        val current=read(id)?:return@synchronized false
        if(current.optString("work")!=work || !GoTransferControl.canResume(current.optInt("status")))return@synchronized false
        updateExisting(id,transform(current))
    }
    fun recordSaf(id:Long,uri:Uri):Boolean=synchronized(lock){
        prefs.contains(id.toString()) && prefs.edit().putString("saf_pending:"+id,uri.toString()).commit()
    }
    fun recordMedia(id:Long,work:String,entry:GoExportRecord):Boolean=synchronized(lock){
        val job=read(id)?:return@synchronized false
        GoTransferControl.owns(job.optString("work"),work,job.optInt("status")) &&
            prefs.edit().putString("media_pending:"+id,entry.encode()).commit()
    }
    fun pendingMedia(id:Long):String?=prefs.getString("media_pending:"+id,null)
    fun clearMedia(id:Long,value:String):Boolean=synchronized(lock){
        if(pendingMedia(id)==value)prefs.edit().remove("media_pending:"+id).commit() else false
    }
    fun abandonedMedia():List<Long> = prefs.all.keys.mapNotNull{
        if(it.startsWith("media_pending:"))it.removePrefix("media_pending:").toLongOrNull() else null
    }.filter{read(it)==null || read(it)?.optInt("status")==FAILED}
    fun pendingSaf(id:Long):String?=prefs.getString("saf_pending:"+id,null)
    fun clearSaf(id:Long,uri:String)=synchronized(lock){
        if(pendingSaf(id)==uri)prefs.edit().remove("saf_pending:"+id).commit() else true
    }
    fun abandonedSaf():List<Long> = prefs.all.keys.mapNotNull{
        if(it.startsWith("saf_pending:"))it.removePrefix("saf_pending:").toLongOrNull() else null
    }.filter{read(it)==null || read(it)?.optInt("status")==FAILED}
    fun delete(id: Long) = synchronized(lock) { prefs.edit().remove(id.toString()).commit() }
    /** Forget only completed history entries in a single transaction; never touch exported files. */
    fun forgetCompleted(ids: Collection<Long>): Set<Long> = synchronized(lock) {
        val records = prefs.all.mapNotNull { (key, value) ->
            runCatching { key.toLong() to JSONObject(value as String) }.getOrNull()
        }.filter { (_, job) -> job.optInt("status") == COMPLETE }
        val selected = ids.toSet()
        val uris = records.asSequence().filter { it.first in selected }
            .map { it.second.optString("uri") }.filter { it.isNotBlank() }.toSet()
        val remove = records.filter { (id, job) ->
            id in selected || job.optString("uri").let { it.isNotBlank() && it in uris }
        }.map { it.first }.toSet()
        if (remove.isNotEmpty()) {
            val editor = prefs.edit()
            remove.forEach { editor.remove(it.toString()) }
            check(editor.commit()) { "Could not update history." }
        }
        remove
    }
    fun list(): List<Pair<Long,JSONObject>> = prefs.all.mapNotNull { (key,value) ->
        runCatching { key.toLong() to JSONObject(value as String) }.getOrNull()
    }
    fun rawSnapshot():Map<String,*> = prefs.all
    fun observeJobs(onChange:()->Unit):AutoCloseable {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if(key==null || key.toLongOrNull()!=null)onChange()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

class DownloadRepository(context: Context) {
    private val ctx = context.applicationContext
    private val store = AVStore(ctx)
    private val legacy = LegacyDownloadRepository(ctx)
    private val wm = WorkManager.getInstance(ctx)

    fun enqueueDirect(url: String) = enqueue(AVMedia(AVEngine.normalize(url), AVEngine.normalize(url), "File", false))
    companion object { private val enqueueLock=Any() }
    fun enqueue(media: AVMedia, analysis: AVAnalysis? = null, quickSingle:Boolean=false, quickShare:Boolean=false): Long = synchronized(enqueueLock) {
        require(AVEngine.valid(media.url)) { "Invalid HTTPS link." }
        require(media.audioUrl==null || !media.extractor && media.kind=="Video" &&
            media.format=="mp4" && media.sessionId!=null && AVEngine.valid(media.audioUrl) &&
            media.url!=media.audioUrl){"Invalid separate media tracks."}
        val destination=AVGoSettings.downloadTree(ctx)
        val rateLimit=AVGoSettings.rateLimit(ctx)
        val existing=store.list().firstOrNull { (_,j) -> j.optString("url")==media.url &&
            j.optString("audioUrl")==media.audioUrl.orEmpty() && j.optString("format")==media.format.orEmpty() && j.optString("downloadTree")==destination && j.optInt("rateLimitKib")==rateLimit &&
            j.optString("engine")== (analysis?.engine ?: "AV Engine") &&
            j.optBoolean("extractor")==media.extractor && j.optBoolean("preferNativeTransfer")==media.preferNativeTransfer && j.optBoolean("audioOnly")==media.audioOnly &&
            j.optInt("quality")==media.quality && j.optInt("status") in listOf(WAITING,RUNNING,PAUSED) }
        if(existing!=null) return@synchronized existing.first
        val id = -(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val work = OneTimeWorkRequestBuilder<AVWorker>()
            .setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,java.util.concurrent.TimeUnit.SECONDS)
            .addTag("av_engine").build()
        val title = if (media.kind == "File") Uri.parse(media.url).lastPathSegment ?: "Download" else media.title
        store.put(id, JSONObject().put("title",title.take(180)).put("url",media.url)
            .put("source",analysis?.source ?: media.url).put("canonicalSource",analysis?.canonicalSource.orEmpty()).put("quickSingle",quickSingle).put("quickShare",quickShare)
            .put("provider",classifyLink(analysis?.source ?: media.url)?.provider ?: "Direct link")
            .put("engine",analysis?.engine ?: "AV Engine").put("thumbnail",media.thumbnail ?: "")
            .put("description",analysis?.description ?: "").put("creator",analysis?.creator ?: "")
            .put("date",analysis?.date ?: "").put("tags",org.json.JSONArray(analysis?.tags ?: emptyList<String>()))
            .put("created",System.currentTimeMillis()).put("mediaTitle",media.title)
            .put("sessionId",media.sessionId.orEmpty()).put("referrer",media.referrer.orEmpty()).put("resolvedUrl",media.resolvedUrl.orEmpty()).put("kind",media.kind).put("extractor",media.extractor).put("format",media.format ?: "")
            .put("audioOnly",media.audioOnly).put("quality",media.quality).put("durationMs",media.durationMs).put("audioUrl",media.audioUrl.orEmpty())
            .put("preferNativeTransfer",media.preferNativeTransfer).put("downloadTree",destination).put("rateLimitKib",rateLimit)
            .put("singleNativeVideo",analysis?.items?.size==1 && analysis.engine=="AV Engine" && media.kind=="Video" && !media.extractor)
            .put("work",work.id.toString()).put("status",WAITING).put("bytes",0L).put("total",-1L))
        try { wm.enqueue(work).result.get() } catch(e:Exception) { store.delete(id);throw e }
        id
    }

    private val historyCache=mutableMapOf<String,Pair<String,Pair<Long,DownloadItem>>>()
    @Synchronized fun snapshot(): List<DownloadItem> {
        val all=store.rawSnapshot()
        historyCache.keys.retainAll(all.keys)
        val jobs=all.mapNotNull { (key,value) ->
            val raw=value as? String ?: return@mapNotNull null
            historyCache[key]?.takeIf { it.first==raw }?.second ?: runCatching {
                val id=key.toLong()
                val j=JSONObject(raw)
                val item=DownloadItem(id,j.optString("title"),j.optInt("status",WAITING),j.optLong("bytes"),
                    j.optLong("total",-1),j.optString("uri").ifBlank{null},0,false,j.optString("detail").ifBlank{null},j.optString("provider","Direct link"),j.optString("thumbnail"),j.optString("mediaTitle",j.optString("title")),downloadSourceKey(j),
                    id<0 && j.has("kind") && !j.optBoolean("instantResolve") && j.optString("provider")!="Torrent",
                    if(j.optInt("status")==DownloadManager.STATUS_RUNNING && j.optString("provider")=="Torrent")
                        GoTorrentStats.decode(j.optJSONObject("torrentStats")) else null)
                (j.optLong("created") to item).also {historyCache[key]=raw to it}
            }.getOrNull()
        }.sortedByDescending {it.first}.map {it.second}
        return jobs + runCatching {legacy.snapshot()}.getOrDefault(emptyList())
    }

    fun details(id: Long): JSONObject? = store.read(id)
    fun observeJobs(onChange:()->Unit):AutoCloseable=store.observeJobs(onChange)

    /** Removes completed records from the in-app history; published files remain untouched. */
    @Synchronized fun forgetHistory(ids: Collection<Long>) {
        val remove = store.forgetCompleted(ids.filter { it < 0L })
        legacy.forget(ids.filter { it > 0L })
        remove.forEach { historyCache.remove(it.toString()) }
    }

    fun open(id: Long) {
        if (id > 0) { legacy.open(id); return }
        val item = store.read(id) ?: return
        val uri = item.optString("uri").takeIf { it.isNotBlank() }?.let(Uri::parse) ?: return
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,item.optString("mime","application/octet-stream"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { android.widget.Toast.makeText(ctx,"No app can open this file.",android.widget.Toast.LENGTH_SHORT).show() }
    }

    fun pauseMedia(id:Long):Boolean=synchronized(enqueueLock) {
        val j=store.read(id)?:return@synchronized false
        if(id>=0 || !j.has("kind") || j.optBoolean("instantResolve") || j.optString("provider")=="Torrent")return@synchronized false
        val work=j.optString("work")
        val stage=GoStageFiles.root(ctx,id)
        val bytes=GoStageFiles.partialBytes(stage)
        val savedTotal=GoStageFiles.expectedTotal(stage)
        val total=savedTotal.takeIf{it>0}?:j.optLong("total",-1L).takeUnless{it==10000L}?:-1L
        if(!store.mutateActive(id,work){it.put("status",PAUSED).put("bytes",bytes).put("total",total)
                .put("detail","Paused. Resume will continue when supported, otherwise restart.")})return@synchronized false
        runCatching{wm.cancelWorkById(UUID.fromString(work)).result.get()}
        true
    }
    fun resumeMedia(id:Long):Boolean=synchronized(enqueueLock) {
        val j=store.read(id)?:return@synchronized false
        if(id>=0 || !j.has("kind") || j.optBoolean("instantResolve") || j.optString("provider")=="Torrent")return@synchronized false
        val old=j.optString("work")
        val request=OneTimeWorkRequestBuilder<AVWorker>().setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,java.util.concurrent.TimeUnit.SECONDS)
            .addTag("av_engine").build()
        if(!store.mutatePaused(id,old){it.put("work",request.id.toString()).put("status",WAITING)
                .put("detail","Resuming transfer.")})return@synchronized false
        try{wm.enqueue(request).result.get();true}
        catch(e:Exception){
            store.mutateActive(id,request.id.toString()){it.put("work",old).put("status",PAUSED).put("detail","Could not schedule restart. Try again.")}
            false
        }
    }

    fun remove(id: Long) = synchronized(enqueueLock) {
        if (id > 0) { legacy.remove(id); return@synchronized }
        val record=store.read(id)
        val torrent=record?.optString("provider")=="Torrent"
        // Revoke ownership first; cancellation is asynchronous and may not stop a writer immediately.
        GoInstantNotice.cancel(ctx,id)
        if(!torrent)store.delete(id)
        record?.optString("work")?.takeIf{it.isNotBlank()}?.let { work ->
            runCatching { com.yausername.youtubedl_android.YoutubeDL.destroyProcessById("av-"+work) }
            runCatching { wm.cancelWorkById(UUID.fromString(work)).result.get() }
        }
        if(torrent) { store.delete(id); TorrentJobs.discard(ctx,id) }
        else GoStageFiles.withJobLock(id) {
            GoFolderDestination.cleanup(ctx,store,id)
            GoMediaExportJournal.cleanupAbandoned(ctx,store,id)
            GoStageFiles.root(ctx,id).deleteRecursively()
        }
    }
}

class AVWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    private val store = AVStore(applicationContext)
    private val jobId = inputData.getLong("id",0)
    @Volatile private var connection: HttpURLConnection? = null
    // Process ownership follows the WorkRequest generation; staged files follow the persistent job ID.
    private val processId = "av-" + id.toString()
    private var rateLimit=0

    private fun active():Boolean = !isStopped && store.read(jobId)?.let{
        GoTransferControl.owns(it.optString("work"),id.toString(),it.optInt("status"))
    }==true
    override fun doWork(): Result = GoStageFiles.withJobLock(jobId) {
        runTransfer()
    }
    private fun runTransfer(): Result {
        val job = store.read(jobId) ?: return Result.failure()
        if (!active()) return Result.success()
        rateLimit=GoRateLimit.normalize(job.optInt("rateLimitKib"))
        val stage = GoStageFiles.root(applicationContext,jobId)
        check(stage.mkdirs() || stage.isDirectory) { "Could not prepare transfer staging." }
        fun state(status: Int, detail: String = "", bytes: Long = 0, total: Long = -1):Boolean {
            job.put("status",status).put("detail",detail).put("bytes",bytes).put("total",total)
            return store.mutateActive(jobId,id.toString()){job}
        }
        var phase="foreground"
        return try {
            setForegroundAsync(foreground(job.optString("title"))).get()
            val initialBytes=GoStageFiles.partialBytes(stage)
            val savedTotal=GoStageFiles.expectedTotal(stage)
            val initialTotal=savedTotal.takeIf{it>0}?:job.optLong("total",-1L).takeUnless{it==10000L}?:-1L
            check(active() && state(RUNNING,"",initialBytes,initialTotal)) { "Transfer cancelled." }
            // Recover a completed publication before making any network request.
            val recovered=GoMediaExportJournal.recover(applicationContext,store,jobId){!active()}
            if(recovered!=null) {
                check(active()){"Transfer cancelled."}
                job.put("title",recovered.name).put("uri",recovered.uri.toString()).put("mime",recovered.mime)
                check(state(COMPLETE,"",recovered.bytes,recovered.bytes)){"Transfer cancelled."}
                runCatching{completedNotification(job,recovered.name,recovered.bytes,recovered.uri,recovered.mime)}
                stage.deleteRecursively()
                android.util.Log.i("AVTransfer","Recovered committed media export")
                return Result.success()
            }
            var last = 0L
            val progress: (Long,Long) -> Unit = { bytes,total ->
                if (System.currentTimeMillis() - last >= 1200) {
                    last = System.currentTimeMillis(); check(state(RUNNING,"",bytes,total)) { "Transfer cancelled." }
                    val info=foreground(job.optString("mediaTitle",job.optString("title")),bytes,total)
                    applicationContext.getSystemService(NotificationManager::class.java).notify(info.notificationId, info.notification)
                }
            }
            GoFolderDestination.checkAccess(applicationContext,job.optString("downloadTree"))
            if(!GoFolderDestination.cleanup(applicationContext,store,jobId))throw GoFolderFailure()
            phase="transfer"
            val sessionKey=job.optString("sessionId")
            var session=AVPublicSession.find(sessionKey)
            if(sessionKey.isNotBlank() && session==null) {
                val original=job.optString("source")
                if(AVHls.canRefreshDirect(original,job.optString("url"),job.optString("format"),job.optString("referrer"))) {
                    val item=AVHls.inspect(original)
                    check(GoMediaIntegrity.durationMatches(job.optLong("durationMs"),item.durationMs)){"Public media session expired. Reopen the post to resolve it again."}
                    session=item.sessionId?.let(AVPublicSession::find)
                    check(session!=null){"Public media session expired. Reopen the post to resolve it again."}
                    job.put("sessionId",item.sessionId)
                    check(store.mutateActive(jobId,id.toString()){job}){"Transfer cancelled."}
                } else {
                    val identity=AVSessionRecovery.identity(original,job.optString("canonicalSource"))
                        ?:error("Public media session expired. Reopen the post to resolve it again.")
                    check(job.optBoolean("singleNativeVideo") && job.optString("kind")=="Video" && !job.optBoolean("extractor")){"Public media session expired. Reopen the post to resolve it again."}
                    if(identity.startsWith("facebook-group:") || identity.startsWith("tiktok:"))
                        check(job.optLong("durationMs")>0){"Public media session expired. Reopen the post to resolve it again."}
                    val refreshed=AVEngine.inspect(applicationContext,original,EngineMode.NATIVE,forceRefresh=true)
                    val item=refreshed.items.singleOrNull()
                    check(AVSessionRecovery.identity(original,refreshed.canonicalSource)==identity &&
                        item!=null && item.kind=="Video" && !item.extractor &&
                        GoMediaIntegrity.durationMatches(job.optLong("durationMs"),item.durationMs)){"Public media session expired. Reopen the post to resolve it again."}
                    if(identity.startsWith("youtube:"))check(AVSessionRecovery.youtubeCompatible(
                        job.optInt("quality"),job.optLong("durationMs"),job.optString("format"),
                        job.optString("audioUrl").isNotBlank(),job.optBoolean("audioOnly"),item
                    )){"Public media session expired. Reopen the post to resolve it again."}
                    session=item.sessionId?.let(AVPublicSession::find)
                    check(session!=null){"Public media session expired. Reopen the post to resolve it again."}
                    job.put("url",item.url).put("sessionId",item.sessionId).put("referrer",item.referrer.orEmpty())
                        .put("format",item.format.orEmpty()).put("canonicalSource",refreshed.canonicalSource)
                        .put("audioUrl",item.audioUrl.orEmpty())
                    check(store.mutateActive(jobId,id.toString()){job}){"Transfer cancelled."}
                }
            }
            if(job.optString("format")=="page-image")session=AVPublicSession.create()
            val referrer=job.optString("referrer").takeIf { it.isNotBlank() }
            val audioUrl=job.optString("audioUrl")
            val separate=audioUrl.isNotBlank()
            val files = if(separate) {
                check(session!=null && !job.optBoolean("extractor") && job.optString("provider")=="YouTube"){"Public media session expired. Reopen the post to resolve it again."}
                check(AVYouTubeProvider.validStreamUrl(job.getString("url")) &&
                    AVYouTubeProvider.validStreamUrl(audioUrl) && job.getString("url")!=audioUrl){"Invalid separate media tracks."}
                val base=File(stage,"native-pair")
                if(job.optBoolean("audioOnly")) {
                    listOf(fetch(audioUrl,File(base,"audio"),progress,"audio/mp4",false,session,referrer,true))
                } else {
                    val video=fetch(job.getString("url"),File(base,"video"),{b,_->progress(b,-1)},"video/mp4",false,session,referrer,true)
                    val sound=fetch(audioUrl,File(base,"audio"),{b,t->progress(video.length()+b,if(t>0)video.length()+t else -1)},"audio/mp4",false,session,referrer,true)
                    val output=File(base,safeName(job.optString("mediaTitle")).take(160)+".mp4")
                    if(output.exists())check(output.delete()){"Could not reset mux staging."}
                    val merged=GoNativeMux.merge(video,sound,output,job.optInt("quality"),job.optLong("durationMs")){!active()}
                    android.util.Log.i("AVTransfer","Native separate-track mux complete")
                    listOf(merged)
                }
            } else if(job.optString("format")=="hls-ts") {
                listOf(AVHls.download(job.getString("url"),stage,session?:AVPublicSession.create(),referrer,
                    AVPreferences.connections(applicationContext),{!active()},progress,rateLimit))
            } else if (job.optBoolean("extractor")) {
                val ordinaryVideo=job.optString("kind")=="Video" && !job.optBoolean("audioOnly") && job.optString("format").isBlank()
                val nativePlan=if(ordinaryVideo && job.optBoolean("preferNativeTransfer"))
                    AVEngine.nativeTransferPlan(applicationContext,job.getString("url"),job.optInt("quality")) else null
                val resolved=nativePlan?.url?:job.optString("resolvedUrl").takeIf{ordinaryVideo && job.optInt("quality")==0}.orEmpty()
                val fast=if(resolved.isNotBlank()) {
                    val attempt=File(stage,"native-attempt").apply{check(mkdirs() || isDirectory)}
                    try {
                        check(active()){ "Transfer cancelled." }
                        val file=fetch(resolved,attempt,progress,"video/mp4")
                        GoMediaIntegrity.verify(file,false,nativePlan?.height?:job.optInt("quality"),job.optLong("durationMs"),true)
                        val named=File(attempt,safeName(job.optString("mediaTitle"))+".mp4")
                        if(file!=named){check(!named.exists() && file.renameTo(named)){"Could not finalize native transfer"}}
                        named
                    } catch(e:Exception){
                        connection?.disconnect()
                        if(!active() || GoTransferControl.retry(e,runAttemptCount)) throw e
                        attempt.deleteRecursively()
                        if(!active() || !AVEnginePolicy.mayFallback(e) || AVFailure.message(e)=="Not enough free storage on your device.")throw e
                        android.util.Log.i("AVEngine","Native transfer fallback: "+AVFailure.diagnostic(e))
                        null
                    }
                } else null
                if(fast!=null) {
                    job.put("engine","yt-dlp + AV Transfer")
                    listOf(fast)
                } else {
                    check(active()){ "Transfer cancelled." }
                    AVEngine.download(applicationContext,job.getString("url"),job.optString("format"),stage,processId,progress,job.optBoolean("audioOnly"),job.optInt("quality"),rateLimit)
                }
            } else listOf(fetch(job.getString("url"),stage,progress,when(job.optString("kind")) {"Video"->if(job.optString("format")=="webm") "video/webm" else "video/mp4";"Image","Thumbnail"->"image/*";else->null},session=session,referrer=referrer,sameOrigin=job.optString("provider")=="YouTube"))
            phase="validate"
            android.util.Log.i("AVEngine","Transfer payload files="+files.size+" bytes="+files.sumOf{it.length()})
            check(files.size == 1) { "Expected one media file; source returned " + files.size + "." }
            check(active()) { "Transfer cancelled." }
            val downloaded = files.single()
            val file=if(job.optBoolean("audioOnly") && !job.optBoolean("extractor") && !separate) GoAudio.extract(downloaded){!active()} else downloaded
            if(job.optString("kind")=="Subtitle") {
                check(file.extension.equals("vtt",true) && file.inputStream().bufferedReader().use { it.readLine()?.trimStart('\uFEFF')?.startsWith("WEBVTT")==true }){"Invalid subtitle file."}
            }
            if(job.optString("kind") in setOf("Thumbnail","Image")) {
                val opts=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                android.graphics.BitmapFactory.decodeFile(file.absolutePath,opts)
                check(opts.outWidth>0 && opts.outHeight>0 && opts.outWidth.toLong()*opts.outHeight<=100_000_000L){"Unexpected media type."}
            }
            val mime = when {
                job.optBoolean("audioOnly") -> "audio/mp4"
                file.extension.equals("vtt",true) -> "text/vtt"
                job.optString("format")=="hls-ts" -> "video/mp2t"
                else -> mimeFor(file.name)
            }
            if(job.optString("kind")=="Video" || job.optBoolean("audioOnly")) {
                GoMediaIntegrity.verify(file,job.optBoolean("audioOnly"),job.optInt("quality"),job.optLong("durationMs"),job.optString("provider")=="YouTube" || GoMediaFormats.selector(job.optString("format"))!=null)
            }
            check(active()){"Transfer cancelled."}
            phase="publish"
            val tree=job.optString("downloadTree")
            val uri=if(tree.isBlank())publish(file,mime) else GoFolderDestination.publish(applicationContext,tree,file,safeName(file.name),mime,
                onAllocated={check(store.recordSaf(jobId,it)){"Transfer cancelled."}},
                cancelled={!active()})
            fun discard() {
                if(tree.isNotBlank())GoFolderDestination.cleanup(applicationContext,store,jobId)
                // Once MediaStore has published the file, preserve it even if a pause/remove races
                // with the final database commit. The journal can reconcile a resumed job.
                else if(Build.VERSION.SDK_INT>=29 && store.read(jobId)==null)
                    GoMediaExportJournal.cleanupAbandoned(applicationContext,store,jobId)
            }
            if(!active()){discard();error("Transfer cancelled.")}
            val exportedName=if(tree.isBlank())GoMediaExportJournal.displayName(applicationContext,uri).ifBlank{file.name}
                else runCatching{GoFolderDestination.displayName(applicationContext,uri)}.getOrNull().orEmpty().ifBlank{file.name}
            job.put("title",exportedName).put("uri",uri.toString()).put("mime",mime)
            if(!state(COMPLETE,job.optString("detail"),file.length(),file.length())) {
                discard();error("Transfer cancelled.")
            }
            runCatching { GoSupportUsage.completed(applicationContext) }
            runCatching { completedNotification(job,exportedName,file.length(),uri,mime) }.onFailure { android.util.Log.w("AVEngine","Completion notification unavailable") }
            stage.deleteRecursively()
            Result.success()
        } catch (e: LinkageError) {
            android.util.Log.e("AVEngine","Transfer runtime linkage failure",e)
            val owned=active()
            val marked=owned && state(FAILED,"The selected engine could not start on this device.")
            if(marked) failedNotice(job)
            if(marked) {GoMediaExportJournal.cleanupAbandoned(applicationContext,store,jobId);stage.deleteRecursively()}
            Result.failure()
        } catch (e: Exception) {
            val detail = e.javaClass.simpleName
            var cleanupStage=false
            if (active()) {
                val reason=AVFailure.message(e)
                if(phase=="transfer" && GoTransferControl.retry(e,runAttemptCount)) {
                    GoFolderDestination.cleanup(applicationContext,store,jobId)
                    if(state(WAITING,"Temporary network failure. Retrying transfer.",
                            GoStageFiles.partialBytes(stage),GoStageFiles.expectedTotal(stage).takeIf{it>0}
                                ?:job.optLong("total",-1L).takeUnless{it==10000L}?:-1L))return Result.retry()
                    return Result.failure()
                }
                android.util.Log.w("AVEngine","Transfer failed phase="+phase+" type="+e.javaClass.simpleName+" / "+reason)
                // Fixed internal diagnostics only, no URLs or extractor stderr.
                if(phase=="validate" || phase=="publish") android.util.Log.w("AVEngine","Validation/export diagnostic: "+detail)
                cleanupStage=state(FAILED,reason)
                if(cleanupStage) failedNotice(job)
            }
            GoFolderDestination.cleanup(applicationContext,store,jobId)
            if(cleanupStage) {GoMediaExportJournal.cleanupAbandoned(applicationContext,store,jobId);stage.deleteRecursively()}
            Result.failure()
        } finally {
            connection?.disconnect()
            // Snapshot after the writer has closed its file, not while buffers are still in flight.
            runCatching { store.mutatePaused(jobId,id.toString()) {
                val retained=GoStageFiles.partialBytes(stage)
                it.put("bytes",retained).put("total",GoStageFiles.expectedTotal(stage))
            } }
        }
    }

    override fun onStopped() {
        connection?.disconnect()
        runCatching { store.mutateActive(jobId,id.toString()) {
            it.put("status",WAITING).put("bytes",GoStageFiles.partialBytes(GoStageFiles.root(applicationContext,jobId)))
                .put("detail","Transfer stopped or waiting to restart.")
        } }
        runCatching { com.yausername.youtubedl_android.YoutubeDL.destroyProcessById(processId) }
        // Repository cleanup waits for the worker lock; onStopped must not delete active files.
        super.onStopped()
    }

    private fun notificationBytes(bytes:Long):String = android.text.format.Formatter.formatShortFileSize(applicationContext,bytes.coerceAtLeast(0))
    private fun foreground(title: String, bytes:Long=0L,total:Long=-1L): ForegroundInfo {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("av_transfers","AV Engine transfers",NotificationManager.IMPORTANCE_LOW))
        }
        val n = NotificationCompat.Builder(ctx,"av_transfers")
                        .setSmallIcon(R.drawable.ic_av_notification).setContentTitle(GoNoticeText.title(title,"", "Downbound Go").take(90))
            .setContentText(if(total>0 && total!=10000L) notificationBytes(bytes)+" / "+notificationBytes(total) else if(total==10000L) (bytes/100).toString()+"%" else if(bytes>0) notificationBytes(bytes)+" downloaded" else trText(ctx,"Preparing download"))
            .setSubText("Downbound Go").setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setGroup("downbound.active").setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(android.app.PendingIntent.getActivity(ctx,0,Intent(ctx,MainActivity::class.java),android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",GoCancelReceiver.intent(ctx,jobId,id.toString()))
            .setProgress(100,if(total>0) ((bytes.toDouble()/total)*100).toInt().coerceIn(0,100) else 0,total<=0).build()
        val nid = (id.hashCode() and Int.MAX_VALUE).coerceAtLeast(1)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(nid,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(nid,n)
    }

    private fun failedNotice(job:JSONObject) {
        if(job.optBoolean("quickShare")) GoInstantNotice.post(applicationContext,jobId,id,job.optString("provider"),
            trText(applicationContext,job.optString("detail")),true,job.optString("engine"))
    }

    private fun completedNotification(job:JSONObject,fileName:String,size:Long,uri:Uri,mime:String) {
        GoCompletionNotice.post(applicationContext,jobId,job,fileName,size,mime)
    }

    private fun fetch(input: String, stage: File, progress: (Long,Long)->Unit, expectedMime:String?=null, segmented:Boolean=true, session:AVPublicSession?=null,referrer:String?=null,sameOrigin:Boolean=false): File {
        check(stage.mkdirs() || stage.isDirectory) { "Could not prepare transfer staging." }
        var saved=GoHttpResume.read(stage,expectedMime)
        var offset=saved?.first?.length()?:0L
        var restartCount=0
        while (true) {
            var url=input
            var conn:HttpURLConnection?=null
            var redirects=0
            var restartRequest=false
            while (redirects<=6) {
                check(active())
                AVNetworkPolicy.requirePublic(url)
                val next=URL(url).openConnection() as HttpURLConnection
                conn=next
                connection=next
                next.instanceFollowRedirects=false
                next.connectTimeout=20000
                next.readTimeout=30000
                next.setRequestProperty("User-Agent","Downbound/0.2 (Android)")
                next.setRequestProperty("Accept-Encoding","identity")
                if(saved!=null && offset>0 && GoHttpResume.matchesResource(saved!!.second,url)) {
                    next.setRequestProperty("Range","bytes=$offset-")
                    next.setRequestProperty("If-Range",saved!!.second.validator.value)
                }
                session?.prepare(next,referrer)
                val code=next.responseCode
                session?.receive(next)
                if(code in 300..399) {
                    val location=next.getHeaderField("Location")?:throw IOException("Redirect without location")
                    val redirected=try {
                        if(sameOrigin) AVMediaRedirect.next(url,location) else URL(URL(url),location).toString()
                    } finally {next.disconnect()}
                    url=redirected
                    conn=null
                    if(!AVEngine.valid(url))throw AVUnsafeUrl()
                    redirects++
                    continue
                }
                if(code !in setOf(200,206) && !(saved!=null && code==416)) {
                    next.disconnect()
                    throw AVPublicHttpException(code)
                }
                val encoding=next.contentEncoding
                if(!encoding.isNullOrBlank() && !encoding.equals("identity",true)) {
                    next.disconnect()
                    throw IOException("Unexpected media type.")
                }
                val contentLength=next.getHeaderField("Content-Length")?.toLongOrNull()?:-1L
                val matchingResource=saved?.second?.let { GoHttpResume.matchesResource(it,url) } == true
                val mode=GoHttpResume.responseMode(
                    if(matchingResource)offset else 0L,saved?.second?.total?:-1L,saved?.second?.validator,code,
                    next.getHeaderField("Content-Range"),next.getHeaderField("ETag"),
                    next.getHeaderField("Last-Modified"),encoding,contentLength
                )
                if(mode==GoHttpResponseMode.RESTART) {
                    next.disconnect()
                    if(restartCount>=1)throw IOException("The source returned an invalid byte range.")
                    restartCount++
                    GoHttpResume.discard(stage)
                    saved=null
                    offset=0
                    conn=null
                    restartRequest=true
                    break
                }
                if(code !in setOf(200,206)) {
                    next.disconnect()
                    throw AVPublicHttpException(code)
                }
                if(mode==GoHttpResponseMode.APPEND && saved==null) {
                    next.disconnect()
                    throw IOException("Unexpected partial response.")
                }
                break
            }
            val response=conn
            if(response==null) {
                if(restartRequest)continue
                throw IOException("Too many redirects.")
            }
            val code=response.responseCode
            val contentLength=response.getHeaderField("Content-Length")?.toLongOrNull()?:-1L
            val matchingResource=saved?.second?.let { GoHttpResume.matchesResource(it,url) } == true
            val responseMode=GoHttpResume.responseMode(
                if(matchingResource)offset else 0L,saved?.second?.total?:-1L,saved?.second?.validator,code,
                response.getHeaderField("Content-Range"),response.getHeaderField("ETag"),
                response.getHeaderField("Last-Modified"),response.contentEncoding,contentLength
            )
            if(responseMode==GoHttpResponseMode.RESTART || code !in setOf(200,206)) {
                response.disconnect()
                if(code !in setOf(200,206) && !(saved!=null && code==416)) throw AVPublicHttpException(code)
                if(restartCount>=1)throw IOException("The source returned an invalid byte range.")
                restartCount++
                GoHttpResume.discard(stage)
                saved=null
                offset=0
                continue
            }
            if(responseMode==GoHttpResponseMode.FULL && saved!=null) {
                GoHttpResume.discard(stage)
                saved=null
                offset=0L
            }
            val mime=response.contentType?.substringBefore(';')?.lowercase().orEmpty()
            require(mime !in setOf("text/html","application/xhtml+xml")) { "This is a web page, not a downloadable file." }
            if(expectedMime!=null) require(
                if(expectedMime=="image/*") mime in setOf("image/jpeg","image/png","image/webp","image/gif","image/avif","image/heif","image/heic","image/bmp")
                else mime==expectedMime
            ) { "Unexpected media type." }
            if(saved!=null) require(saved!!.second.mime==mime) { "Unexpected media type." }
            val headerName=response.getHeaderField("Content-Disposition")?.let {
                Regex("filename\\s*=\\s*\"?([^\";]+)",RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)
            }
            var name=saved?.second?.fileName ?: safeName(headerName ?: Uri.parse(url).lastPathSegment ?: "download")
            if(!name.contains('.'))MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let{name+="."+it}
            if(expectedMime=="video/mp4" && !name.endsWith(".mp4",true))name+=".mp4"
            if(expectedMime=="video/webm" && !name.endsWith(".webm",true))name+=".webm"
            if(expectedMime=="audio/mp4" && !name.endsWith(".m4a",true))name+=".m4a"
            if(expectedMime=="image/*") {
                val ext=MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                if(!ext.isNullOrBlank() && !name.endsWith(".$ext",true))name=safeName(name.substringBeforeLast('.',name))+"."+ext
            }
            val file=File(stage,name)
            val image=expectedMime=="image/*"
            val limit=if(store.read(jobId)?.optString("kind")=="Thumbnail")25L*1024*1024 else 100L*1024*1024
            val total=if(responseMode==GoHttpResponseMode.APPEND) saved!!.second.total else contentLength
            val remaining=if(responseMode==GoHttpResponseMode.APPEND) (total-offset).coerceAtLeast(0) else total
            if(remaining>0)check(remaining<=stage.usableSpace){"Not enough free storage."}
            if(image && total>0)require(total<=limit){"Image exceeds size limit."}

            val responseValidator=GoHttpResume.validator(response.getHeaderField("ETag"),response.getHeaderField("Last-Modified"))
            if(responseMode==GoHttpResponseMode.FULL && saved==null && responseValidator!=null && total>0) {
                GoHttpResume.write(stage,GoHttpResumeState(responseValidator,total,mime,name,GoHttpResume.resourceKey(url)))
            }
            val etag=response.getHeaderField("ETag")
            val countConnections=AVSegments.adaptiveCount(total,AVPreferences.connections(applicationContext))
            if(responseMode==GoHttpResponseMode.FULL && saved==null && rateLimit==0 && !image && segmented &&
                AVSegments.eligible(total,etag,response.getHeaderField("Accept-Ranges"),response.contentEncoding,countConnections)) {
                response.disconnect()
                try {
                    AVSegments.transfer(file,total,etag!!,countConnections,open={
                        AVNetworkPolicy.requirePublic(url)
                        (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout=12000
                            readTimeout=12000
                            setRequestProperty("User-Agent","Downbound/0.2 (Android)")
                            setRequestProperty("Accept-Encoding","identity")
                            session?.prepare(this,referrer)
                        }
                    },stopped={!active()},progress=progress)
                    android.util.Log.i("AVTransfer","Segmented transfer complete: "+total+" bytes")
                    GoHttpResume.discard(stage)
                    return file
                } catch(e:Exception) {
                    file.delete()
                    GoHttpResume.discard(stage)
                    if(!active() || !AVEnginePolicy.mayFallback(e)) throw e
                    android.util.Log.i("AVTransfer","Range transfer failed; restarting a single stream")
                    return fetch(input,stage,progress,expectedMime,false,session,referrer,sameOrigin)
                }
            }
            val part=File(stage,GoHttpResume.PART_NAME)
            val append=responseMode==GoHttpResponseMode.APPEND
            val start=if(append)offset else 0L
            if(append)android.util.Log.i("AVTransfer","Validated HTTP resume: status=206 offset="+start+" total="+total)
            if(!append && part.exists() && !part.delete())throw IOException("Could not reset partial media.")
            var count=start
            val pacer=GoRatePacer(rateLimit,{!active()})
            try {
                response.inputStream.use { inputStream ->
                    java.io.FileOutputStream(part,append).buffered().use { out ->
                        val buffer=ByteArray(128*1024)
                        while(true) {
                            if(!active() || Thread.currentThread().isInterrupted)throw java.util.concurrent.CancellationException("Transfer cancelled")
                            val n=inputStream.read(buffer)
                            if(n<0)break
                            if(total>=0 && n.toLong()>total-count)throw IOException("Source exceeded declared transfer size.")
                            if(image)check(count+n<=limit){"Image exceeds size limit."}
                            pacer.consume(n)
                            out.write(buffer,0,n)
                            count+=n
                            progress(count,total)
                        }
                    }
                }
            } finally {
                response.disconnect()
                connection=null
            }
            if(total>=0 && total!=count)throw java.io.EOFException("Incomplete transfer.")
            check(count>start){"Server returned an empty file."}
            if(file.exists() && !file.delete())throw IOException("Could not replace staging media.")
            if(!part.renameTo(file))throw IOException("Could not finalize downloaded media.")
            GoHttpResume.discard(stage)
            return file
        }
    }

    private fun publish(file: File, mime: String): Uri =
        GoDownloadDestination.publish(applicationContext,file,safeName(file.name),mime,legacyId=id.toString(),
            onAllocated={uri->
                if(Build.VERSION.SDK_INT>=29)check(store.recordMedia(jobId,id.toString(),GoExportRecord(uri.toString(),file.length(),mime))){"Transfer cancelled."}
            },onPrepared={uri,sha->
                check(store.recordMedia(jobId,id.toString(),GoExportRecord(uri.toString(),file.length(),mime,sha))){"Transfer cancelled."}
            },cancelled={!active()})

    private fun safeName(name: String) = name.replace(Regex("[\\\\/\\p{Cntrl}:*?\"<>|]"),"_")
        .trim().trim('.').take(180).ifBlank { "download" }
    private fun mimeFor(name: String) = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(name.substringAfterLast('.',"").lowercase()) ?: "application/octet-stream"
}
