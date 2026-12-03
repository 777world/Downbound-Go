package com.downbound.mobile

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.jsoup.nodes.Document

/** Public HTML media, independent of platform-specific resolvers. Never executes page scripts. */
internal object AVWebsite {
    private val fileExtensions=setOf("pdf","zip","7z","rar","apk","mp4","mov","webm","mkv","avi","mp3","m4a","wav","flac","jpg","jpeg","png","webp","gif","txt","csv","docx","xlsx","pptx","epub","bin")
    fun looksLikeFile(url:String):Boolean = runCatching {
        URI(url).path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase() in fileExtensions
    }.getOrDefault(false)

    fun isFileMime(raw:String?):Boolean {
        val mime=raw.orEmpty().substringBefore(';').trim().lowercase()
        return mime.startsWith("video/") || mime.startsWith("audio/") || mime.startsWith("image/") ||
            mime in setOf("application/pdf","application/zip","application/octet-stream","application/x-7z-compressed","application/vnd.android.package-archive")
    }

    /** Confirm direct media by response type, not merely the URL suffix. */
    fun confirmedFile(url:String):AVMedia? {
        var current=url
        val deadline=System.nanoTime()+3_000_000_000L
        repeat(4) {

            val remaining=((deadline-System.nanoTime())/1_000_000).toInt()
            if(remaining<=0)return null
            val c=AVNetworkPolicy.openConnection(current)
            try {
                c.requestMethod="HEAD";c.instanceFollowRedirects=false
                c.connectTimeout=remaining;c.readTimeout=remaining
                c.setRequestProperty("User-Agent",AVPublicSession.USER_AGENT)
                when(val status=c.responseCode) {
                    401,403,429,451 -> throw AVPublicHttpException(status)
                    in 300..399 -> current=URL(URL(current),c.getHeaderField("Location")?:return null).toString()
                    in 200..299 -> return mediaForType(url,current,c.contentType,c.getHeaderField("Content-Disposition"))
                    else -> return null
                }
            } catch(e:java.io.IOException) {return null}
            finally {c.disconnect()}
        }
        return null
    }
    fun mediaForType(original:String,current:String,rawMime:String?,disposition:String?):AVMedia? {
        val mime=rawMime.orEmpty().substringBefore(';').trim().lowercase()
        if(mime in setOf("text/html","application/xhtml+xml") || mime.isBlank())return null
        val title=URI(current).path.orEmpty().substringAfterLast('/').take(150).ifBlank{"Direct file"}
        val format=videoFormat(current,mime)
        if(format=="hls-ts" && mime in setOf("application/vnd.apple.mpegurl","application/x-mpegurl","audio/mpegurl"))return AVMedia(title,current,"Video",false,format=format)
        if(mime in setOf("video/mp4","video/webm"))return AVMedia(title,original,"Video",false,format=if(mime=="video/webm")"webm" else "mp4")
        if(mime in setOf("image/jpeg","image/png","image/webp","image/gif","image/avif","image/heif","image/heic","image/bmp"))return AVMedia(title,original,"Image",false)
        if(isFileMime(mime) || disposition?.startsWith("attachment",true)==true || looksLikeFile(current) && mime=="text/plain")
            return AVMedia(title,original,"File",false)
        return null
    }

    fun videoFormat(url:String,mime:String=""):String? {
        if(!AVEngine.valid(url)) return null
        val path=runCatching { URI(url).path.orEmpty().lowercase() }.getOrDefault("")
        val declared=mime.substringBefore(';').trim().lowercase()
        return when {
            path.endsWith(".m3u8") || declared in setOf("application/vnd.apple.mpegurl","application/x-mpegurl","audio/mpegurl") -> "hls-ts"
            declared=="video/webm" || path.endsWith(".webm") -> "webm"
            declared=="video/mp4" || path.endsWith(".mp4") -> "mp4"
            else -> null
        }
    }

