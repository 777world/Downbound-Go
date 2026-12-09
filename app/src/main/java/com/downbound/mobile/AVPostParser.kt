package com.downbound.mobile

import org.json.JSONObject
import org.json.JSONArray
import org.json.JSONTokener
import org.jsoup.nodes.Document
import java.net.URI

/** Parses only publicly delivered structured post data matching the requested post. */
object AVPostParser {
    private fun restricted(v:JSONObject):Boolean =
        v.optBoolean("copyright_blocked") || v.optBoolean("is_private") || v.optBoolean("privateItem") ||
        v.optBoolean("secret") || v.optBoolean("forFriend") || v.optBoolean("isProhibited") ||
        v.optBoolean("has_drm") || v.optBoolean("is_protected") || v.optBoolean("downloadDisabled") ||
        v.optJSONObject("owner")?.optBoolean("is_private")==true ||
        v.optJSONObject("user")?.optBoolean("is_private")==true ||
        v.optJSONObject("author")?.optBoolean("privateAccount")==true ||
        v.optJSONObject("video")?.optBoolean("downloadDisabled")==true ||
        v.optJSONObject("video")?.optBoolean("has_drm")==true ||
        v.optJSONObject("item_control")?.optBoolean("can_download",true)==false
    private fun edgesOrCarouselAbsent(n:JSONObject)=n.optJSONObject("edge_sidecar_to_children")==null && n.optJSONArray("carousel_media")==null
    internal fun instagramBlocked(doc:Document,url:String):Boolean {
        val key=AVInstagramLink.id(url)?:return false
        var blocked=false
        fun walk(v:Any?,depth:Int=0) {
            if(blocked || depth>32)return
            when(v) {
                is JSONObject -> {
                    if((v.optString("shortcode")==key || v.optString("code")==key) &&
                        (v.optBoolean("copyright_blocked") || v.optBoolean("is_private") || v.optBoolean("isProhibited"))) blocked=true
                    v.keys().forEach { k ->
                        val child=v.opt(k)
                        if(k=="contextJSON" && child is String && child.length<=2*1024*1024)
                            runCatching { walk(JSONTokener(child).nextValue(),depth+1) }
                        else walk(child,depth+1)
                    }
                }
                is JSONArray -> (0 until minOf(v.length(),3000)).forEach { walk(v.opt(it),depth+1) }
            }
        }
        doc.select("script").forEach { s ->
            val body=s.data()
            if(body.length<=2*1024*1024 && body.contains(key)) {
                val start=if(body.contains("s.handle(")) body.indexOf("s.handle(")+9 else 0
                runCatching { walk(JSONTokener(body.substring(start)).nextValue()) }
            }
        }
        return blocked
    }
    fun parse(doc:Document,url:String):AVAnalysis? {
        val host=URI(url).host?.lowercase().orEmpty()
        val tiktok=host=="tiktok.com" || host.endsWith(".tiktok.com")
        val instagram=host=="instagram.com" || host.endsWith(".instagram.com")
        val key=when {
            tiktok -> AVPostIdentity.tiktokId(url)
            instagram -> AVInstagramLink.id(url)
            else -> null
        } ?: return null
        if(tiktok) {
            val raw=doc.selectFirst("script#__UNIVERSAL_DATA_FOR_REHYDRATION__")?.data().orEmpty()
            val detail=runCatching { JSONObject(raw).optJSONObject("__DEFAULT_SCOPE__")?.optJSONObject("webapp.video-detail") }.getOrNull()
            if(detail?.optInt("statusCode")==10204 || detail?.optString("statusMsg")=="status_self_see") throw AVSourceUnavailable()
        }
        val nodes=mutableListOf<JSONObject>()
        var visited=0
        var blocked=false
        fun walk(v:Any?,depth:Int=0) {
            if(Thread.currentThread().isInterrupted)throw InterruptedException("Media parsing cancelled")
            if(depth>40 || ++visited>80000) return
            when(v) {
                is JSONObject -> {
                    val matches=if(tiktok) (v.optString("id")==key || v.optString("aweme_id")==key || v.optString("itemId")==key) else v.optString("shortcode")==key || v.optString("code")==key
                    if(matches) {
                        if(restricted(v)) blocked=true
                        if(instagram) {
                            val edges=v.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
                            val carousel=v.optJSONArray("carousel_media")
                            if(edges!=null && (0 until minOf(edges.length(),50)).any{edges.optJSONObject(it)?.optJSONObject("node")?.let(::restricted)==true})blocked=true
                            if(carousel!=null && (0 until minOf(carousel.length(),50)).any{carousel.optJSONObject(it)?.let(::restricted)==true})blocked=true
                        }
                        nodes.add(v)
                    }
                    v.keys().forEach { name ->
                        val child=v.opt(name)
                        if(instagram && name=="contextJSON" && child is String && child.length<=2*1024*1024) {
                            val parsed=try{JSONTokener(child).nextValue()}catch(e:org.json.JSONException){null}
                            if(parsed!=null)walk(parsed,depth+1)
                        } else walk(child,depth+1)
                    }
                }
                is JSONArray -> (0 until minOf(v.length(),3000)).forEach { walk(v.opt(it),depth+1) }
            }
        }
        doc.select("script[type=application/json],script[type=application/ld+json],script#SIGI_STATE,script#__UNIVERSAL_DATA_FOR_REHYDRATION__").forEach {
            val body=it.data()
            if(body.length<=4*1024*1024 && body.contains(key)){
                val parsed=try{JSONTokener(body).nextValue()}catch(e:org.json.JSONException){null}
                if(parsed!=null)walk(parsed)
            }
        }
        if(instagram) {
            // Public embed page delivers inert JSON as the argument of ServerJS.handle.
            // Parse only its JSON envelope, never evaluate the page's JavaScript.
            doc.select("script:not([type])").forEach { script ->
                val body=script.data()
                if(body.length<=2*1024*1024 && body.contains("contextJSON") && body.contains("s.handle(")) {
                    val start=body.indexOf("s.handle(")+"s.handle(".length
                    val parsed=try{JSONTokener(body.substring(start)).nextValue()}catch(e:org.json.JSONException){null}
                    if(parsed!=null)walk(parsed)
                }
            }
        }
        if(blocked) throw AVSourceUnavailable()
        if(visited>80000)throw AVMetadataLimit()
        for(node in nodes) {
            if(node.optBoolean("privateItem") || node.optBoolean("secret") || node.optBoolean("forFriend") || node.optBoolean("isProhibited")) continue
            val items=mutableListOf<AVMedia>()
            val caption=if(tiktok) node.optString("desc") else node.optJSONArray("edge_media_to_caption")?.optJSONObject(0)?.optJSONObject("node")?.optString("text").orEmpty().ifBlank {
                node.optJSONObject("edge_media_to_caption")?.optJSONArray("edges")?.optJSONObject(0)?.optJSONObject("node")?.optString("text").orEmpty().ifBlank { node.optJSONObject("caption")?.optString("text").orEmpty() }
            }
            val title=caption.take(150).ifBlank { if(tiktok) "TikTok post" else "Instagram post" }
            fun addresses(v:Any?,depth:Int=0):List<String> {
                if(depth>4) return emptyList()
                return when(v) {
                    is String -> listOf(v)
                    is JSONArray -> (0 until minOf(v.length(),16)).flatMap { addresses(v.opt(it),depth+1) }
                    is JSONObject -> listOf("urlList","url_list","UrlList","url","src","urlListBackup").flatMap { addresses(v.opt(it),depth+1) }
                    else -> emptyList()
                }
            }
            fun allowedAsset(u:String):Boolean {
                val uri=runCatching { URI(u.orEmpty()) }.getOrNull() ?: return false
                val h=uri.host?.lowercase().orEmpty()
                val allowed=if(tiktok) listOf("tiktokcdn.com","tiktokcdn-us.com","tiktokv.com","byteoversea.com","ibytedtos.com","tiktokcdn-eu.com") else listOf("cdninstagram.com","fbcdn.net")
                if(!uri.scheme.equals("https",true) || uri.userInfo!=null || (allowed.none { h==it || h.endsWith("."+it) } && !(tiktok && h.matches(Regex("v[0-9]+-webapp(?:-[a-z0-9]+)*\\.tiktok\\.com"))))) return false
                return uri.port in listOf(-1,443)
            }
            fun addVariants(urls:List<String>,kind:String,thumb:String?=null,durationMs:Long=0):Boolean {
                val valid=urls.distinct().filter(::allowedAsset).take(3)
                val u=valid.firstOrNull() ?: return false
                if(items.none { it.url==u }) items.add(AVMedia(title,u,kind,false,thumb?.takeIf(::allowedAsset) ?: if(kind=="Image") u else null, alternatives=valid.drop(1),durationMs=durationMs))
                return true
            }
            if(tiktok) {
                val photos=(node.optJSONObject("imagePost") ?: node.optJSONObject("image_post_info"))?.optJSONArray("images")
                if(photos!=null) {
                    for(i in 0 until minOf(photos.length(),50)) {
                        val img=photos.optJSONObject(i) ?: continue
                        val urls=listOf("imageURL","image_url","display_image","owner_watermark_image").flatMap { addresses(img.opt(it)) }
                        addVariants(urls,"Image")
                    }
                    // Do not claim a partial carousel is complete.
                    if(items.size != photos.length()) continue
                } else {
                    val video=node.optJSONObject("video")
                    if(node.optBoolean("downloadDisabled") || video?.optBoolean("downloadDisabled")==true ||
                        node.optJSONObject("item_control")?.optBoolean("can_download",true)==false) throw AVSourceUnavailable()
                    val urls=listOf("downloadAddr","download_addr","DownloadAddr").flatMap { addresses(video?.opt(it)) }
                    val cover=listOf("cover","originCover","origin_cover","dynamicCover","cover_url").flatMap{addresses(video?.opt(it))}.firstOrNull(::allowedAsset)
                    val seconds=video?.optDouble("duration",0.0)?:0.0
                    val duration=seconds.takeIf{it.isFinite() && it>0 && it<=86400}?.let{(it*1000).toLong()}?:0L
                    addVariants(urls,"Video",cover,duration)
                }
            } else {
                fun item(n:JSONObject) {
                    fun candidates(array:JSONArray?):List<String> = if(array==null) emptyList() else
                        (0 until minOf(array.length(),32)).mapNotNull { array.optJSONObject(it) }
                            .sortedByDescending { com.downbound.mobile.core.media.MediaVariantPolicy.area(it.optInt("width"),it.optInt("height")) }
                            .map { it.optString("url") }.filter{it.isNotBlank()}
                    val videos=candidates(n.optJSONArray("video_versions"))+listOf(n.optString("video_url"))
                    val images=candidates(n.optJSONObject("image_versions2")?.optJSONArray("candidates"))+listOf(n.optString("display_url"))
                    val isVideo=n.optBoolean("is_video") || n.optInt("media_type")==2 ||
                        n.optString("__typename") in setOf("GraphVideo","XDTGraphVideo") ||
                        (AVInstagramLink.isReel(url) && n===node && edgesOrCarouselAbsent(n)) || videos.any { it.isNotBlank() }
                    val duration=com.downbound.mobile.core.media.MediaVariantPolicy.durationMs(n.optDouble("video_duration",0.0))
                    if(isVideo) addVariants(videos,"Video",images.firstOrNull(::allowedAsset),duration) else addVariants(images,"Image")
                }
                val edges=node.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
                val carousel=node.optJSONArray("carousel_media")
                when {
                    edges!=null -> (0 until minOf(edges.length(),50)).forEach { edges.optJSONObject(it)?.optJSONObject("node")?.let(::item) }
                    carousel!=null -> (0 until minOf(carousel.length(),50)).forEach { carousel.optJSONObject(it)?.let(::item) }
                    else -> item(node)
                }
                val expected=edges?.length() ?: carousel?.length() ?: 1
                if(items.size!=expected) continue
            }
            if(items.isNotEmpty()) return AVAnalysis(title,items,caption,Regex("#[\\p{L}\\p{N}_]+").findAll(caption).map { it.value }.distinct().toList(),url,"AV Engine",if(tiktok) node.optJSONObject("author")?.optString("uniqueId").orEmpty() else node.optJSONObject("owner")?.optString("username").orEmpty().ifBlank{node.optJSONObject("user")?.optString("username").orEmpty()})
        }
        return null
    }
}
