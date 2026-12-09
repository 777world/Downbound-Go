package com.downbound.mobile

import android.content.Context
import androidx.work.*
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read

/** Official stable or explicitly selected nightly releases. Verify release digest before execution. */
internal object AVYtdlpUpdates {
    const val BUNDLED="2026.12.06"
    internal const val BUNDLE_HASH="72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d"
    private val lock=ReentrantReadWriteLock(true)
    private val versionPattern=Regex("""\d{4}\.\d{2}\.\d{2}""")
    private val nightlyPattern=Regex("""\d{4}\.\d{2}\.\d{2}\.\d{6}""")
    private val hashPattern=Regex("[a-f0-9]{64}")
    fun isNightly(version:String)=nightlyPattern.matches(version)
    fun validVersion(version:String)=versionPattern.matches(version)||isNightly(version)
    fun candidateAllowed(tag:String,nightly:Boolean)=tag>=BUNDLED && (if(nightly)isNightly(tag) else versionPattern.matches(tag))
    fun shouldInstall(tag:String,installed:String,nightly:Boolean):Boolean {
        if(!candidateAllowed(tag,nightly) || !validVersion(installed))return false
        return if(!nightly && isNightly(installed))true else tag>installed
    }
    private fun prefs(c:Context)=c.getSharedPreferences("av_runtime",0)
    private fun binary(c:Context)=File(c.noBackupFilesDir,"youtubedl-android/yt-dlp/yt-dlp")
    fun version(c:Context)=prefs(c).getString("installed_version",BUNDLED) ?: BUNDLED
    fun status(c:Context)=prefs(c).getString("update_status","Ready to check") ?: "Ready to check"
    fun <T> withRuntime(block:()->T):T=lock.read { block() }
    fun newer(candidate:String,installed:String)=versionPattern.matches(candidate) && versionPattern.matches(installed) && candidate>installed
    fun sha(file:File):String {
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;md.update(b,0,n)} }
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun installedValid(c:Context):Boolean = committedValid(c,binary(c))
    private fun committedValid(c:Context,f:File):Boolean {
        val p=prefs(c);val v=version(c)
        val expected=p.getString("installed_digest",BUNDLE_HASH).orEmpty()
        return f.isFile && f.length() in 100000L..20000000L && validVersion(v) &&
            v>=BUNDLED && hashPattern.matches(expected) && (v!=BUNDLED || expected==BUNDLE_HASH) &&
            runCatching { sha(f)==expected }.getOrDefault(false)
    }
    fun recoverCommitted(c:Context) {
        val target=binary(c)
        if(committedValid(c,target))return
        val previous=File(target.parentFile,"yt-dlp.previous")
        if(committedValid(c,previous)) {
            check(!target.exists() || target.delete()){"Could not recover verified extractor"}
            check(previous.renameTo(target)){"Could not recover verified extractor"}
        }
    }
    private fun fetch(url:String,max:Int):ByteArray {
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(60)
        fun remaining():Int {
            val millis=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime())
            check(millis>0){"Update request timed out"}
            return millis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        var current=URL(url)
        repeat(5) {
            require(current.protocol=="https" && current.userInfo==null && current.port in listOf(-1,443) &&
                current.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")) { "Unexpected update host" }
            val conn=AVNetworkPolicy.openConnection(current.toString()).apply {
                connectTimeout=minOf(8000,remaining());readTimeout=minOf(12000,remaining());instanceFollowRedirects=false
                setRequestProperty("User-Agent","Downbound-Go-Updater")
                setRequestProperty("Accept","application/vnd.github+json")
            }
            try {
                val code=conn.responseCode
                if(code in 300..399) { current=URL(current,conn.getHeaderField("Location") ?: error("Missing redirect"));return@repeat }
                check(code==200) { "Update server HTTP "+code }
                return conn.inputStream.use { input ->
                    val out=java.io.ByteArrayOutputStream();val b=ByteArray(65536)
                    while(true){remaining();val n=input.read(b);if(n<0)break;check(out.size()+n<=max){"Update exceeds size limit"};out.write(b,0,n)}
                    out.toByteArray()
                }
            } finally {conn.disconnect()}
        }
        error("Too many update redirects")
    }
    @Synchronized fun check(c:Context):String {
        val p=prefs(c)
        fun save(s:String):String {p.edit().putString("update_status",s).putLong("last_check",System.currentTimeMillis()).apply();return s}
        var step="release lookup"
        return try {
            val nightly=AVGoSettings.nightly(c)
            val repo=if(nightly)"yt-dlp/yt-dlp-nightly-builds" else "yt-dlp/yt-dlp"
            val release=JSONObject(String(fetch("https://api.github.com/repos/"+repo+"/releases/latest",1024*1024),Charsets.UTF_8))
            val tag=release.getString("tag_name")
            check(candidateAllowed(tag,nightly) && !release.optBoolean("draft") && !release.optBoolean("prerelease"))
            if(!shouldInstall(tag,version(c),nightly)) return save("Up to date: "+version(c))
            step="release metadata validation"
            val assets=release.getJSONArray("assets")
            val asset=(0 until assets.length()).map { assets.getJSONObject(it) }.single { it.getString("name")=="yt-dlp" }
            val expected=asset.optString("digest").removePrefix("sha256:")
            check(hashPattern.matches(expected)) { "Missing release digest" }
            val url="https://github.com/$repo/releases/download/$tag/yt-dlp"
            check(asset.getString("browser_download_url")==url)
            val size=asset.getLong("size");check(size in 100000L..20000000L)
            step="asset download"
            val data=fetch(url,20000000);check(data.size.toLong()==size)
            val target=binary(c);target.parentFile?.mkdirs()
            val candidate=File(target.parentFile,"yt-dlp.candidate")
            try {
                step="asset integrity validation"
                candidate.outputStream().use { it.write(data);it.fd.sync() }
                check(sha(candidate)==expected){"Update checksum mismatch"}
                java.util.zip.ZipFile(candidate).use { zip ->
                    check(zip.getEntry("__main__.py")!=null && zip.getEntry("yt_dlp/version.py")!=null)
                    val e=zip.getEntry("yt_dlp/version.py");check(e.size in 1L..16384L)
                    val v=zip.getInputStream(e).bufferedReader().use { it.readText() }
                    check(v.contains("__version__ = '$tag'") || v.contains("__version__ = \"$tag\""))
                }
                val write=lock.writeLock()
                if(!write.tryLock()) return save("Update available; waiting for active downloads")
                try {
                    if(nightly!=AVGoSettings.nightly(c))return save("Update channel changed. Check again.")
                    step="runtime initialization"
                    AVEngine.initialize(c)
                    val backup=File(target.parentFile,"yt-dlp.previous")
                    target.copyTo(backup,overwrite=true)
                    try {
                        step="runtime installation and validation"
                        check(candidate.renameTo(target)){"Could not install update"}
                        val reported=YoutubeDL.execute(YoutubeDLRequest(emptyList<String>()).addOption("--version")).out.trim()
                        check(reported==tag){"Update runtime validation failed"}
                        check(p.edit().putString("installed_version",tag).putString("installed_digest",expected).commit())
                        backup.delete()
                        AVEngine.clearExtractionCaches()
                    } catch(e:Exception) {
                        check(backup.renameTo(target)){"Could not restore previous engine"}
                        throw e
                    }
                } finally {write.unlock()}
            } finally {candidate.delete()}
            save("Updated to "+tag)
        } catch(e:Exception) {
            android.util.Log.w("AVYtdlpUpdates","Update failed at "+step+" ("+e.javaClass.simpleName+")")
            save("Update failed: "+step+". Installed engine retained if recovery succeeded.")
        }
    }
    private val repairGate=Any()
    fun onExtractionFailure(c:Context,error:Throwable):Unit = synchronized(repairGate) {
        if(!AVGoSettings.autoUpdate(c) || !AVEnginePolicy.mayFallback(error))return
        val diagnostic=AVFailure.diagnostic(error)
        if(diagnostic !in setOf("youtube-js","JSONException","format-unavailable") &&
            !error.message.orEmpty().startsWith("No downloadable media was found"))return
        val p=prefs(c);val now=System.currentTimeMillis()
        val last=maxOf(p.getLong("last_check",0),p.getLong("last_repair_request",0))
        if(last>0 && now-last in 0 until TimeUnit.MINUTES.toMillis(30))return
        if(!p.edit().putLong("last_repair_request",now).commit()){
            android.util.Log.w("AVYtdlpUpdates","Could not persist repair cooldown");return
        }
        val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        try {
            WorkManager.getInstance(c).enqueueUniqueWork("ytdlp-foreground",ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<AVYtdlpUpdateWorker>().setConstraints(network).build())
        } catch(e:Exception) {
            android.util.Log.w("AVYtdlpUpdates","Repair check scheduling failed: "+e.javaClass.simpleName)
        }
    }
    fun schedule(c:Context) {
        val wm=WorkManager.getInstance(c)
        if(!AVGoSettings.autoUpdate(c)) {
            wm.cancelUniqueWork("ytdlp-periodic");wm.cancelUniqueWork("ytdlp-foreground");return
        }
        val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        wm.enqueueUniquePeriodicWork("ytdlp-periodic",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<AVYtdlpUpdateWorker>(6,TimeUnit.HOURS).setConstraints(network).build())
        if(System.currentTimeMillis()-prefs(c).getLong("last_check",0)>30*60*1000)
            wm.enqueueUniqueWork("ytdlp-foreground",ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<AVYtdlpUpdateWorker>().setConstraints(network).build())
    }
}
class AVYtdlpUpdateWorker(c:Context,p:WorkerParameters):Worker(c,p) {
    override fun doWork():Result {
        if(AVGoSettings.autoUpdate(applicationContext)) AVYtdlpUpdates.check(applicationContext)
        return Result.success()
    }
}