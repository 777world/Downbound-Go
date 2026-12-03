package com.downbound.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.nodes.Document
import java.net.URI

/** Exact-post parser for public X page/embedded post data. No guest-token generation or private API access. */
internal object AVXProvider {
    fun id(url:String):String? {
        if(classifyLink(url)?.provider!="X") return null
        val path=runCatching { URI(url).path }.getOrNull() ?: return null
        return Regex("/status/(\\d+)(?:/|$)").find(path)?.groupValues?.get(1)
    }
    private fun trusted(url:String,host:String):Boolean = runCatching {
        val u=URI(url)
        u.scheme=="https" && u.userInfo==null && u.port in listOf(-1,443) && u.host.equals(host,true)
    }.getOrDefault(false)
    fun parse(doc:Document,source:String):AVAnalysis? {
        val key=id(source) ?: return null
        val nodes=mutableListOf<JSONObject>()
        var visited=0
        fun walk(v:Any?,depth:Int=0) {
            if(depth>35 || ++visited>70000) return
            when(v) {
                is JSONObject -> {
                    if(listOf("id_str","id","rest_id").any { v.optString(it)==key }) nodes.add(v)
                    v.keys().forEach { walk(v.opt(it),depth+1) }
                }
                is JSONArray -> (0 until minOf(v.length(),1500)).forEach { walk(v.opt(it),depth+1) }
            }
        }
        doc.select("script[type=application/json],script#__NEXT_DATA__").forEach {
            val raw=it.data()
            if(raw.length<=4*1024*1024 && raw.contains(key)) runCatching { walk(JSONTokener(raw).nextValue()) }
        }
        for(node in nodes) {
            val legacy=node.optJSONObject("legacy") ?: node
            val user=node.optJSONObject("user") ?: legacy.optJSONObject("user")
            if(node.optBoolean("protected") || node.optBoolean("possibly_sensitive") || legacy.optBoolean("protected") || user?.optBoolean("protected")==true ||
                node.optBoolean("withheld") || node.optJSONArray("withheld_in_countries")?.length()?.let { it>0 }==true ||
                legacy.optJSONArray("withheld_in_countries")?.length()?.let { it>0 }==true) throw AVSourceUnavailable()
            val media=node.optJSONArray("mediaDetails") ?: legacy.optJSONObject("extended_entities")?.optJSONArray("media") ?: continue
            if(media.length() !in 1..20) continue
            val text=legacy.optString("full_text").ifBlank { node.optString("text") }
            val title=text.take(150).ifBlank { "X post" }
            val items=mutableListOf<AVMedia>()
            for(i in 0 until media.length()) {
                val m=media.optJSONObject(i) ?: continue
                if(m.optBoolean("has_drm") || m.optBoolean("is_protected")) throw AVSourceUnavailable()
                val photo=m.optString("media_url_https").ifBlank { m.optString("media_url") }
                when(m.optString("type")) {
                    "photo" -> if(trusted(photo,"pbs.twimg.com")) items.add(AVMedia(title,photo,"Image",false,photo))
                    "video","animated_gif" -> {
                        val variants=m.optJSONObject("video_info")?.optJSONArray("variants") ?: continue
                        val urls=(0 until minOf(variants.length(),32)).mapNotNull { variants.optJSONObject(it) }
                            .filter { it.optString("content_type").equals("video/mp4",true) && trusted(it.optString("url"),"video.twimg.com") }
                            .sortedByDescending { it.optLong("bitrate",0) }.map { it.optString("url") }.distinct()
                        if(urls.isNotEmpty()) items.add(AVMedia(title,urls.first(),"Video",false,photo.takeIf { trusted(it,"pbs.twimg.com") },alternatives=urls.drop(1)))
                        else {
                            val manifest=(0 until minOf(variants.length(),32)).mapNotNull { variants.optJSONObject(it) }
                                .firstOrNull { it.optString("content_type").lowercase() in setOf("application/x-mpegurl","application/vnd.apple.mpegurl") &&
                                    trusted(it.optString("url"),"video.twimg.com") && AVHls.isManifest(it.optString("url")) }
                                ?.optString("url")
                            if(manifest!=null) items.add(AVMedia(title,manifest,"Video",false,photo.takeIf { trusted(it,"pbs.twimg.com") },format="hls-ts"))
                        }
                    }
                }
            }
            if(items.size==media.length()) return AVAnalysis(title,items,text,Regex("#[\\p{L}\\p{N}_]+").findAll(text).map{it.value}.distinct().toList(),source,"AV Engine",user?.optString("screen_name").orEmpty())
        }
        return null
    }
}
