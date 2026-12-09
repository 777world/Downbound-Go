package com.downbound.mobile

/** A bounded choice among explicitly published equivalent media resources. */
internal object AVCandidateSelection {
    enum class Outcome { VALID, BROKEN, REFUSED }
    fun choose(urls:List<String>, probe:(String)->Outcome):String? {
        var transient:Exception?=null
        for(url in urls.distinct().take(3)) {
            if(Thread.currentThread().isInterrupted)throw InterruptedException("Media probe cancelled")
            val outcome=try { probe(url) } catch(e:Exception) {
                val retryable=AVEnginePolicy.mayFallback(e) && (
                    e is java.net.SocketTimeoutException || e is java.net.ConnectException ||
                    e is java.net.UnknownHostException || e is java.net.NoRouteToHostException ||
                    e is AVPublicHttpException && e.status in 500..599)
                if(!retryable)throw e
                transient=e
                continue
            }
            when(outcome) {
                Outcome.VALID -> return url
                Outcome.REFUSED -> throw AVSourceUnavailable()
                Outcome.BROKEN -> continue
            }
        }
        transient?.let{throw it}
        return null
    }
    fun matches(kind:String,mime:String,bytes:ByteArray,count:Int,format:String?=null):Boolean {
        if(count<8 || count>bytes.size) return false
        fun tag(start:Int,s:String)=count>=start+s.length && String(bytes,start,s.length,Charsets.US_ASCII)==s
        fun b(i:Int)=bytes[i].toInt() and 255
        if(kind=="Video") return if(format=="webm") mime=="video/webm" && b(0)==0x1a && b(1)==0x45 && b(2)==0xdf && b(3)==0xa3
        else mime=="video/mp4" && tag(4,"ftyp")
        if(kind=="Audio")return mime=="audio/mp4" && tag(4,"ftyp")
        if(kind!="Image") return false
        return when(mime) {
            "image/jpeg" -> b(0)==255 && b(1)==216 && b(2)==255
            "image/png" -> b(0)==137 && tag(1,"PNG") && b(4)==13 && b(5)==10 && b(6)==26 && b(7)==10
            "image/webp" -> tag(0,"RIFF") && tag(8,"WEBP")
            "image/gif" -> tag(0,"GIF87a") || tag(0,"GIF89a")
            "image/avif","image/heif","image/heic" -> tag(4,"ftyp")
            else -> false
        }
    }
}
