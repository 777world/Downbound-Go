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
        return Regex("/status/([0-9]{1,20})(?:/|$)").find(path)?.groupValues?.get(1)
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
        // The logged-out public page may serialize its data as a JSON string in
        // a hydration callback. Decode only the literal; never evaluate JavaScript.
        for(script in doc.select("script:not([type]),script[type=text/javascript]")) {
            val raw=script.data().trimStart()
            if(raw.length>4*1024*1024 || !raw.startsWith("(\$R=>") || !raw.contains(key))continue
            val fields=Regex("""(?:^|[,\{])\s*value\s*:\s*(?=")""").findAll(raw).take(16)
            for(field in fields) {
                val payload=try { JSONTokener(raw.substring(field.range.last+1)).nextValue() as? String }
                    catch(e:org.json.JSONException){null}
                if(payload==null || payload.length>4*1024*1024 || !payload.contains(key))continue
                val root=try { JSONObject(payload) } catch(e:org.json.JSONException){continue}
                if(root.optJSONObject("data")==null)continue
                walk(root)
            }
        }
        if(visited>70000)return null
        fun user(node:JSONObject):JSONObject? =
            node.optJSONObject("user") ?: node.optJSONObject("legacy")?.optJSONObject("user") ?:
                node.optJSONObject("core")?.optJSONObject("user_results")?.optJSONObject("result")
        fun media(node:JSONObject):JSONArray? {
            val legacy=node.optJSONObject("legacy")?:node
            return node.optJSONArray("mediaDetails")?:legacy.optJSONObject("extended_entities")?.optJSONArray("media")
                ?:node.optJSONArray("media_entities2")
        }
        for(node in nodes) {
            val legacy=node.optJSONObject("legacy") ?: node
            val user=user(node)
            if(node.optString("__typename") in setOf("TweetUnavailable","TweetTombstone","TweetWithVisibilityResults") ||
                node.optBoolean("protected") || node.optBoolean("possibly_sensitive") || legacy.optBoolean("possibly_sensitive") ||
                legacy.optBoolean("protected") || user?.optBoolean("protected")==true ||
                user?.optJSONObject("privacy")?.optBoolean("protected")==true ||
                user?.optJSONObject("legacy")?.optBoolean("protected")==true ||
                node.optBoolean("withheld") || node.optJSONArray("withheld_in_countries")?.length()?.let { it>0 }==true ||
                legacy.optJSONArray("withheld_in_countries")?.length()?.let { it>0 }==true) throw AVSourceUnavailable()
            media(node)?.let{a->for(i in 0 until minOf(a.length(),20)){
                val m=a.optJSONObject(i)?:continue
                val availability=m.optJSONObject("ext_media_availability")?.optString("status").orEmpty()
                if(m.optBoolean("has_drm") || m.optBoolean("is_protected") ||
                    (availability.isNotBlank() && availability!="Available"))throw AVSourceUnavailable()
            }}
        }
        for(node in nodes) {
            val legacy=node.optJSONObject("legacy")?:node
            val user=user(node)
            val media=media(node)?:continue
            if(node.has("media_entities2") && node.optString("__typename")!="Tweet")continue
            if(node.has("media_entities2") && user?.optJSONObject("privacy")?.optBoolean("protected",true)!=false)continue
            if(media.length() !in 1..20) continue
            val text=legacy.optString("full_text").ifBlank { node.optJSONObject("details")?.optString("full_text").orEmpty() }.ifBlank { node.optString("text") }
            val title=text.take(150).ifBlank { "X post" }
            val items=mutableListOf<AVMedia>()
            for(i in 0 until media.length()) {
                val m=media.optJSONObject(i) ?: continue
                if(m.optBoolean("has_drm") || m.optBoolean("is_protected")) throw AVSourceUnavailable()
                val photo=m.optString("media_url_https").ifBlank { m.optString("media_url") }
                when(m.optString("type")) {
                    "photo" -> if(trusted(photo,"pbs.twimg.com")) items.add(AVMedia(title,photo,"Image",false,photo))
                    "video","animated_gif" -> {
                        val videoInfo=m.optJSONObject("video_info")?:continue
                        val duration=videoInfo.optLong("duration_millis",0).takeIf{it in 1..86_400_000L}?:0L
                        val variants=videoInfo.optJSONArray("variants") ?: continue
                        val urls=(0 until minOf(variants.length(),32)).mapNotNull { variants.optJSONObject(it) }
                            .filter { it.optString("content_type").equals("video/mp4",true) && trusted(it.optString("url"),"video.twimg.com") }
                            .sortedByDescending { it.optLong("bitrate",0) }.map { it.optString("url") }.distinct()
                        if(urls.isNotEmpty()) items.add(AVMedia(title,urls.first(),"Video",false,photo.takeIf { trusted(it,"pbs.twimg.com") },alternatives=urls.drop(1).take(2),durationMs=duration))
                        else {
                            val manifest=(0 until minOf(variants.length(),32)).mapNotNull { variants.optJSONObject(it) }
                                .firstOrNull { it.optString("content_type").lowercase() in setOf("application/x-mpegurl","application/vnd.apple.mpegurl") &&
                                    trusted(it.optString("url"),"video.twimg.com") && AVHls.isManifest(it.optString("url")) }
                                ?.optString("url")
                            if(manifest!=null) items.add(AVMedia(title,manifest,"Video",false,photo.takeIf { trusted(it,"pbs.twimg.com") },format="hls-ts",durationMs=duration))
                        }
                    }
                }
            }
            if(items.size==media.length()) return AVAnalysis(title,items,text,Regex("#[\\p{L}\\p{N}_]+").findAll(text).map{it.value}.distinct().toList(),source,"AV Engine",user?.optString("screen_name").orEmpty().ifBlank{user?.optJSONObject("core")?.optString("screen_name").orEmpty()})
        }
        return null
    }
}
