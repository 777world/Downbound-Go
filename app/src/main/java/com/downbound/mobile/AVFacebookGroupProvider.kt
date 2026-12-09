package com.downbound.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Resolve only the requested public group story's explicitly attached video. */
internal object AVFacebookGroupProvider {
    fun parse(doc:Document,source:String):AVAnalysis? {
        val identity=AVPostIdentity.facebookGroupPost(source)?:return null
        val postId=identity.substringAfterLast(':')
        val videos=linkedMapOf<String,MutableList<JSONObject>>()
        var visited=0
        var blocked=false
        var ambiguous=false
        var title:String?=null
        fun restricted(v:JSONObject)=v.optBoolean("is_private") || v.optBoolean("has_drm") ||
            v.optBoolean("is_age_restricted") || v.optBoolean("is_geo_blocked") ||
            v.optBoolean("is_protected") || v.optBoolean("is_live_streaming") ||
            v.optBoolean("is_live_stream") || !v.optBoolean("can_download",true) ||
            !v.optBoolean("is_playable",true)
        fun inspectStory(story:JSONObject) {
            if(story.optString("post_id")!=postId)return
            val permalink=story.optString("permalink_url")
            if(permalink.isBlank() || !AVPostIdentity.samePage(source,permalink))return
            if(restricted(story)){blocked=true;return}
            val attachments=story.optJSONArray("attachments")?:return
            if(attachments.length()!=1){ambiguous=true;return}
            val attachment=attachments.optJSONObject(0)?:return
            val styles=attachment.optJSONObject("styles")?:return
            val wrapper=styles.optJSONObject("attachment")?:return
            val media=wrapper.optJSONObject("media")?:return
            if(restricted(attachment)||restricted(styles)||restricted(wrapper)||restricted(media)){
                blocked=true;return
            }
            if(media.optString("__typename")!="Video")return
            val id=media.optString("id")
            if(!id.matches(Regex("[0-9]{1,20}")))return
            if(media.has("videoId") && media.optString("videoId")!=id){ambiguous=true;return}
            if(videos.size>=2 && id !in videos){ambiguous=true;return}
            val bucket=videos.getOrPut(id){mutableListOf()}
            if(bucket.size>=8){ambiguous=true;return}
            bucket.add(media)
            if(title==null)title=story.optString("seo_title").takeIf{it.isNotBlank()}?.take(160)
        }
        fun visit(v:Any?,depth:Int=0) {
            if(depth>40 || ++visited>80000)return
            when(v){
                is JSONObject->{
                    if(v.optString("__typename")=="Story")inspectStory(v)
                    v.keys().forEach{visit(v.opt(it),depth+1)}
                }
                is JSONArray->(0 until minOf(v.length(),2000)).forEach{visit(v.opt(it),depth+1)}
            }
        }
        for(script in doc.select("script[type=application/json],script[type=application/ld+json]")){
            val raw=script.data()
            if(raw.length<=4*1024*1024 && raw.contains(postId)){
                val parsed=try{JSONTokener(raw).nextValue()}catch(e:org.json.JSONException){continue}
                visit(parsed)
            }
        }
        if(blocked)throw AVSourceUnavailable()
        if(ambiguous || visited>80000 || videos.size!=1)return null
        val entry=videos.entries.single()
        val videoSource="https://www.facebook.com/watch/?v="+entry.key
        val scoped=Jsoup.parse("")
        val payload=JSONArray()
        entry.value.forEach{payload.put(it)}
        scoped.appendElement("script").attr("type","application/json").appendChild(org.jsoup.nodes.DataNode(payload.toString()))
        val result=AVFacebookProvider.parse(scoped,videoSource)?:return null
        val item=result.items.singleOrNull()?:return null
        val display=title?:doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf{it.isNotBlank()}?.take(160)?:result.title
        return result.copy(title=display,items=listOf(item.copy(title=display)),source=source,
            description=doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty())
    }
}
