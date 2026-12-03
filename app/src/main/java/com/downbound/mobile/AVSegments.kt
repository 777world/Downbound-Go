package com.downbound.mobile

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

/** Bounded, validator-bound parallel HTTP transfer. No authentication retries. */
internal object AVSegments {
    private val slots=Semaphore(60,true)
    const val MIN_SIZE=8L*1024*1024
    private val hosts=Array(64){Semaphore(16,true)}
    fun adaptiveCount(size:Long, ceiling:Int):Int =
        (size / MIN_SIZE).coerceIn(1,ceiling.coerceIn(1,60).toLong()).toInt()

    data class Part(val first:Long,val last:Long)
    fun plan(size:Long,connections:Int):List<Part> {
        require(size>0 && connections in 1..60)
        val n=minOf(connections.toLong(),size).toInt()
        val q=size/n; val r=size%n
        return (0 until n).map { i ->
            val start=i*q+minOf(i.toLong(),r)
            Part(start,start+q+(if(i<r) 1 else 0)-1)
        }
    }
    fun eligible(size:Long,etag:String?,ranges:String?,encoding:String?,connections:Int)=
        size>=MIN_SIZE && connections>1 && etag!=null && etag.startsWith("\"") && etag.endsWith("\"") &&
        ranges.equals("bytes",true) && (encoding.isNullOrBlank() || encoding.equals("identity",true))

    fun transfer(target:File,size:Long,etag:String,connections:Int,open:()->HttpURLConnection,
                 stopped:()->Boolean,progress:(Long,Long)->Unit) {
        val parts=plan(size,connections.coerceAtMost(16))
        val done=AtomicLong()
        val lastProgress=AtomicLong(System.nanoTime())
        val aborted=java.util.concurrent.atomic.AtomicBoolean(false)
        val inFlight=java.util.concurrent.ConcurrentHashMap.newKeySet<HttpURLConnection>()
        val pool=Executors.newFixedThreadPool(parts.size)
        val completions=java.util.concurrent.ExecutorCompletionService<Unit>(pool)
        val futures=mutableListOf<java.util.concurrent.Future<Unit>>()
        val progressLock=Any()
        // Failed or cancelled parallel requests never write into the next attempt's file.
        val temp=File.createTempFile("av-range-", ".part",target.parentFile)
        fun ensureActive(){
            if(aborted.get() || stopped() || Thread.currentThread().isInterrupted)
                throw java.util.concurrent.CancellationException("Transfer cancelled")
        }
        try {
            ensureActive()
            RandomAccessFile(temp,"rw").use { it.setLength(size) }
            for(p in parts) futures.add(completions.submit(Callable<Unit> {
                ensureActive()
                slots.acquire()
                try {
                    ensureActive()
                    val c=open()
                    inFlight.add(c)
                    val hostSlot=hosts[Math.floorMod(c.url.host.lowercase().hashCode(),hosts.size)]
                    try {
                        hostSlot.acquire()
                        try {
                            ensureActive()
                            c.instanceFollowRedirects=false
                            c.setRequestProperty("Range","bytes="+p.first+"-"+p.last)
                            c.setRequestProperty("If-Range",etag)
                            c.setRequestProperty("Accept-Encoding","identity")
                            val code=c.responseCode
                            if(code!=206)throw AVPublicHttpException(code)
                            check(c.getHeaderField("Content-Range")=="bytes "+p.first+"-"+p.last+"/"+size){"Invalid segment range"}
                            check(c.getHeaderField("ETag")==etag){"Source changed during transfer"}
                            check(c.contentEncoding.isNullOrBlank() || c.contentEncoding.equals("identity",true)){"Encoded segment"}
                            RandomAccessFile(temp,"rw").use { out ->
                                out.seek(p.first)
                                var left=p.last-p.first+1
                                c.inputStream.use { input ->
                                    val buf=ByteArray(128*1024)
                                    while(left>0) {
                                        ensureActive()
                                        val n=input.read(buf,0,minOf(left,buf.size.toLong()).toInt())
                                        if(n<=0)throw IOException("Truncated segment")
                                        out.write(buf,0,n);left-=n
                                        lastProgress.set(System.nanoTime())
                                        synchronized(progressLock){ensureActive();progress(done.addAndGet(n.toLong()),size)}
                                    }
                                    check(input.read()==-1){"Oversized segment"}
                                }
                            }
                        } finally {hostSlot.release()}
                    } finally {inFlight.remove(c);c.disconnect()}
                } finally {slots.release()}
            }))
            var completed=0
            while(completed<parts.size) {
                ensureActive()
                val future=completions.poll(250,java.util.concurrent.TimeUnit.MILLISECONDS)
                if(future!=null){future.get();completed++}
                else if(System.nanoTime()-lastProgress.get()>java.util.concurrent.TimeUnit.SECONDS.toNanos(90))
                    throw java.net.SocketTimeoutException("No segmented transfer progress")
            }
            ensureActive()
            check(done.get()==size && temp.length()==size){"Incomplete segmented transfer"}
            // Both paths are private staging files. A completed result is promoted only once.
            check(!target.exists() || target.delete()){"Cannot replace staging file"}
            check(temp.renameTo(target)){"Cannot finalize segmented transfer"}
        } finally {
            aborted.set(true)
            futures.forEach{it.cancel(true)}
            pool.shutdownNow()
            inFlight.forEach{runCatching{it.disconnect()}}
            val terminated=try{pool.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS)}
                catch(e:InterruptedException){Thread.currentThread().interrupt();false}
            if(terminated)temp.delete()
        }
    }
}