    fun parse(doc:Document,source:String):AVAnalysis? {
        val title=doc.selectFirst("meta[property=og:title]")?.attr("content")?.ifBlank { null } ?: doc.title().ifBlank {"Website video"}
        val desc=doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
        val result=linkedMapOf<String,AVMedia>()
        fun candidate(raw:String,kind:String,thumb:String?=null,mime:String="",alternatives:List<String> = emptyList()) {
            if(raw.isBlank() || result.size>=20) return
            val url=runCatching { URI(source).resolve(raw).toString() }.getOrNull() ?: return
            if(!AVEngine.valid(url)) return
            val uri=URI(url)
            if(uri.port !in listOf(-1,443) || uri.host.isNullOrBlank()) return
            val fmt=videoFormat(url,mime) ?: return
            result.putIfAbsent(url,AVMedia(title,url,kind,false,thumb?.takeIf{AVEngine.valid(it)},format=fmt,
                alternatives=alternatives.filter { AVEngine.valid(it) && URI(it).port in listOf(-1,443) }.distinct().take(2)))
        }
        for(video in doc.select("video")) {
            if(video.attr("controlslist").split(Regex("\\s+")).any{it.equals("nodownload",true)}) continue
            val poster=video.absUrl("poster").ifBlank {null}
            val sources=(listOf(video.absUrl("src") to video.attr("type"),video.absUrl("data-src") to video.attr("type"))+
                video.select("source").flatMap { el -> listOf(el.absUrl("src") to el.attr("type"),el.absUrl("data-src") to el.attr("type")) })
                .filter { videoFormat(it.first,it.second)!=null }.distinct()
            val selected=sources.minByOrNull { when(videoFormat(it.first,it.second)) {"mp4"->0;"webm"->1;else->2} }
            selected?.let { (url,mime) ->
                val format=videoFormat(url,mime)
                candidate(url,"Video",poster,mime,sources.filter { it.first!=url && videoFormat(it.first,it.second)==format }.map{it.first})
            }
        }
        // A declared download restriction should not be circumvented by alternate metadata.
        if(doc.select("video").any{it.attr("controlslist").split(Regex("\\s+")).any{v->v.equals("nodownload",true)}} && result.isEmpty()) throw AVSourceUnavailable()
        if(result.isEmpty()) {
            val canonical=doc.selectFirst("meta[property=og:url]")?.absUrl("content")
            val exact=canonical.isNullOrBlank() || runCatching {
                val a=URI(canonical);val b=URI(source)
                a.host==b.host && a.path.trimEnd('/')==b.path.trimEnd('/')
            }.getOrDefault(false)
            if(exact) {
                val type=doc.selectFirst("meta[property=og:video:type]")?.attr("content").orEmpty()
                doc.select("meta[property=og:video:secure_url],meta[property=og:video:url],meta[property=og:video]").firstOrNull {
                    AVPageImages.resolve(source,it.attr("content"))?.let{u->videoFormat(u,type)}!=null
                }?.let{candidate(it.attr("content"),"Video",mime=type)}
                if(result.isEmpty()) for(script in doc.select("script[type=application/ld+json]").take(20)) {
                    val raw=script.data()
                    if(raw.length>256000)continue
                    val value=runCatching{org.json.JSONTokener(raw).nextValue()}.getOrNull()
                    val root=value as? org.json.JSONObject?:continue
                    val obj=root.optJSONObject("mainEntity")?:root
                    val types=obj.opt("@type")
                    val videoType=types=="VideoObject" || types is org.json.JSONArray && (0 until minOf(types.length(),10)).any{types.optString(it)=="VideoObject"}
                    if(!videoType || obj.optBoolean("isAccessibleForFree",true)==false)continue
                    val page=obj.optString("url")
                    if(page.isNotBlank() && AVPageImages.resolve(source,page)?.substringBefore('#')!=source.substringBefore('#'))continue
                    val thumbnail=obj.optString("thumbnailUrl").takeIf{AVEngine.valid(it)}
                    candidate(obj.optString("contentUrl"),"Video",thumbnail,obj.optString("encodingFormat"))
                }
            }
        }
        if(result.isEmpty())return null
        return AVAnalysis(title,result.values.toList(),desc,emptyList(),source,"AV Engine")
    }
}
