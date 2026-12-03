package com.downbound.mobile

import java.util.concurrent.CancellationException

internal object GoRateLimit {
    val presets=listOf(0,256,512,1024,2048,5120,10240)
    fun normalize(kib:Int):Int=if(kib in presets)kib else 0
    fun bytesPerSecond(kib:Int):Long=normalize(kib)*1024L
    fun label(kib:Int):String=when {
        normalize(kib)==0->"Unlimited"
        kib<1024->"$kib KiB/s"
        else->"${kib/1024} MiB/s"
    }
    fun batchSeconds(kib:Int,maxBytes:Long):Long {
        val rate=bytesPerSecond(kib)
        return 120L+if(rate>0)(maxBytes+rate-1)/rate else 0
    }
}
/** No accumulated credit after idle periods. At most one buffer is read ahead. */
internal class GoRatePacer(kib:Int,private val stopped:()->Boolean,
    private val now:()->Long=System::nanoTime,private val sleep:(Long)->Unit={Thread.sleep(it)}) {
    private val rate=GoRateLimit.bytesPerSecond(kib)
    fun consume(bytes:Int) {
        if(rate==0L || bytes<=0)return
        val target=now()+((bytes.toLong()*1_000_000_000L+rate-1)/rate)
        while(true){
            if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
            val remaining=target-now()
            if(remaining<=0)return
            try{sleep(((remaining+999_999L)/1_000_000L).coerceIn(1,100))}
            catch(e:InterruptedException){Thread.currentThread().interrupt();throw CancellationException("Transfer cancelled")}
        }
    }
}
