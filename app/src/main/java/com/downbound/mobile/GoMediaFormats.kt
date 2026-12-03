package com.downbound.mobile

import org.json.JSONObject

/** Metadata for source streams, not predicted properties of the merged output. No URLs retained. */
data class GoMediaFormat(val id:String,val width:Int,val height:Int,val container:String,
    val videoCodec:String,val audioCodec:String,val bitrateKbps:Int,val fps:Double,
    val bytes:Long,val estimated:Boolean,val separateAudio:Boolean) {
    val key:String get()="fmt:"+(if(separateAudio)"v:" else "m:")+id
    val dimensions:String get()=if(width>0)"${width} × ${height}" else "${height}p"
}
internal object GoMediaFormats {
    private val idPattern=Regex("[A-Za-z0-9_-]{1,100}")
    private fun codec(value:String):String? {
        if(value.isBlank() || value=="none" || value=="null" || value=="unknown")return null
        return value.takeIf{it.length<=64 && it.all{c->c.isLetterOrDigit() || c in ".-_"}}
    }
    fun parse(node:JSONObject):List<GoMediaFormat> {
        val a=node.optJSONArray("formats")?:return emptyList()
        val candidates=(0 until minOf(a.length(),600)).mapNotNull{a.optJSONObject(it)}
            .filter{!it.optBoolean("has_drm") && !it.optBoolean("is_live") && AVEngine.valid(it.optString("url"))}
        val hasAudio=candidates.any{it.optString("vcodec")=="none" && codec(it.optString("acodec"))!=null}
        val result=candidates.mapNotNull{f->
            val id=f.optString("format_id").takeIf{idPattern.matches(it)}?:return@mapNotNull null
            val height=f.optInt("height").takeIf{it in 1..8640}?:return@mapNotNull null
            val video=codec(f.optString("vcodec"))?:return@mapNotNull null
            val audio=codec(f.optString("acodec"))
            if(audio==null && (f.optString("acodec")!="none" || !hasAudio))return@mapNotNull null
            val ext=f.optString("ext").takeIf{it in setOf("mp4","webm","mov","mkv","flv","3gp","ts")}?:return@mapNotNull null
            val exact=f.optLong("filesize",0).coerceAtLeast(0)
            val approximate=f.optLong("filesize_approx",0).coerceAtLeast(0)
            val rate=f.optDouble("tbr",0.0).takeIf{it.isFinite() && it in 1.0..1_000_000.0}?.toInt()?:0
            val fps=f.optDouble("fps",0.0).takeIf{it.isFinite() && it in 1.0..1000.0}?:0.0
            GoMediaFormat(id,f.optInt("width").coerceIn(0,16384),height,ext,video,audio.orEmpty(),rate,fps,
                if(exact>0)exact else approximate,exact==0L && approximate>0,audio==null)
        }
        // Source order is yt-dlp's preference order. Only coalesce genuinely identical stream descriptions.
        return result.asReversed().distinctBy{it.id}.distinctBy{
            listOf(it.width,it.height,it.container,it.videoCodec,it.audioCodec,it.bitrateKbps,it.fps,it.bytes,it.estimated,it.separateAudio)
        }.sortedWith(compareByDescending<GoMediaFormat>{it.height}.thenByDescending{it.width}
            .thenBy{it.separateAudio}.thenByDescending{it.bitrateKbps}).take(100)
    }
    fun selector(key:String):String? {
        val p=key.split(':')
        if(p.size!=3 || p[0]!="fmt" || !idPattern.matches(p[2]))return null
        // Quote the validated ID: yt-dlp interprets an unquoted numeric ID as a number (#10403).
        return when(p[1]) {
            "m" -> "b[format_id='"+p[2]+"']"
            "v" -> "bv[format_id='"+p[2]+"']+ba"
            else -> null
        }
    }
    fun codecLabel(raw:String):String=when(raw.substringBefore('.').lowercase(java.util.Locale.ROOT)){
        "av01","av1"->"AV1"
        "avc1","avc3","h264"->"H.264"
        "hvc1","hev1","hevc","h265"->"HEVC"
        "vp09","vp9"->"VP9"
        "vp08","vp8"->"VP8"
        "mp4a"->if(raw.startsWith("mp4a.40."))"AAC" else raw
        "aac"->"AAC"
        "opus"->"Opus"
        "vorbis"->"Vorbis"
        "mp3"->"MP3"
        "flac"->"FLAC"
        else->raw
    }
    fun duration(ms:Long):String {
        if(ms<=0)return ""
        val seconds=ms/1000
        val h=seconds/3600;val m=seconds/60%60;val s=seconds%60
        return if(h>0)"$h:${m.toString().padStart(2,'0')}:${s.toString().padStart(2,'0')}" else "$m:${s.toString().padStart(2,'0')}"
    }
}
