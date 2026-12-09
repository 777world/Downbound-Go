package com.downbound.mobile

import androidx.core.content.edit

import android.content.Context
import org.jsoup.Jsoup
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL

enum class EngineMode { AUTO, NATIVE, YTDLP }
object AVPreferences {
    private fun prefs(c: Context) = c.getSharedPreferences("downbound_preferences", Context.MODE_PRIVATE)
    fun mode(c: Context) = runCatching { EngineMode.valueOf(prefs(c).getString("engine_mode",AVEnginePolicy.defaultMode.name)!!) }.getOrDefault(AVEnginePolicy.defaultMode)
    fun setMode(c: Context,m: EngineMode) { prefs(c).edit { putString("engine_mode",m.name) } }
    fun connections(c: Context) = prefs(c).getInt("connections",8).coerceIn(1,60)
    fun setConnections(c: Context,n:Int) { prefs(c).edit { putInt("connections",n.coerceIn(1,60)) } }
    fun quick(c: Context) = prefs(c).getBoolean("quick_single",false)
    fun setQuick(c: Context,v:Boolean) { prefs(c).edit { putBoolean("quick_single",v) } }
}

object AVPublicProvider {
    // Only explicitly published media, no cookies, login bypass or hidden traffic capture.
    fun inspect(url: String, context: Context? = null): AVAnalysis {
        val started=System.nanoTime()
        val session=AVPublicSession.create()
        val (received,firstDoc)=session.page(url,started)
        if(AVPublicAccess.facebookAliasLogin(firstDoc,received)) throw AVSourceUnavailable()
        val canonicalAlias=AVPublicAccess.canonicalFacebookAlias(firstDoc,received)
        val instagram=classifyLink(url)?.provider=="Instagram"
        val canonicalInstagram=if(instagram && AVInstagramLink.isAlias(url)) AVInstagramLink.normalize(received) else null
        if(instagram && AVInstagramLink.isAlias(url) && (canonicalInstagram==null || AVInstagramLink.id(canonicalInstagram)==null))
            error("Instagram share link did not resolve to a specific post.")
        val (current,doc)=if(canonicalAlias!=null) session.page(canonicalAlias,started,received)
            else if(canonicalInstagram!=null && canonicalInstagram!=received) session.page(canonicalInstagram,started,received)
            else received to firstDoc
        if(instagram && AVInstagramLink.id(url)!=null && !AVInstagramLink.samePost(url,current)) throw AVSourceUnavailable()
        if(instagram && canonicalInstagram!=null && !AVInstagramLink.samePost(canonicalInstagram,current)) throw AVSourceUnavailable()
        val requestedProvider=classifyLink(url)?.provider
        val finalProvider=classifyLink(current)?.provider
        if(requestedProvider!="Direct link" && requestedProvider!=finalProvider) error("No explicit downloadable media was published by this page.")
        AVPostIdentity.requireConsistent(url,current)
        val provider=classifyLink(current)?.provider.orEmpty()
        android.util.Log.i("AVEngine","Public page received: "+provider+" elapsed_ms="+((System.nanoTime()-started)/1000000))
        if(provider=="Direct link") {
            val result=AVWebsite.parse(doc,current) ?: error("No explicit downloadable media was published by this page.")
            return validate(result.copy(source=url),started,session,current)
        }
        if(provider=="YouTube"){
            val result=AVYouTubeProvider.parse(doc,current,android.os.Build.VERSION.SDK_INT>=28)?:error("YouTube requires yt-dlp for this link.")
            val item=result.items.single()
            val audio=item.audioUrl
            if(audio==null)return validate(result.copy(source=url),started,session,current)
            val track=AVMedia(item.title,audio,"Audio",false,format="mp4")
            // Both track probes share one deadline; neither is exposed as a separate UI item.
            val validated=validate(result.copy(source=url,items=listOf(item,track)),started,session,current)
            check(validated.items.size==2){"Incomplete separate media tracks."}
            return validated.copy(items=listOf(validated.items[0].copy(audioUrl=validated.items[1].url)))
        }
        AVPostParser.parse(doc,current)?.let { return validate(it.copy(source=url), started,session,current) }
        if(provider=="X") {
            AVXProvider.parse(doc,current)?.let { return validate(it.copy(source=url),started,session,current) }
            val xid=AVXProvider.id(current)
            if(xid!=null) {
                val routes=linkedMapOf("syndication" to AVXSyndication.url(xid),
                    "embed" to ("https://platform.twitter.com/embed/Tweet.html?id="+xid))
                for(route in AVNativeRoutes.order(context,"X",url,routes.keys.toList())) {
                    publicRoute(context,"X",url,route,session,routes.getValue(route),started,current) {
                        AVXProvider.parse(it,current)?.copy(source=url)
                    }?.let{return it}
                }
            }
        }
        if(provider=="Facebook") {
            val parsed=if(AVPostIdentity.facebookGroupPost(current)!=null) AVFacebookGroupProvider.parse(doc,current)
                else AVFacebookProvider.parse(doc,current)
            parsed?.let { return validate(it.copy(source=url),started,session,current) }
        }
        if(provider=="Instagram" && AVInstagramLink.id(current)!=null) {
            val canonical=AVInstagramLink.normalize(current)
            val routes=linkedMapOf("captioned_embed" to (canonical+"embed/captioned/"),"embed" to (canonical+"embed/"))
            for(route in AVNativeRoutes.order(context,"Instagram",url,routes.keys.toList())){
                publicRoute(context,"Instagram",url,route,session,routes.getValue(route),started,canonical) { page ->
                    if(AVPostParser.instagramBlocked(page,canonical))throw AVSourceUnavailable()
                    AVPostParser.parse(page,canonical)?.copy(source=url)
                }?.let{return it}
            }
        }
        val title=doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null } ?: doc.title().ifBlank { "Media" }
        val desc=doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
        val thumb=doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { AVEngine.valid(it) }
        val media=linkedMapOf<String,AVMedia>()
        val canonical=doc.selectFirst("link[rel=canonical]")?.absUrl("href")?.ifBlank { null }
            ?: doc.selectFirst("meta[property=og:url]")?.absUrl("content")
        val exactPage=canonical?.let { AVPostIdentity.samePage(current,it) }==true
        fun add(raw:String,kind:String) {
            val u=runCatching { URL(URL(current),raw).toString() }.getOrNull() ?: return
            if(!AVEngine.valid(u) || media.size>=50 || !exactPage) return
            val host=java.net.URI(u).host.orEmpty().lowercase()
            val trusted=when(provider) {
                "Facebook" -> listOf("fbcdn.net","facebook.com")
                "X" -> listOf("twimg.com")
                "Instagram" -> listOf("cdninstagram.com","fbcdn.net")
                "TikTok" -> listOf("tiktokcdn.com","tiktokcdn-us.com","tiktokv.com","tiktok.com")
                "Quora" -> listOf("quoracdn.net","quora.com")
                else -> emptyList()
            }
            if(trusted.none { host==it || host.endsWith("."+it) }) return
            // Preserve the supported container from discovery through validation and transfer.
            val format=if(kind=="Video")AVWebsite.videoFormat(u)?:return else null
            if(format=="hls-ts")return
            media.putIfAbsent(u,AVMedia(title,u,kind,false,if(kind=="Image") u else thumb,format=format))
        }
        doc.select("meta[property=og:video:secure_url],meta[property=og:video:url],meta[property=og:video]").forEach { add(it.attr("content"),"Video") }
        fun walk(v:Any?, depth:Int=0) {
            if(depth>12) return
            when(v) {
                is JSONObject -> {
                    val type=v.optString("@type")
                    val content=v.optString("contentUrl")
                    if(content.isNotBlank() && type=="VideoObject") add(content,"Video")
                    if(content.isNotBlank() && type=="ImageObject") add(content,"Image")
                    v.keys().forEach { walk(v.opt(it),depth+1) }
                }
                is JSONArray -> (0 until minOf(v.length(),100)).forEach { walk(v.opt(it),depth+1) }
            }
        }
        if(classifyLink(current)?.requiresExtractor != true) doc.select("script[type=application/ld+json]").forEach { runCatching { walk(org.json.JSONTokener(it.data()).nextValue()) } }
        if(provider=="Quora" && exactPage) {
            doc.select("video[src],video source[src]").forEach { add(it.absUrl("src"),"Video") }
        }
        if(media.isEmpty() && provider=="Facebook" && AVFacebookProvider.id(current)!=null) {
            val canonical=current
            val plugin="https://www.facebook.com/plugins/video.php?href="+java.net.URLEncoder.encode(canonical,"UTF-8")+"&show_text=false"
            val fbId=AVFacebookProvider.id(current)!!
            // Public legacy player embeds contain exact-ID VideoConfig when available.
            // Only use after the requested public page was checked; access denials stop resolution.
            val routes=linkedMapOf("legacy_embed" to AVFacebookProvider.publicEmbed(fbId),"embed" to plugin)
            val reel="https://www.facebook.com/reel/"+fbId+"/"
            if(java.net.URI(current).path.trimEnd('/')!=java.net.URI(reel).path.trimEnd('/')) routes["reel"]=reel
            for(route in AVNativeRoutes.order(context,"Facebook",url,routes.keys.toList())) {
                publicRoute(context,"Facebook",url,route,session,routes.getValue(route),started,current) {
                    AVFacebookProvider.parse(it,current)?.copy(source=url)
                }?.let{return it}
            }
        }
        require(media.isNotEmpty()) { "No explicit downloadable media was published by this page." }
        return validate(AVAnalysis(title,media.values.toList(),desc,emptyList(),source=url,engine="AV Engine"), started,session,current)
    }
    /** Observe only completed public route results, never learn from cancellation, denial or server outages. */
    private fun publicRoute(context:Context?,provider:String,source:String,route:String,session:AVPublicSession,
                            address:String,started:Long,referrer:String,parse:(org.jsoup.nodes.Document)->AVAnalysis?):AVAnalysis? {
        val began=System.nanoTime()
        var outcome="miss"
        var learn=true
        try {
            val page=AVOptionalPublicView.read({status->
                outcome="http-"+status
                if(status in 500..599)learn=false
            }){session.page(address,started,referrer).second}
            val result=page?.let(parse)?:return null
            val validated=validate(result,started,session,referrer)
            outcome="success"
            return validated
        } catch(e:Exception) {
            outcome=AVFailure.diagnostic(e)
            learn=AVEnginePolicy.learnFailure(e)
            throw e
        } catch(e:Error) {
            learn=false
            outcome="runtime-error"
            throw e
        } finally {
            val elapsed=(System.nanoTime()-began)/1000000
            if(learn)AVNativeRoutes.record(context,provider,source,route,outcome=="success",elapsed)
            android.util.Log.i("AVEngine","Native route provider="+provider+" route="+route+" outcome="+outcome+" elapsed_ms="+elapsed)
        }
    }
    // Browser candidates are tested in a fresh public session, without exporting WebView cookies.
    internal fun validateBrowser(result:AVAnalysis):AVAnalysis =
        validate(result,System.nanoTime(),AVPublicSession.create(),result.source)
    // Check actual media bytes rather than presenting a blocked CDN URL as resolved.
    private fun validate(result:AVAnalysis,started:Long,session:AVPublicSession,referrer:String):AVAnalysis {
        val remaining=(9000-((System.nanoTime()-started)/1000000)).toInt()
        require(remaining>0) { "Public media validation timed out." }
        require(result.items.isNotEmpty()){"No explicit downloadable media was published by this page."}
        val pool=java.util.concurrent.Executors.newFixedThreadPool(minOf(4,result.items.size))
        try {
            val checks=result.items.map { item -> java.util.concurrent.Callable {
                if(item.format=="hls-ts") {
                    val stream=AVHls.inspect(item.url,session,referrer)
                    return@Callable item.copy(durationMs=stream.durationMs)
                }
                AVCandidateSelection.choose(listOf(item.url)+item.alternatives) { url ->
                    var current=url
                    repeat(4) {
                    if(Thread.currentThread().isInterrupted)throw InterruptedException("Media probe cancelled")
                    AVNetworkPolicy.requirePublic(current)
                    val left=(9000-((System.nanoTime()-started)/1000000)).toInt()
                    if(left<=0) throw java.net.SocketTimeoutException("Public media validation timed out.")
                    val conn=AVNetworkPolicy.openConnection(current)
                    try {
                        conn.instanceFollowRedirects=false
                        conn.connectTimeout=minOf(left,2500)
                        conn.readTimeout=minOf(left,2500)
                        session.prepare(conn,referrer)
                        conn.setRequestProperty("Range","bytes=0-31")
                        val status=conn.responseCode
                        session.receive(conn)
                        if(status in setOf(301,302,303,307,308)) {
                            current=AVMediaRedirect.next(current,conn.getHeaderField("Location"))
                            return@repeat
                        }
                        if(status in listOf(401,403,404,410,429,451) || status in 500..599) throw AVPublicHttpException(status)
                        if(status !in listOf(200,206)) return@choose AVCandidateSelection.Outcome.BROKEN
                        val expected=AVProbeResponse.expectedBytes(status,conn.getHeaderField("Content-Range"),
                            conn.getHeaderField("Content-Encoding"),conn.contentLengthLong)
                            ?:return@choose AVCandidateSelection.Outcome.BROKEN
                        val mime=conn.contentType?.substringBefore(';')?.lowercase().orEmpty()
                        val bytes=ByteArray(32)
                        val count=conn.inputStream.use { input ->
                            var n=0
                            while(n<expected) {
                                if(Thread.currentThread().isInterrupted)throw InterruptedException("Media probe cancelled")
                                if((System.nanoTime()-started)/1000000>=9000)throw java.net.SocketTimeoutException("Public media validation timed out.")
                                val read=input.read(bytes,n,expected-n);if(read<=0)break;n+=read
                            }
                            n
                        }
                        return@choose if(count==expected && AVCandidateSelection.matches(item.kind,mime,bytes,count,item.format)) AVCandidateSelection.Outcome.VALID
                        else AVCandidateSelection.Outcome.BROKEN
                    } finally { conn.disconnect() }
                    }
                    AVCandidateSelection.Outcome.BROKEN
                }?.let{item.copy(url=it)}
            } }
            val futures=pool.invokeAll(checks,remaining.toLong(),java.util.concurrent.TimeUnit.MILLISECONDS)
            val validationTimedOut=futures.any{it.isCancelled}
            val failures=mutableListOf<Throwable>()
            val urls=futures.map { future ->
                if(future.isCancelled) null else try {future.get()} catch(e:java.util.concurrent.ExecutionException) {
                    val cause=e.cause
                    if(cause is Error)throw cause
                    if(cause is InterruptedException || cause is java.util.concurrent.CancellationException)throw java.util.concurrent.CancellationException("Media validation cancelled")
                    if(!AVEnginePolicy.mayFallback(e))throw e
                    e.cause?.let{failures.add(it)}
                    null
                }
            }
            val generic=classifyLink(result.source)?.provider=="Direct link"
            if(validationTimedOut && (!generic || urls.all{it==null}))throw java.net.SocketTimeoutException("Public media validation timed out.")
            if(urls.all{it==null} && failures.isNotEmpty()) {
                // Preserve the actual HLS/transport error instead of hiding it as generic validation failure.
                throw (failures.first() as? Exception ?: IllegalArgumentException("The published media could not be validated."))
            }
            if(!generic)require(urls.all { it!=null }){"The published media could not be accessed for direct transfer."}
            val validated=result.items.mapIndexedNotNull { index,item ->
                urls[index]?.let{it.copy(sessionId=session.id,referrer=referrer,alternatives=emptyList())}
            }
            require(validated.isNotEmpty()){"The published media could not be validated."}
            return result.copy(canonicalSource=AVShareHandoff.canonical(result.source,referrer),items=validated)
        } finally { pool.shutdownNow() }
    }
}
