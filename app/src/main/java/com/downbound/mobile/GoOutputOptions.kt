package com.downbound.mobile

import org.json.JSONObject

data class GoSubtitle(val code:String,val name:String,val automatic:Boolean)
internal object GoOutputOptions {
    private val languageCode=Regex("[A-Za-z0-9_-]{1,40}")
    fun videoKey(raw:String):String? = runCatching {
        val u=java.net.URI(raw)
        if(u.scheme!="https" || u.userInfo!=null || u.port !in listOf(-1,443))return@runCatching null
        val host=u.host?.lowercase()
        val path=u.path.orEmpty()
        val id=when {
            host=="youtu.be" -> path.removePrefix("/").trimEnd('/')
            host in setOf("youtube.com","www.youtube.com","m.youtube.com","music.youtube.com") && path=="/watch" ->
                u.rawQuery.orEmpty().split('&').firstOrNull{it.startsWith("v=")}?.substringAfter('=')?:""
            host in setOf("youtube.com","www.youtube.com","m.youtube.com") && (path.startsWith("/shorts/") || path.startsWith("/live/")) -> path.substringAfter('/',"").substringAfter('/',"").trimEnd('/')
            else -> ""
        }
        if(Regex("[A-Za-z0-9_-]{11}").matches(id))"https://www.youtube.com/watch?v="+id else null
    }.getOrNull()
    fun indexedEntries(node:JSONObject):List<Pair<Int,JSONObject>> {
        val entries=node.optJSONArray("entries")?:return listOf(0 to node)
        return (0 until minOf(entries.length(),30)).mapNotNull { i -> entries.optJSONObject(i)?.let { i to it } }
    }
    fun heights(node:JSONObject):List<Int> {
        val a=node.optJSONArray("formats")?:return emptyList()
        return (0 until minOf(a.length(),600)).mapNotNull { a.optJSONObject(it) }
            .filter { !it.optBoolean("has_drm") && it.optString("vcodec").let { c->c.isNotBlank() && c!="none" } }
            .map{it.optInt("height")}.filter{it in 1..8640}.distinct().sortedDescending()
    }
    fun subtitles(node:JSONObject):List<GoSubtitle> {
        val result=mutableListOf<GoSubtitle>()
        for(auto in listOf(false,true)){
            val tracks=node.optJSONObject(if(auto)"automatic_captions" else "subtitles")?:continue
            tracks.keys().asSequence().filter{languageCode.matches(it) && it!="live_chat"}.take(300).forEach { code->
                val a=tracks.optJSONArray(code)?:return@forEach
                val vtt=(0 until minOf(a.length(),30)).mapNotNull{a.optJSONObject(it)}
                    .firstOrNull{it.optString("ext")=="vtt" && AVEngine.valid(it.optString("url"))}?:return@forEach
                result.add(GoSubtitle(code,vtt.optString("name").ifBlank{code}.take(100),auto))
            }
        }
        return result.distinctBy{it.code to it.automatic}.sortedWith(compareBy<GoSubtitle>{it.automatic}.thenBy{it.name.lowercase()})
    }
    fun validQuality(h:Int)=h in 1..8640
    fun selector(h:Int):String {
        require(validQuality(h))
        return "bv*[height="+h+"]+ba/b[height="+h+"]"
    }
    fun subtitleFormat(s:GoSubtitle):String {
        require(languageCode.matches(s.code))
        return "sub:"+(if(s.automatic)"auto" else "manual")+":"+s.code
    }
    fun parseSubtitle(format:String):Pair<Boolean,String>? {
        val parts=format.split(':')
        if(parts.size!=3 || parts[0]!="sub" || parts[1] !in setOf("auto","manual") || !languageCode.matches(parts[2]))return null
        return (parts[1]=="auto") to parts[2]
    }
}
