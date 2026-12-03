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
        val xid=AVXProvider.id(url)
        // X's public embed page is a supported public view; it is not an authenticated API.
        if(xid!=null) {
            val routes=linkedMapOf("syndication" to AVXSyndication.url(xid),
                "embed" to ("https://platform.twitter.com/embed/Tweet.html?id="+xid))
            val order=AVNativeRoutes.order(context,"X",routes.keys.toList())
            for(route in order) {
                val began=System.nanoTime()
                var success=false
                try {
                    val data=AVOptionalPublicView.read { session.page(routes.getValue(route),started,url).second }
                    if(data!=null) AVXProvider.parse(data,url)?.let {
                        val resolved=validate(it,started,session,url)
                        success=true
                        return resolved
                    }
                } finally { AVNativeRoutes.record(context,"X",route,success,(System.nanoTime()-began)/1000000) }
            }
        }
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
        val requestedFacebookId=AVFacebookProvider.id(url)
        if(requestedFacebookId!=null && requestedFacebookId!=AVFacebookProvider.id(current)) error("No explicit downloadable media was published by this page.")
        val provider=classifyLink(current)?.provider.orEmpty()
        android.util.Log.i("AVEngine","Public page received: "+provider+" elapsed_ms="+((System.nanoTime()-started)/1000000))
        if(provider=="Direct link") {
            val result=AVWebsite.parse(doc,current) ?: error("No explicit downloadable media was published by this page.")
            return validate(result.copy(source=url),started,session,current)
        }
        AVPostParser.parse(doc,current)?.let { return validate(it.copy(source=url), started,session,current) }
        if(provider=="X") {
            AVXProvider.parse(doc,current)?.let { return validate(it.copy(source=url),started,session,current) }
        }
        if(provider=="Facebook") {
            AVFacebookProvider.parse(doc,current)?.let { return validate(it.copy(source=url),started,session,current) }
        }
        val uri=java.net.URI(current)
        if(provider=="Instagram" && AVInstagramLink.id(current)!=null) {
            val canonical=AVInstagramLink.normalize(current)
            val embed=AVOptionalPublicView.read { session.page(canonical+"embed/captioned/",started,canonical).second }
            if(embed!=null) {
                AVPostParser.parse(embed,canonical)?.let { return validate(it.copy(source=url),started,session,canonical) }
                // A declared access/copyright restriction is not an invitation to try another view.
                if(AVPostParser.instagramBlocked(embed,canonical)) throw AVSourceUnavailable()
            }
            val plain=AVOptionalPublicView.read { session.page(canonical+"embed/",started,canonical).second }
            if(plain!=null) {
                if(AVPostParser.instagramBlocked(plain,canonical)) throw AVSourceUnavailable()
                AVPostParser.parse(plain,canonical)?.let { return validate(it.copy(source=url),started,session,canonical) }
            }
        }
        val title=doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null } ?: doc.title().ifBlank { "Media" }
        val desc=doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
        val thumb=doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf { AVEngine.valid(it) }
        val media=linkedMapOf<String,AVMedia>()
        val canonical=doc.selectFirst("link[rel=canonical]")?.absUrl("href")?.ifBlank { null }
            ?: doc.selectFirst("meta[property=og:url]")?.absUrl("content")
        val exactPage=canonical?.let { runCatching {
            val a=java.net.URI(it); val b=java.net.URI(current)
            a.host?.removePrefix("www.")==b.host?.removePrefix("www.") && a.path.trimEnd('/')==b.path.trimEnd('/')
        }.getOrDefault(false) }==true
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
            for(route in AVNativeRoutes.order(context,"Facebook",routes.keys.toList())) {
                val began=System.nanoTime()
                var success=false
                try {
                    val page=AVOptionalPublicView.read { session.page(routes.getValue(route),started,current).second }
                    if(page!=null) AVFacebookProvider.parse(page,current)?.let {
                        val resolved=validate(it.copy(source=url),started,session,current)
                        success=true
                        return resolved
                    }
                } finally { AVNativeRoutes.record(context,"Facebook",route,success,(System.nanoTime()-began)/1000000) }
            }
        }
        require(media.isNotEmpty()) { "No explicit downloadable media was published by this page." }
        return validate(AVAnalysis(title,media.values.toList(),desc,emptyList(),source=url,engine="AV Engine"), started,session,current)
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
                        if(status in listOf(401,403,404,410,429,451)) throw AVPublicHttpException(status)
                        if(status !in listOf(200,206)) return@choose AVCandidateSelection.Outcome.BROKEN
                        val mime=conn.contentType?.substringBefore(';')?.lowercase().orEmpty()
                        val bytes=ByteArray(32)
                        val count=conn.inputStream.use { input ->
                            var n=0
                            while(n<bytes.size) {val read=input.read(bytes,n,bytes.size-n);if(read<=0)break;n+=read}
                            n
                        }
                        return@choose if(AVCandidateSelection.matches(item.kind,mime,bytes,count,item.format)) AVCandidateSelection.Outcome.VALID
                        else AVCandidateSelection.Outcome.BROKEN
                    } catch(e:Exception) {
                        if(!AVEnginePolicy.mayFallback(e) || e is java.net.SocketTimeoutException)throw e
                        return@choose AVCandidateSelection.Outcome.BROKEN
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
                    if(e.cause is AVSourceUnavailable) throw AVSourceUnavailable()
                    if(e.cause is AVUnsafeUrl) throw AVUnsafeUrl()
                    if(e.cause is InterruptedException || e.cause is java.util.concurrent.CancellationException)throw java.util.concurrent.CancellationException("Media validation cancelled")
                    if(e.cause is AVPublicHttpException && !AVEnginePolicy.mayFallback(e))throw e
                    if(e.cause is java.net.SocketTimeoutException)throw e.cause!!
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
