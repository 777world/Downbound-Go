package com.downbound.mobile

import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.nodes.Document
import java.net.URI

/** Use only directly published public MP4 streams, without player execution or URL rewriting. */
internal object AVYouTubeProvider {
    private val assignment=Regex("""^\s*(?:var\s+)?ytInitialPlayerResponse\s*=\s*(?=\{)""")
    private val mime=Regex("""^(video|audio)/mp4\s*;\s*codecs="([^"]+)"\s*$""")
    private data class Stream(val url:String,val height:Int,val bitrate:Int,val audio:Boolean,val video:Boolean)
    private fun stream(f:JSONObject,duration:Long):Stream? {
        if(f.optBoolean("hasDrm") || f.optBoolean("has_drm") || f.has("drmFamilies") ||
            f.has("licenseInfos") || f.has("signatureCipher") || f.has("cipher") ||
            f.has("drmTrackType"))return null
        val match=mime.matchEntire(f.optString("mimeType"))?:return null
        val codecs=match.groupValues[2].split(',').map{it.trim().lowercase()}
        val audio=codecs.any{it.startsWith("mp4a.40.")}
        val video=codecs.any{it.startsWith("avc1.")}
        if(codecs.size!=(if(audio)1 else 0)+(if(video)1 else 0) ||
            (match.groupValues[1]=="video")!=video)return null
        if(audio && f.optJSONObject("audioTrack")?.optBoolean("audioIsDefault",false)==false)return null
        val height=f.optInt("height")
        if(video && (height !in 1..8640 || f.optInt("width") !in 1..16384))return null
        val approximate=f.optLong("approxDurationMs",0)
        if(approximate>0 && !GoMediaIntegrity.durationMatches(duration,approximate))return null
        val url=f.optString("url")
        if(!validStreamUrl(url))return null
        return Stream(url,height,f.optInt("bitrate").coerceAtLeast(0),audio,video)
    }
    fun validStreamUrl(url:String):Boolean {
        if(!AVNetworkPolicy.valid(url))return false
        val uri=URI(url)
        val host=uri.host.lowercase()
        if(!(host=="googlevideo.com" || host.endsWith(".googlevideo.com")) ||
            uri.path!="/videoplayback" || uri.fragment!=null)return false
        val params=uri.rawQuery.orEmpty().split('&').map{it.substringBefore('=')}
        return params.none{it in setOf("n","s","sp") || '%' in it || it.isBlank()} &&
            params.size==params.distinct().size
    }
    fun parse(doc:Document,source:String,allowSeparate:Boolean=true):AVAnalysis? {
        val key=GoOutputOptions.videoKey(source)?.substringAfter("v=")?:return null
        val responses=mutableListOf<JSONObject>()
        for(script in doc.select("script:not([type]),script[type=text/javascript]")){
            if(Thread.currentThread().isInterrupted)throw InterruptedException("Media parsing cancelled")
            val raw=script.data()
            val match=assignment.find(raw)?:continue
            if(raw.length>4*1024*1024 || responses.size>=4)throw AVMetadataLimit()
            val node=try{JSONTokener(raw.substring(match.range.last+1)).nextValue() as? JSONObject}
                catch(e:org.json.JSONException){null}
            if(node!=null)responses.add(node)
        }
        var best:AVMedia?=null
        var creator=""
        var description=""
        for(node in responses){
            val status=node.optJSONObject("playabilityStatus")?:continue
            val code=status.optString("status")
            if(code.isNotBlank() && code!="OK")throw AVSourceUnavailable()
            if(code!="OK")continue
            val details=node.optJSONObject("videoDetails")?:continue
            if(details.optString("videoId")!=key)throw AVSourceUnavailable()
            if(details.optBoolean("isPrivate") || details.optBoolean("isLive") ||
                details.optBoolean("isLiveContent") || details.optBoolean("isUpcoming"))throw AVSourceUnavailable()
            val duration=details.optLong("lengthSeconds",0).takeIf{it in 1..86400}?.times(1000)?:continue
            val title=(details.opt("title") as? String)?.trim()?.take(160)?.takeIf{it.isNotBlank()}?:continue
            val streaming=node.optJSONObject("streamingData")?:continue
            val formats=streaming.optJSONArray("formats")
            val adaptive=streaming.optJSONArray("adaptiveFormats")
            if((formats?.length()?:0)>100 || (adaptive?.length()?:0)>400)throw AVMetadataLimit()
            fun streams(a:org.json.JSONArray?):List<Stream> =
                if(a==null)emptyList() else (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{f->stream(f,duration)}}
            val combined=streams(formats).filter{it.video && it.audio}.maxByOrNull{it.height}
            val separate=if(allowSeparate)streams(adaptive) else emptyList()
            val video=separate.filter{it.video && !it.audio}.maxWithOrNull(compareBy<Stream>{it.height}.thenBy{it.bitrate})
            val audio=separate.filter{it.audio && !it.video}.maxByOrNull{it.bitrate}
            val usePair=video!=null && audio!=null && video.url!=audio.url && video.height>(combined?.height?:0)
            val chosen=if(usePair)video else combined
            if(chosen==null || chosen.height<=(best?.quality?:0))continue
            val thumb=details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumbnail=thumb?.optJSONObject(thumb.length()-1)?.optString("url")?.takeIf{
                AVNetworkPolicy.valid(it) && URI(it).host.lowercase().let{h->h=="ytimg.com" || h.endsWith(".ytimg.com")}
            }
            best=AVMedia(title,chosen.url,"Video",false,thumbnail,format="mp4",quality=chosen.height,
                durationMs=duration,audioUrl=if(usePair)audio?.url else null)
            creator=(details.opt("author") as? String).orEmpty().take(160)
            description=(details.opt("shortDescription") as? String).orEmpty().take(10000)
        }
        val item=best?:return null
        return AVAnalysis(item.title,listOf(item),description,emptyList(),source,"AV Engine",creator,
            qualities=listOf(item.quality))
    }
}
