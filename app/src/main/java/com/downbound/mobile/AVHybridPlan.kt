package com.downbound.mobile

import org.json.JSONObject

/** Accelerate only the extractor's already-selected, standalone public MP4.
 * An explicit quality that differs from the selection stays on the extractor path. */
internal object AVHybridPlan {
    data class Direct(val url:String,val height:Int)
    fun select(node:JSONObject,quality:Int):Direct? {
        if(!AVYtdlpPlan.eligible(node))return null
        if(node.optBoolean("has_drm") || node.optBoolean("is_live") ||
            node.optString("live_status") in setOf("is_live","is_upcoming") ||
            node.optJSONArray("requested_formats")?.length()?.let{it>0}==true)return null
        val selected=node.optJSONArray("requested_downloads")
        if(selected!=null && selected.length()>1)return null
        val f=selected?.optJSONObject(0)?:node
        if(f.optBoolean("has_drm") || f.optBoolean("is_live") ||
            f.optJSONArray("requested_formats")?.length()?.let{it>0}==true ||
            f.has("fragments") && !f.isNull("fragments") ||
            f.optString("manifest_url").isNotBlank() ||
            f.optString("protocol")!="https" || f.optString("ext")!="mp4")return null
        val height=f.optInt("height")
        if(height !in 1..8640 || quality>0 && height!=quality)return null
        if(listOf("vcodec","acodec").any{f.optString(it).let{c->c.isBlank() || c=="none"}})return null
        for(n in listOf(node,f)) {
            if(n.optString("cookies").isNotBlank() && !n.isNull("cookies"))return null
            // Do not imitate a browser or discard required request headers.
            val headers=n.optJSONObject("http_headers")
            if(headers!=null && headers.keys().asSequence().any{
                !it.equals("Accept-Encoding",true) || !headers.optString(it).equals("identity",true)
            })return null
        }
        val url=f.optString("url")
        if(!AVEngine.valid(url))return null
        return Direct(url,height)
    }
}
