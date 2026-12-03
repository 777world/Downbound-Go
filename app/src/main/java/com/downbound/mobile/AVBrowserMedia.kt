package com.downbound.mobile

import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI

/** Explicit user-initiated, visible DOM media discovery; never intercepts traffic. */
internal object AVBrowserMedia {
    const val SCRIPT = """(function(){
      var out=[];
      for(var v of document.querySelectorAll('video')){
        if(out.length>=12)break;
        var r=v.getBoundingClientRect(),style=getComputedStyle(v);
        if(r.width<=0||r.height<=0||r.bottom<=0||r.right<=0||r.top>=innerHeight||r.left>=innerWidth||style.visibility==='hidden'||style.display==='none')continue;
        if(v.mediaKeys||v.srcObject||(v.controlsList&&v.controlsList.contains('nodownload')))continue;
        var u=v.currentSrc;
        if(u&&u.startsWith('https://'))out.push(u);
      }
      return JSON.stringify({title:document.title,urls:out});
    })()"""
    fun parse(raw:String,source:String):AVAnalysis? {
        val page=runCatching { URI(source) }.getOrNull() ?: return null
        if(!AVEngine.valid(source) || page.port !in listOf(-1,443)) return null
        val obj=runCatching {
            JSONObject(JSONTokener(raw).nextValue() as String)
        }.getOrNull() ?: return null
        val title=obj.optString("title").take(150).ifBlank { "Website video" }
        val urls=obj.optJSONArray("urls") ?: return null
        val provider=classifyLink(source)?.provider
        fun allowed(url:String):Boolean {
            val u=runCatching { URI(url) }.getOrNull() ?: return false
            if(!AVEngine.valid(url) || u.port !in listOf(-1,443)) return false
            val host=u.host.lowercase()
            val hosts=when(provider) {
                "Facebook" -> listOf("fbcdn.net")
                "X" -> listOf("video.twimg.com")
                "Instagram" -> listOf("cdninstagram.com","fbcdn.net")
                "TikTok" -> listOf("tiktokcdn.com","tiktokcdn-us.com","tiktokv.com")
                else -> listOf(page.host.lowercase())
            }
            return hosts.any { host==it || host.endsWith("."+it) }
        }
        val items=(0 until minOf(urls.length(),12)).map { urls.optString(it) }
            .filter(::allowed).distinct().map { AVMedia(title,it,"Video",false,format=AVWebsite.videoFormat(it)) }
        if(items.isEmpty()) return null
        return AVAnalysis(title,items,"",emptyList(),source,"AV Engine")
    }
}
