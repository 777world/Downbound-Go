package com.downbound.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.nodes.Document
import java.net.URI

/** Only exact-post, explicitly published progressive media from Facebook's public pages. */
internal object AVFacebookProvider {
    fun id(url:String):String? {
        val u=runCatching { URI(url) }.getOrNull() ?: return null
        if(classifyLink(url)?.provider!="Facebook") return null
        val path=u.path.orEmpty()
        val parts=path.trim('/').split('/')
        val marker=parts.indexOfLast { it in setOf("videos","reel","reels") }
        val numeric=Regex("[0-9]{1,20}")
        val fromPath=if(marker>=0) parts.lastOrNull()?.takeIf { parts.lastIndex>marker && it.matches(numeric) } else null
        val fromQuery=if(path.trimEnd('/') in setOf("/watch","/video.php","/video/video.php")) {
            u.rawQuery.orEmpty().split("&").firstOrNull { it.startsWith("v=") }?.substringAfter("=")?.takeIf { it.matches(numeric) }
        } else null
        return fromPath ?: fromQuery
    }
    fun publicEmbed(id:String):String {
        require(id.matches(Regex("[0-9]{1,20}")))
        return "https://www.facebook.com/video/embed?video_id="+id
    }
    fun parse(doc:Document,source:String):AVAnalysis? {
        val key=id(source) ?: return null
        var count=0
        var blocked=false
        fun restricted(v:JSONObject):Boolean =
            v.optBoolean("is_private") || v.optBoolean("is_age_restricted") ||
            v.optBoolean("is_geo_blocked") || v.optBoolean("has_drm") ||
            v.optBoolean("is_protected") || v.optBoolean("is_live_stream") || v.optBoolean("is_live_streaming") || !v.optBoolean("is_playable",true) ||
            !v.optBoolean("can_download",true)
        val matches=mutableListOf<JSONObject>()
        fun visit(v:Any?,depth:Int=0) {
            if(depth>36 || ++count>70000) return
            when(v) {
                is JSONObject -> {
                    if(listOf("id","video_id","videoId").any { v.optString(it)==key }) {
                        if(restricted(v)) blocked=true
                        // Legacy VideoConfig associates videoData with an exact enclosing video_id.
                        // Current public reel pages can nest the progressive URLs in this exact-ID delivery object.
                        v.optJSONObject("videoDeliveryLegacyFields")?.let { legacy ->
                            val childIds=listOf("id","video_id","videoId").map{legacy.optString(it)}.filter{it.isNotBlank()}
                            if(childIds.all{it==key}) {
                                if(restricted(legacy)) blocked=true
                                matches.add(legacy)
                            }
                        }
                        val data=v.opt("videoData")
                        val nested=when(data) {
                            is JSONObject -> listOf(data)
                            is JSONArray -> (0 until minOf(data.length(),32)).mapNotNull { data.optJSONObject(it) }
                            else -> emptyList()
                        }
                        for(entry in nested) {
                            val childIds=listOf("id","video_id","videoId").map { entry.optString(it) }.filter { it.isNotBlank() }
                            if(childIds.any { it!=key }) continue
                            if(restricted(entry)) blocked=true
                            matches.add(entry)
                        }
                        matches.add(v)
                    }
                    v.keys().forEach { visit(v.opt(it),depth+1) }
                }
                is JSONArray -> (0 until minOf(v.length(),2000)).forEach { visit(v.opt(it),depth+1) }
            }
        }
        doc.select("script[type=application/json],script[type=application/ld+json]").forEach {
            val raw=it.data()
            if(raw.length<=4*1024*1024 && raw.contains(key)) runCatching { visit(JSONTokener(raw).nextValue()) }
        }
        // Older public pages deliver inert JSON to these JavaScript functions.
        // Decode JSON only; never execute the script.
        doc.select("script:not([type]),script[type=text/javascript]").forEach { script ->
            val raw=script.data()
            if(raw.length<=4*1024*1024 && raw.contains(key)) {
                val starts=Regex("""(?:\bhandleServerJS|\bs\.handle)\s*\(\s*(?=\{)""")
                starts.findAll(raw).take(16).forEach { marker ->
                    runCatching { visit(JSONTokener(raw.substring(marker.range.last+1)).nextValue()) }
                }
            }
        }
        if(blocked) throw AVSourceUnavailable()
        fun validMedia(url:String):Boolean {
            val u=runCatching { URI(url) }.getOrNull() ?: return false
            val host=u.host?.lowercase().orEmpty()
            return u.scheme=="https" && u.userInfo==null && u.port in listOf(-1,443) && (host=="fbcdn.net" || host.endsWith(".fbcdn.net"))
        }
        fun imageUrls(v:Any?,depth:Int=0):List<String> {
            if(depth>4)return emptyList()
            return when(v) {
                is String -> listOf(v)
                is JSONObject -> listOf("uri","url","src","image","thumbnail","thumbnailUrl").flatMap { imageUrls(v.opt(it),depth+1) }
                is JSONArray -> (0 until minOf(v.length(),12)).flatMap { imageUrls(v.opt(it),depth+1) }
                else -> emptyList()
            }
        }
        // Only thumbnails on an exact-ID video object, or exact canonical post metadata.
        val canonical=doc.selectFirst("link[rel=canonical]")?.absUrl("href")?.ifBlank{null}
            ?: doc.selectFirst("meta[property=og:url]")?.absUrl("content")
        val pageImage=if(canonical!=null && id(canonical)==key) doc.selectFirst("meta[property=og:image]")?.absUrl("content") else null
        val thumbnail=(matches.flatMap { n ->
            listOf("preferred_thumbnail","thumbnailImage","first_frame_thumbnail","thumbnail","thumbnail_url","thumbnailUrl","poster","image").flatMap{imageUrls(n.opt(it))}
        }+listOfNotNull(pageImage)).firstOrNull(::validMedia)
        fun titleText(value:Any?):String? {
            val text=when(value) {
                is JSONObject -> value.opt("text") as? String
                is String -> {
                    val trimmed=value.trim()
                    if(trimmed.startsWith("{") && trimmed.length<=65536)
                        runCatching{JSONObject(trimmed).opt("text") as? String}.getOrNull()
                    else if(trimmed.startsWith("{") || trimmed.startsWith("["))null
                    else trimmed
                }
                else -> null
            }
            return text?.trim()?.takeIf{it.isNotBlank()}?.take(160)
        }
        val candidates=linkedMapOf<String,Int>()
        var fallbackManifest:String?=null
        var selectedTitle:String?=null
        for(node in matches) {
            val result=node.optJSONObject("videoDeliveryResponseFragment")?.optJSONObject("videoDeliveryResponseResult")
            val progressive=result?.optJSONArray("progressive_urls")
            val modern=if(progressive!=null) (0 until minOf(progressive.length(),32))
                .mapNotNull { progressive.optJSONObject(it) }
                .filter { !it.optBoolean("has_drm") && !it.optBoolean("is_protected") }
                .map { entry ->
                    val m=entry.optJSONObject("metadata")
                    val height=m?.optInt("height",0)?.coerceIn(0,16384)?:0
                    val quality=if(height>0)height*10 else if(m?.optString("quality")?.equals("hd",true)==true)7200 else 3600
                    entry.optString("progressive_url") to quality
                } else emptyList()
            val structured=if(node.optString("@type")=="VideoObject") listOf(node.optString("contentUrl") to 1000) else emptyList()
            val legacy=listOf("browser_native_hd_url","playable_url_quality_hd","hd_src","browser_native_sd_url","playable_url","sd_src")
                .mapIndexed { i,field -> node.optString(field) to if(i<3)7200 else 3600 }
            for((address,score) in modern+structured+legacy) {
                if(validMedia(address) && (candidates.size<128 || address in candidates))
                    candidates[address]=maxOf(score,candidates[address]?:0)
            }
            val hls=node.optJSONArray("hls_playlist_urls")
            if(fallbackManifest==null && hls!=null) fallbackManifest=(0 until minOf(hls.length(),16))
                .mapNotNull { hls.optJSONObject(it)?.takeUnless { entry -> restricted(entry) }?.optString("hls_playlist_url") }
                .firstOrNull { validMedia(it) && AVHls.isManifest(it) }
            if(selectedTitle==null)selectedTitle=titleText(node.opt("title"))
        }
        val urls=candidates.entries.sortedByDescending{it.value}.map{it.key}
        val url=urls.firstOrNull()?:fallbackManifest?:return null
        val title=selectedTitle?:titleText(doc.selectFirst("meta[property=og:title]")?.attr("content"))?:"Facebook video"
        val desc=doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
        val duration=matches.asSequence().map { n ->
            n.optLong("playable_duration_in_ms",0).takeIf{it>0}
                ?: (n.optDouble("length_in_second",0.0).coerceIn(0.0,1e9)*1000).toLong()
        }.firstOrNull{it>0}?:0L
        return AVAnalysis(title,listOf(AVMedia(title,url,"Video",false,thumbnail=thumbnail,format=if(urls.isEmpty())"hls-ts" else null,alternatives=urls.drop(1).take(2),durationMs=duration)),desc,emptyList(),source,"AV Engine")
    }
}
internal class AVSourceUnavailable: IllegalStateException("This source requires access that Downbound does not have.")
