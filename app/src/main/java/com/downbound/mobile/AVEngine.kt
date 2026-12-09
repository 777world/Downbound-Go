package com.downbound.mobile

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.ffmpeg.FFmpeg
import org.json.JSONObject
import java.net.URI

data class AVMedia(val title: String, val url: String, val kind: String, val extractor: Boolean,
                   val thumbnail: String? = null, val format: String? = null, val resolvedUrl: String? = null, val sessionId: String? = null, val referrer: String? = null, val alternatives: List<String> = emptyList(), val audioOnly:Boolean=false, val quality:Int=0, val durationMs:Long=0,val preferNativeTransfer:Boolean=false,val audioUrl:String?=null)
data class AVAnalysis(val title: String, val items: List<AVMedia>, val description: String, val tags: List<String>, val source: String = "", val engine: String = "yt-dlp", val creator: String = "", val date: String = "", val canonicalSource: String = "", val qualities:List<Int> = emptyList(),val subtitles:List<GoSubtitle> = emptyList(),val formats:List<GoMediaFormat> = emptyList())

object AVEngine {
    private val extractionGate=com.downbound.mobile.core.media.ExtractionGate()
    private fun network(context:Context):Long?=context.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork?.networkHandle
    private data class Cached(val value:AVAnalysis,val timestamp:Long)
    private val cache=object:LinkedHashMap<String,Cached>(16,0.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,Cached>?): Boolean = size>16
    }
    private fun cacheGet(key:String):AVAnalysis? = synchronized(cache) {
        cache[key]?.takeIf { android.os.SystemClock.elapsedRealtime()-it.timestamp<180_000 && it.value.items.all { m -> m.sessionId==null || AVPublicSession.find(m.sessionId)!=null } }?.value
    }
    private fun cachePut(key:String,value:AVAnalysis):AVAnalysis {
        synchronized(cache) { cache[key]=Cached(value,android.os.SystemClock.elapsedRealtime()) }
        return value
    }
    private data class Extracted(val json:String,val at:Long,val version:String,val network:Long)
    private val extractionPlans=object:LinkedHashMap<String,Extracted>(8,0.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Extracted>?)=size>8
    }
    private fun rememberPlan(context:Context,url:String,node:JSONObject,version:String,sourceNetwork:Long?) {
        val json=node.toString()
        val rejection=when {
            json.length>2_000_000 -> "size"
            !AVYtdlpPlan.eligible(node) -> "policy"
            version!=AVYtdlpUpdates.version(context) -> "version"
            sourceNetwork==null || sourceNetwork!=network(context) -> "network"
            else -> null
        }
        android.util.Log.i("AVEngine","Metadata plan "+(rejection?:"retained")+" chars="+json.length)
        if(rejection!=null || sourceNetwork==null)return
        synchronized(extractionPlans) {
            extractionPlans[planKey(url)]=Extracted(json,android.os.SystemClock.elapsedRealtime(),version,sourceNetwork)
        }
    }
    internal fun clearExtractionCaches(){
        synchronized(cache){cache.clear()}
        synchronized(extractionPlans){extractionPlans.clear()}
    }
    private fun planKey(url:String)=GoOutputOptions.videoKey(url)?:url
    private fun takePlan(context:Context,url:String):String? = synchronized(extractionPlans) {
        extractionPlans[planKey(url)]?.takeIf { android.os.SystemClock.elapsedRealtime()-it.at<180000 &&
            it.version==AVYtdlpUpdates.version(context) && it.network==network(context) }?.json
    }
    internal fun nativeTransferPlan(context:Context,url:String,quality:Int):AVHybridPlan.Direct? {
        val raw=takePlan(context,url)?:return null
        return runCatching{AVHybridPlan.select(JSONObject(raw),quality)}.getOrNull()
    }
    @Volatile private var initialized=false
    private val webLink = Regex("https://[^\\s<>\"\\u200B]+", RegexOption.IGNORE_CASE)
    fun normalize(text: String): String = AVInstagramLink.normalize(
        TorrentInput.findMagnet(text) ?: AVSharedLink.select(listOf(text)) ?: webLink.find(text.trim())?.value?.trimEnd('.', ',', ')', ']', '}') ?: text.trim()
    )
    fun valid(url: String): Boolean = AVNetworkPolicy.valid(url)

    @Volatile private var ffmpegReady=false
    @Synchronized
    fun initialize(context: Context) {
        if(initialized) return
        val started=android.os.SystemClock.elapsedRealtime()
        val app=context.applicationContext
        val base=java.io.File(app.noBackupFilesDir,"youtubedl-android")
        val python=java.io.File(base,"packages/python")
        val bin=java.io.File(app.applicationInfo.nativeLibraryDir)
        GoRuntime.stage(app,"prepare")
        for(name in listOf("libpython.so","libpython.zip.so","libqjs.so")) {
            check(java.io.File(bin,name).isFile){"Extractor runtime missing: "+name}
        }
        val repaired=GoRuntime.prepare(app,python,bin)
        GoRuntime.stage(app,"library-init")
        YoutubeDL.init(app)
        val prefs=app.getSharedPreferences("av_runtime",0)
        AVYtdlpUpdates.recoverCommitted(app)
        val validInstall=AVYtdlpUpdates.installedValid(app)
        if(!validInstall) {
            val dir=java.io.File(base,"yt-dlp")
            check(dir.exists() || dir.mkdirs())
            val temp=java.io.File(dir,"yt-dlp.new")
            val target=java.io.File(dir,"yt-dlp")
            try {
                app.resources.openRawResource(R.raw.ytdlp).use { input -> temp.outputStream().use { input.copyTo(it);it.fd.sync() } }
                val digest=AVYtdlpUpdates.sha(temp)
                check(digest==AVYtdlpUpdates.BUNDLE_HASH) { "Extractor integrity check failed." }
                check(temp.renameTo(target)) { "Extractor installation failed." }
                check(prefs.edit().putString("bundle_revision",AVYtdlpUpdates.BUNDLED).putString("installed_version",AVYtdlpUpdates.BUNDLED).putString("installed_digest",digest).commit())
            } finally {temp.delete()}
        }
        // Reuse successful probes only for unchanged, digest-verified installations.
        // A new APK, runtime repair, update, OS change or previous startup failure forces a full check.
        val verified=!repaired && validInstall && GoRuntime.verified(app)
        if(!verified) {
            GoRuntime.stage(app,"python-probe")
            GoRuntime.probe(app,python,bin)
            GoRuntime.stage(app,"yt-dlp-version")
            val reported=try {
                YoutubeDL.execute(YoutubeDLRequest(emptyList<String>()).addOption("--version"),"runtime-check").out.trim()
            } finally {runCatching{YoutubeDL.destroyProcessById("runtime-check")}}
            check(reported==AVYtdlpUpdates.version(app)){"Extractor runtime version mismatch."}
            GoRuntime.markVerified(app)
        }
        initialized=true
        GoRuntime.stage(app,"ready")
        android.util.Log.i("AVEngine","yt-dlp runtime ready version="+AVYtdlpUpdates.version(app)+" reused_health="+verified+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-started))
    }
    @Synchronized
    private fun initializeFFmpeg(context:Context) {
        if(!ffmpegReady){FFmpeg.init(context.applicationContext);ffmpegReady=true}
    }

    fun warm(context:Context) {
        if(initialized)return
        runCatching { AVYtdlpUpdates.withRuntime { initialize(context.applicationContext) } }
    }

    private fun request(context:Context,url: String) = YoutubeDLRequest(url)
        .addOption("--ignore-config")
        .addOption("--socket-timeout", 10)
        .addOption("--retries", 1)
        .addOption("--extractor-retries", 1)
        .addOption("--retry-sleep","http:exp=1:2")
        .addOption("--cache-dir",java.io.File(context.cacheDir,"ytdlp-cache").absolutePath)

    fun inspect(context: Context, text: String, mode: EngineMode = AVPreferences.mode(context), prior:AVAnalysis?=null, forceRefresh:Boolean=false, stage: (String)->Unit = {}): AVAnalysis {
        val url = normalize(text)
        require(valid(url)) { "Enter a valid HTTPS URL." }
        val begin=android.os.SystemClock.elapsedRealtime()
        AVNetworkPolicy.requirePublic(url)
        val checked=android.os.SystemClock.elapsedRealtime()
        val info = requireNotNull(classifyLink(url))
        val key=mode.name+"|"+planKey(url)
        return extractionGate.keyed(key) {
            val entered=android.os.SystemClock.elapsedRealtime()
            try { inspectResolved(context,url,info,mode,prior,forceRefresh,stage) }
            finally { android.util.Log.i("AVEngine","Inspect timing provider="+info.provider+" dns_ms="+(checked-begin)+
                " keyed_wait_ms="+(entered-checked)+" total_ms="+(android.os.SystemClock.elapsedRealtime()-begin)) }
        }
    }

    private fun inspectResolved(context:Context,url:String,info:LinkInfo,mode:EngineMode,prior:AVAnalysis?,forceRefresh:Boolean,stage:(String)->Unit):AVAnalysis {
        val effectiveMode=AVEnginePolicy.effective(mode,info.provider)
        val routeVersion=AVYtdlpUpdates.version(context)
        val sourceNetwork=network(context)
        val cacheKey=routeVersion+"|"+sourceNetwork+"|"+effectiveMode.name+"|"+planKey(url)
        fun retain(result:AVAnalysis):AVAnalysis = if(sourceNetwork!=null && sourceNetwork==network(context) && routeVersion==AVYtdlpUpdates.version(context)) cachePut(cacheKey,result) else result
        if(!forceRefresh && sourceNetwork!=null) cacheGet(cacheKey)?.let { stage(it.engine); android.util.Log.i("AVEngine","Extraction cache hit "+info.provider); return if(info.provider=="YouTube")it.copy(source=url) else it }
        if(effectiveMode!=EngineMode.YTDLP && AVHls.isManifest(url)) {
            stage("AV Engine")
            try {
                val media=AVHls.inspect(url)
                return retain(AVAnalysis(media.title,listOf(media),"",emptyList(),url,"AV Engine"))
            } catch(e:Exception) {
                if(effectiveMode==EngineMode.NATIVE || !AVEnginePolicy.mayFallback(e))throw e
            }
        }
        if(effectiveMode!=EngineMode.YTDLP && !info.requiresExtractor && !AVHls.isManifest(url)) {
            val media=AVWebsite.confirmedFile(url)
            if(media!=null) {
                if(media.format=="hls-ts") {
                    try {
                        val inspected=AVHls.inspect(media.url)
                        return retain(AVAnalysis(media.title,listOf(inspected),"",emptyList(),url,"AV Engine"))
                    } catch(e:Exception) {
                        if(effectiveMode==EngineMode.NATIVE || !AVEnginePolicy.mayFallback(e))throw e
                    }
                } else return retain(AVAnalysis(media.title,listOf(media),"",emptyList(),url,"AV Engine"))
            }
        }
        val youtubeSingle=info.provider!="YouTube" || GoOutputOptions.videoKey(url)!=null
        if(!youtubeSingle && effectiveMode==EngineMode.NATIVE)error("YouTube requires yt-dlp for this link.")
        val nativeAllowed=youtubeSingle && effectiveMode!=EngineMode.YTDLP
        val nativeFirst=nativeAllowed && (effectiveMode==EngineMode.NATIVE ||
            !AVEnginePolicy.isNativeSocial(info.provider) || AVRouteLearner.nativeFirst(context,info.provider,url,routeVersion))
        android.util.Log.i("AVEngine","Routing "+info.provider+" native_first="+nativeFirst)
        fun attemptNative():AVAnalysis? {
            stage("AV Engine")
            val start=android.os.SystemClock.elapsedRealtime()
            var serviceStart=start
            val outcome=try { Result.success(extractionGate.admitted {
                serviceStart=android.os.SystemClock.elapsedRealtime();AVPublicProvider.inspect(url,context)
            }) } catch(e:Exception){Result.failure(e)}
            val failure=outcome.exceptionOrNull()
            if(failure!=null && !AVEnginePolicy.mayFallback(failure))throw failure
            if(failure==null || AVEnginePolicy.learnFailure(failure))
                AVRouteLearner.record(context,info.provider,url,routeVersion,"native",outcome.isSuccess,android.os.SystemClock.elapsedRealtime()-serviceStart)
            android.util.Log.i("AVEngine","Native "+info.provider+" success="+outcome.isSuccess+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-start))
            outcome.exceptionOrNull()?.let { android.util.Log.i("AVEngine", "Native resolution failed: "+it.javaClass.simpleName) }
            return outcome.getOrNull()
        }
        if(nativeFirst) {
            if(effectiveMode==EngineMode.NATIVE) {
                stage("AV Engine")
                val start=android.os.SystemClock.elapsedRealtime()
                try { return retain(extractionGate.admitted { AVPublicProvider.inspect(url,context) }) }
                finally { android.util.Log.i("AVEngine","Native-only "+info.provider+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-start)) }
            }
            attemptNative()?.let { return retain(it) }
        }
        stage("yt-dlp")
        val extractorUrl=GoOutputOptions.videoKey(url)?:AVShareHandoff.extractorInput(url,prior)
        val start=android.os.SystemClock.elapsedRealtime()
        var serviceStart=start
        try {
        val (response,extractedVersion)=extractionGate.admitted { AVYtdlpUpdates.withRuntime {
                serviceStart=android.os.SystemClock.elapsedRealtime()
                android.util.Log.i("AVEngine","Extractor admission wait_ms="+(serviceStart-start))
                try { initialize(context) }
                catch(e:InterruptedException){throw e}
                catch(e:Exception){throw GoRuntime.failure(context,e)}
                catch(e:LinkageError){throw GoRuntime.failure(context,e)}
                val req=request(context,extractorUrl).addOption("--dump-single-json").addOption("--skip-download").addOption("--playlist-end",30)
                    .addOption("-f","bv*+ba/b")
                if(info.provider=="YouTube" && !url.contains("playlist?")) req.addOption("--no-playlist")
                val processId="inspect-"+java.util.UUID.randomUUID().toString()
                val extractionStarted=android.os.SystemClock.elapsedRealtime()
                try { YoutubeDL.execute(req,processId).also {
                    android.util.Log.i("AVEngine","yt-dlp subprocess elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-extractionStarted))
                } to AVYtdlpUpdates.version(context) }
                finally { runCatching { YoutubeDL.destroyProcessById(processId) }.onFailure { android.util.Log.w("AVEngine","Extractor cleanup failed: "+it.javaClass.simpleName) } }
            } }
        val raw=response.out.trim()
        require(raw.length in 2..16_000_000){"Extractor metadata size invalid."}
        val result = JSONObject(raw)
        if(AVYtdlpPlan.restricted(result))throw AVSourceUnavailable()
        val title = result.optString("title", info.provider)
        val media = mutableListOf<AVMedia>()
        val entries = result.optJSONArray("entries")
        val nodes = GoOutputOptions.indexedEntries(result)
        nodes.forEach { (i, node) ->
            if (AVYtdlpPlan.restricted(node)) return@forEach
            val label = node.optString("title", title).take(160)
            val thumb = node.optString("thumbnail").takeIf { valid(it) }
            val ext = node.optString("ext").lowercase()
            val direct = node.optString("url")
            val headers=node.optJSONObject("http_headers")
            val safeHeaders=headers==null || headers.keys().asSequence().all { it.lowercase() in setOf("user-agent","accept","accept-language","sec-fetch-mode") }
            val resolved=direct.takeIf { mode!=EngineMode.YTDLP && info.provider!="YouTube" &&
                ext=="mp4" && node.optString("protocol")=="https" &&
                node.optString("vcodec").let { it.isNotBlank() && it!="none" } &&
                node.optString("acodec").let { it.isNotBlank() && it!="none" } &&
                node.optJSONArray("requested_formats")==null && !node.has("cookies") && safeHeaders && valid(it) }
            if (ext in setOf("jpg","jpeg","png","webp","gif") && valid(direct)) {
                media += AVMedia(label, direct, "Image", false, thumb)
            } else {
                val reported = node.optString("webpage_url").takeIf { valid(it) } ?: extractorUrl
                val page = if(info.provider=="Facebook" && entries==null) {
                    val expected=AVFacebookProvider.id(url)
                    val actual=node.optString("id")
                    require(expected==null || expected==actual) {"Extractor returned a different video."}
                    val reportedId=AVFacebookProvider.id(reported)
                    require(reportedId==null || reportedId==actual) {"Extractor returned a different video."}
                    // Reuse the input proven to work, not an extractor's mobile watch permalink.
                    extractorUrl
                } else reported
                if (entries == null || page != extractorUrl) {
                    if(entries==null) rememberPlan(context,page,node,extractedVersion,sourceNetwork)
                    val hybrid=effectiveMode==EngineMode.AUTO && entries==null
                    media += AVMedia(label, page, "Video", true, thumb,resolvedUrl=resolved,durationMs=(node.optDouble("duration",0.0).coerceIn(0.0,1e9)*1000).toLong(),preferNativeTransfer=hybrid)
                } else {
                    // Preserve the parent post and choose exactly this entry during download.
                    media += AVMedia(label, extractorUrl, "Video", true, thumb, "entry:" + (i + 1),resolved,
                        durationMs=(node.optDouble("duration",0.0).coerceIn(0.0,1e9)*1000).toLong())
                }
            }
        }
        if(media.isEmpty() && nodes.any{(_,n)->AVYtdlpPlan.restricted(n)})throw AVSourceUnavailable()
        require(media.isNotEmpty()) { "No downloadable media was found for this public link." }
        val tags = result.optJSONArray("tags")?.let { a -> (0 until minOf(a.length(),100)).map { a.optString(it) } } ?: emptyList()
        AVRouteLearner.record(context,info.provider,url,extractedVersion,"ytdlp",true,android.os.SystemClock.elapsedRealtime()-serviceStart)
        android.util.Log.i("AVEngine","yt-dlp extraction "+info.provider+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-start))
        return retain(AVAnalysis(title, media, result.optString("description").take(10000), tags, url, "yt-dlp", result.optString("uploader"), result.optString("upload_date"),qualities=if(entries==null) GoOutputOptions.heights(result) else emptyList(),subtitles=if(info.provider=="YouTube" && entries==null) GoOutputOptions.subtitles(result) else emptyList(),formats=if(entries==null)GoMediaFormats.parse(result) else emptyList()))
        } catch(e:Exception) {
            android.util.Log.w("AVEngine","yt-dlp diagnostic "+AVFailure.diagnostic(e))
            if(AVEnginePolicy.mayFallback(e)) {
                if(AVEnginePolicy.learnFailure(e))AVRouteLearner.record(context,info.provider,url,routeVersion,"ytdlp",false,android.os.SystemClock.elapsedRealtime()-serviceStart)
                if(effectiveMode==EngineMode.AUTO && info.requiresExtractor) AVYtdlpUpdates.onExtractionFailure(context,e)
                if(nativeAllowed && !nativeFirst) attemptNative()?.let { return retain(it) }
            }
            throw e
        }
    }

    fun download(context: Context, url: String, format: String?, directory: java.io.File, id: String,
                 progress: (Long, Long) -> Unit, audioOnly:Boolean=false,quality:Int=0,rateLimit:Int=0): List<java.io.File> {
        AVNetworkPolicy.requirePublic(url)
        val subtitle=GoOutputOptions.parseSubtitle(format.orEmpty())
        val exact=GoMediaFormats.selector(format.orEmpty())
        require(format?.startsWith("fmt:")!=true || exact!=null && !audioOnly){"Invalid media format selection."}
        val youtube=classifyLink(url)?.provider=="YouTube"
        require(subtitle==null || youtube)
        val bytesPerSecond=GoRateLimit.bytesPerSecond(rateLimit)
        val attempt=GoExtractorStage.start(directory)
        var output=attempt.fresh
        fun options(req:YoutubeDLRequest,target:java.io.File):YoutubeDLRequest {
            req.addOption("--ignore-config").addOption("--socket-timeout",10)
                .addOption("--retries",3).addOption("--fragment-retries",3).addOption("--extractor-retries",1)
                .addOption("--retry-sleep","http:exp=1:4").addOption("--retry-sleep","fragment:exp=1:4")
                .addOption("--cache-dir",java.io.File(context.cacheDir,"ytdlp-cache").absolutePath)
                .addOption("--no-mtime").addOption("--restrict-filenames")
                .addOption("--no-overwrites").addOption("--concurrent-fragments",if(bytesPerSecond>0)1 else AVPreferences.connections(context).coerceAtMost(8))
                .addOption("--abort-on-unavailable-fragment").addOption("-f",when {
                    subtitle!=null -> "bv*+ba/b"
                    audioOnly -> "ba/b"
                    exact!=null -> exact
                    GoOutputOptions.validQuality(quality) -> GoOutputOptions.selector(quality)
                    else -> "bv*+ba/b"
                })
                .addOption("-o",java.io.File(target,"%(title).120B-%(id)s.%(ext)s").absolutePath)
            if(bytesPerSecond>0)req.addOption("--limit-rate",bytesPerSecond.toString())
            if(audioOnly) req.addOption("-x").addOption("--audio-format","m4a")
            if(subtitle!=null) {
                req.addOption("--skip-download").addOption(if(subtitle.first)"--write-auto-subs" else "--write-subs")
                    .addOption("--sub-langs","^"+subtitle.second+"$").addOption("--sub-format","vtt")
            }
            if(format?.startsWith("entry:")==true) req.addOption("--yes-playlist").addOption("--playlist-items",format.removePrefix("entry:"))
            else req.addOption("--no-playlist")
            return req
        }
        AVYtdlpUpdates.withRuntime {
            initialize(context)
            if(subtitle==null)initializeFFmpeg(context)
            val begin=android.os.SystemClock.elapsedRealtime()
            // Reuse a fresh public plan only if it contains the exact requested stream.
            val cached=if(format.isNullOrEmpty() || subtitle!=null || exact!=null) takePlan(context,url) else null
            val plan=cached?.let { AVYtdlpPlan.forOutput(it,subtitle,if(exact!=null)format else null) }
            var reused=false
            if(plan!=null) {
                val snapshot=java.io.File.createTempFile("av-info-",".json",context.cacheDir)
                try {
                    snapshot.writeText(plan,Charsets.UTF_8)
                    val req=options(YoutubeDLRequest(emptyList<String>()).addOption("--load-info-json",snapshot.absolutePath),attempt.cached)
                    YoutubeDL.execute(req,id) { percent,_,_ -> if(percent in 0f..100f) progress((percent*100).toLong().coerceAtMost(9800L),10000L) }
                    reused=GoExtractorStage.completedFiles(attempt.cached,subtitle!=null,audioOnly).size==1
                    if(reused)output=attempt.cached
                } catch(e:com.yausername.youtubedl_android.YoutubeDL.CanceledException) { throw e }
                catch(e:InterruptedException) { throw e }
                catch(e:Exception) {
                    if(!AVEnginePolicy.mayFallback(e))throw e
                    android.util.Log.i("AVEngine","Cached extraction expired or incompatible")
                }
                finally { snapshot.delete() }
                if(!reused) {
                    synchronized(extractionPlans){if(extractionPlans[planKey(url)]?.json==cached)extractionPlans.remove(planKey(url))}
                    // Never reuse or erase another protocol or the fresh attempt directory.
                }
            }
            if(!reused) YoutubeDL.execute(options(YoutubeDLRequest(url),attempt.fresh),id) { percent,_,_ ->
                if(percent in 0f..100f) progress((percent*100).toLong().coerceAtMost(9800L),10000L)
            }
            android.util.Log.i("AVEngine","yt-dlp transfer reused_plan="+reused+" elapsed_ms="+(android.os.SystemClock.elapsedRealtime()-begin))
        }
        return GoExtractorStage.completedFiles(output,subtitle!=null,audioOnly)
    }
}
