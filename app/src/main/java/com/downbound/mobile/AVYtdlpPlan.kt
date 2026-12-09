package com.downbound.mobile
import org.json.JSONObject

/** Only engine-generated, public single-video metadata is eligible for reuse. */
internal object AVYtdlpPlan {
    internal fun restricted(n:JSONObject):Boolean = n.optBoolean("has_drm") || n.optBoolean("is_live") ||
        n.optString("availability") in setOf("private","premium_only","subscriber_only","needs_auth")
    private fun publicNode(n:JSONObject):Boolean {
        if(restricted(n) || n.has("cookies") && !n.isNull("cookies") && n.optString("cookies").isNotBlank()) return false
        val availability=if(n.isNull("availability"))"" else n.optString("availability")
        if(availability.isNotBlank() && availability !in setOf("public","unlisted"))return false
        val h=n.optJSONObject("http_headers")
        if(h!=null && h.keys().asSequence().any { it.equals("cookie",true)||it.equals("authorization",true)||it.equals("proxy-authorization",true) }) return false
        val u=n.optString("url")
        return u.isBlank() || AVEngine.valid(u)
    }
    fun eligible(n:JSONObject):Boolean {
        if(!publicNode(n) || n.has("entries") && !n.isNull("entries") || n.optString("id").isBlank() || n.optString("title").isBlank()) return false
        for(key in listOf("formats","requested_formats","requested_downloads")) {
            val a=n.optJSONArray(key) ?: continue
            if(a.length()>400) return false
            for(i in 0 until a.length()) {
                val f=a.optJSONObject(i) ?: return false
                if(!publicNode(f)) return false
                val nested=f.optJSONArray("requested_formats")
                if(nested!=null) for(j in 0 until nested.length()) if(!publicNode(nested.optJSONObject(j) ?: return false)) return false
            }
        }
        return n.optJSONArray("formats")?.length()?.let { it>0 }==true || AVEngine.valid(n.optString("url"))
    }
    /** Strip previous output decisions; the next request must select its own formats. */
    fun forOutput(raw:String,subtitle:Pair<Boolean,String>?,exactFormat:String?=null):String? = runCatching {
        val node=JSONObject(raw)
        if(!eligible(node))return@runCatching null
        if(exactFormat!=null && (GoMediaFormats.selector(exactFormat)==null || GoMediaFormats.parse(node).none{it.key==exactFormat}))return@runCatching null
        for(key in listOf("requested_downloads","requested_formats","requested_subtitles","__postprocessors","__files_to_move","filepath","_filename","filename"))node.remove(key)
        if(subtitle!=null) {
            val (auto,code)=subtitle
            val key=if(auto)"automatic_captions" else "subtitles"
            val tracks=node.optJSONObject(key)?.optJSONArray(code)?:return@runCatching null
            val selected=(0 until tracks.length()).mapNotNull{tracks.optJSONObject(it)}.filter {
                it.optString("ext")=="vtt" && AVEngine.valid(it.optString("url")) && publicNode(it)
            }
            if(selected.isEmpty())return@runCatching null
            node.remove("automatic_captions");node.remove("subtitles")
            node.put(key,JSONObject().put(code,org.json.JSONArray(selected)))
        } else {
            node.remove("automatic_captions");node.remove("subtitles")
        }
        node.toString()
    }.getOrNull()
}