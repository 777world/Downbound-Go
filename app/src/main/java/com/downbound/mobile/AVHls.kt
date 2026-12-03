package com.downbound.mobile

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Bounded native HLS support for public, unencrypted, muxed MPEG-TS VOD only. */
internal object AVHls {
    data class Variant(val url:String,val bandwidth:Long)
    data class Playlist(val variants:List<Variant>,val segments:List<String>,val durationMs:Long=0,val fingerprint:String="")
    private const val MAX_SEGMENTS=1000
    private const val MAX_SEGMENT_BYTES=32L*1024*1024
    private const val MAX_TOTAL_BYTES=512L*1024*1024

    fun isManifest(url:String):Boolean=runCatching {
        URI(url).path.orEmpty().endsWith(".m3u8",true)
    }.getOrDefault(false)
    private fun sameOrigin(base:String,raw:String):String {
        val a=URI(base)
        val b=a.resolve(raw)
        require(b.scheme=="https" && b.userInfo==null && b.host.equals(a.host,true) &&
            b.port in listOf(-1,443) && a.port in listOf(-1,443) && b.fragment==null) {"Unsupported HLS media origin."}
        return b.toString()
    }
    // Direct public playlists can be re-resolved without persisting an ephemeral cookie session.
    fun canRefreshDirect(source:String,media:String,format:String,referrer:String):Boolean =
        format=="hls-ts" && source==media && referrer.isBlank() && isManifest(source)
    fun parse(text:String,source:String):Playlist {
        require(text.length<=1024*1024) {"HLS playlist too large."}
        val lines=text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        require(lines.firstOrNull()=="#EXTM3U") {"Invalid HLS playlist."}
        if(lines.any { it.startsWith("#EXT-X-KEY:") && !it.substringAfter(':').equals("METHOD=NONE",true) ||
            it.startsWith("#EXT-X-SESSION-KEY:") }) throw AVSourceUnavailable()
        require(lines.none { l -> listOf("#EXT-X-MAP:","#EXT-X-BYTERANGE:","#EXT-X-DISCONTINUITY","#EXT-X-GAP","#EXT-X-PART:","#EXT-X-SKIP:","#EXT-X-DEFINE:","#EXT-X-I-FRAMES-ONLY").any { l.startsWith(it) } }) {"Unsupported HLS stream structure."}
        val variants=mutableListOf<Variant>()
        var bandwidth:Long?=null
        val segments=mutableListOf<String>()
        var durationPending=false
        var durationMs=0L
        for(line in lines) {
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    require(!durationPending && bandwidth==null && segments.isEmpty())
                    // Separate audio groups require a more complete muxer.
                    require(!Regex("(?:^|,)AUDIO=").containsMatchIn(line.substringAfter(':'))) {"Separate HLS audio is not supported yet."}
                    bandwidth=Regex("(?:^|,)BANDWIDTH=(\\d+)(?:,|$)").find(line.substringAfter(':'))?.groupValues?.get(1)?.toLongOrNull() ?: error("Missing HLS bandwidth.")
                    require(bandwidth>0)
                }
                line.startsWith("#EXTINF:") -> {
                    require(!durationPending && bandwidth==null && variants.isEmpty())
                    val duration=line.substringAfter(':').substringBefore(',').toDoubleOrNull()
                    require(duration!=null && duration.isFinite() && duration>0 && duration<=86400.0)
                    durationMs=Math.addExact(durationMs,kotlin.math.round(duration*1000).toLong().coerceAtLeast(1))
                    durationPending=true
                }
                !line.startsWith("#") -> {
                    val url=sameOrigin(source,line)
                    if(bandwidth!=null) { require(variants.size<32){"Too many HLS variants."};variants.add(Variant(url,bandwidth));bandwidth=null }
                    else {
                        require(durationPending && variants.isEmpty()) {"Invalid HLS segment."}
                        // The segment URI need not have a file extension. Container validation uses bytes.
                        segments.add(url);durationPending=false
                        require(segments.size<=MAX_SEGMENTS) {"HLS playlist exceeds the segment limit."}
                    }
                }
            }
        }
        require(!durationPending && bandwidth==null)
        if(variants.isNotEmpty()) {
            require(variants.size<=32 && segments.isEmpty() && "#EXT-X-ENDLIST" !in lines)
        } else {
            require(segments.isNotEmpty() && lines.count{it=="#EXT-X-ENDLIST"}==1) {"Live or incomplete HLS playlist is not supported."}
        }
        return Playlist(variants,segments,durationMs,GoHttpResume.resourceKey(source+"\n"+text))
    }
    private fun <T> request(url:String,session:AVPublicSession,referer:String?,cached:GoHlsCheckpoint.Record?=null,read:(HttpURLConnection)->T):T {
        var current=url
        val deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(19)
        repeat(4) {
            if(Thread.currentThread().isInterrupted)throw java.util.concurrent.CancellationException()
            val left=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime()).toInt()
            if(left<=0)throw java.net.SocketTimeoutException("HLS request timed out.")
            val c=AVNetworkPolicy.openConnection(current)
            try {
                c.instanceFollowRedirects=false
                c.connectTimeout=minOf(7000,left);c.readTimeout=minOf(12000,left)
                session.prepare(c,referer)
                c.useCaches=false
                val conditional=cached!=null && GoHlsCheckpoint.canRevalidate(cached,current)
                if(conditional)c.setRequestProperty("If-None-Match",cached!!.etag)
                val status=c.responseCode
                session.receive(c)
                if(status in setOf(301,302,303,307,308)) {
                    current=AVMediaRedirect.next(current,c.getHeaderField("Location"))
                    return@repeat
                }
                if(status==304 && conditional)return read(c)
                if(status!=200)throw AVPublicHttpException(status)
                require(c.contentEncoding.isNullOrBlank() || c.contentEncoding.equals("identity",true)) {"Unexpected stream encoding."}
                return read(c)
            } finally {c.disconnect()}
        }
        error("Too many HLS redirects.")
    }
    internal fun transportPrefix(bytes:ByteArray,count:Int):Boolean =
        count>=376 && count<=bytes.size && (bytes[0].toInt() and 255)==0x47 && (bytes[188].toInt() and 255)==0x47

    private fun verifyFirstSegment(url:String,session:AVPublicSession,referer:String?) {
        request(url,session,referer) { c ->
            val bytes=ByteArray(376)
            var count=0
            c.inputStream.use { input ->
                while(count<bytes.size) {
                    val n=input.read(bytes,count,bytes.size-count)
                    if(n<=0)break
                    count+=n
                }
            }
            require(transportPrefix(bytes,count)){"Only MPEG-TS HLS segments are currently supported."}
        }
    }
    private fun playlist(url:String,session:AVPublicSession,referer:String?):Playlist {
        fun load(u:String)=request(u,session,referer) { c ->
            val out=java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf=ByteArray(8192)
                while(true) {val n=input.read(buf);if(n<0)break;require(out.size()+n<=1024*1024);out.write(buf,0,n)}
            }
            parse(out.toString("UTF-8"),c.url.toString())
        }
        val first=load(url)
        if(first.variants.isEmpty())return first
        val selected=first.variants.maxBy { it.bandwidth }
        val second=load(selected.url)
        require(second.variants.isEmpty()) {"Nested HLS master is not supported."}
        return second
    }
    fun inspect(url:String,session:AVPublicSession=AVPublicSession.create(),referer:String?=null):AVMedia {
        val manifest=playlist(url,session,referer)
        require(manifest.segments.isNotEmpty())
        verifyFirstSegment(manifest.segments.first(),session,referer)
        return AVMedia("HLS video",url,"Video",false,format="hls-ts",sessionId=session.id,referrer=referer,durationMs=manifest.durationMs)
    }
    fun download(url:String,stage:File,session:AVPublicSession,referer:String?,connections:Int,stopped:()->Boolean,progress:(Long,Long)->Unit,rateLimit:Int=0):File {
        val manifest=playlist(url,session,referer)
        val segments=manifest.segments
        val attempt=File(stage,"hls-"+UUID.randomUUID()).apply {check(mkdir()){"Could not prepare HLS staging."}}
        // Unique output directories prevent a stopped generation from writing into the next one.
        val previous=GoHlsCheckpoint.collect(stage,attempt,manifest.fingerprint,segments.size)
        File(attempt,"manifest.key").writeText(manifest.fingerprint)
        val limited=GoRateLimit.bytesPerSecond(rateLimit)>0
        val pool=Executors.newFixedThreadPool(if(limited)1 else minOf(4,connections.coerceAtLeast(1),segments.size))
        val pacer=GoRatePacer(rateLimit,stopped)
        val bytes=java.util.concurrent.atomic.AtomicLong()
        val reused=java.util.concurrent.atomic.AtomicLong()
        val parts=segments.indices.map { File(attempt,"segment-"+it+".part") }
        try {
            for(batch in segments.indices.chunked(if(limited)1 else 8)) {
                val futures=batch.map { index -> pool.submit(Callable {
                    if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                    val saved=previous[index]
                    val record=saved?.record
                    fun transfer(c:HttpURLConnection){
                        var nbytes=0L
                        c.inputStream.use { input -> java.io.FileOutputStream(parts[index]).use { fileOut ->
                            val out=java.io.BufferedOutputStream(fileOut)
                            val buf=ByteArray(64*1024)
                            while(true) {
                                if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                                val n=input.read(buf);if(n<0)break
                                nbytes+=n
                                require(nbytes<=MAX_SEGMENT_BYTES && bytes.addAndGet(n.toLong())<=MAX_TOTAL_BYTES) {"HLS size limit exceeded."}
                                pacer.consume(n)
                                out.write(buf,0,n)
                            }
                            out.flush()
                            fileOut.fd.sync()
                        } }
                        val length=c.getHeaderField("Content-Length")?.toLongOrNull()
                        if(length!=null && nbytes!=length)throw java.io.EOFException("Incomplete HLS segment.")
                        require(nbytes>=188 && nbytes%188==0L) {"Incomplete MPEG-TS segment."}
                        val digest=java.security.MessageDigest.getInstance("SHA-256")
                        parts[index].inputStream().buffered().use { input ->
                            val packet=ByteArray(188)
                            while(true) {
                                if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                                var n=0
                                while(n<188) {val read=input.read(packet,n,188-n);if(read<0)break;n+=read}
                                if(n==0)break
                                require(n==188 && (packet[0].toInt() and 255)==0x47) {"Invalid MPEG-TS packet."}
                                digest.update(packet)
                            }
                        }
                        val validator=GoHttpResume.validator(c.getHeaderField("ETag"),null)
                        if(validator!=null && length==nbytes && !stopped() && !Thread.currentThread().isInterrupted) {
                            GoHlsCheckpoint.write(attempt,index,GoHlsCheckpoint.Record(
                                GoHttpResume.resourceKey(c.url.toString()),validator.value,nbytes,GoHlsCheckpoint.hex(digest.digest())))
                        }
                    }
                    val completed=request(segments[index],session,referer,record) { c->
                        if(c.responseCode==304) {
                            if(record!=null && GoHlsCheckpoint.unchanged(record,c.url.toString(),304,c.getHeaderField("ETag")) &&
                                GoHlsCheckpoint.copyVerified(GoHlsCheckpoint.data(requireNotNull(saved).directory,index),parts[index],record,stopped)) {
                                require(bytes.addAndGet(record.bytes)<=MAX_TOTAL_BYTES){"HLS size limit exceeded."}
                                GoHlsCheckpoint.write(attempt,index,record)
                                reused.addAndGet(record.bytes)
                                true
                            } else false
                        } else {transfer(c);true}
                    }
                    if(!completed)request(segments[index],session,referer){transfer(it)}
                    // A new validated segment is now complete. Never delete an earlier seal mid-copy.
                    if(saved!=null && GoHlsCheckpoint.read(attempt,index)!=null)GoHlsCheckpoint.discard(saved,index)
                    true
                }) }
                val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(GoRateLimit.batchSeconds(rateLimit,MAX_SEGMENT_BYTES))
                // Worker thread owns all progress callbacks, never concurrent segment workers.
                val pending=futures.toMutableList()
                while(pending.isNotEmpty()){
                    if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                    if(System.nanoTime()>=deadline)throw java.net.SocketTimeoutException("HLS download timed out.")
                    val iter=pending.iterator()
                    while(iter.hasNext()){
                        val f=iter.next()
                        if(f.isDone){f.get();iter.remove()}
                    }
                    progress(bytes.get(),-1)
                    if(pending.isNotEmpty())Thread.sleep(250)
                }
            }
            check(!stopped())
            if(reused.get()>0)android.util.Log.i("AVTransfer","Validated HLS retained bytes="+reused.get())
            previous.values.map{it.directory}.distinct().forEach{it.deleteRecursively()}
            val output=File(attempt,"video.ts")
            output.outputStream().buffered().use { out ->
                val buffer=ByteArray(256*1024)
                for(part in parts) {
                    part.inputStream().use { input->
                        while(true){
                            if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                            val n=input.read(buffer);if(n<0)break
                            out.write(buffer,0,n)
                        }
                    }
                }
            }
            require(output.length()==bytes.get() && output.length()>0) {"Incomplete HLS output."}
            return output
        } finally {
            pool.shutdownNow()
            try {pool.awaitTermination(20,TimeUnit.SECONDS)}
            catch(e:InterruptedException){Thread.currentThread().interrupt()}
        }
    }
}
