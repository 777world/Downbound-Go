package com.downbound.mobile

import org.json.JSONObject
import java.util.Locale

/** Payload rates and connected counts from one native status snapshot. Unknown scrape counts remain null. */
data class GoTorrentStats(
    val phase:String,val downBps:Long,val upBps:Long,val peers:Int,val seeds:Int,
    val knownPeers:Int,val knownSeeds:Int,val candidates:Int,
    val swarmSeeds:Int?,val swarmLeechers:Int?,val eta:Long?,
    val dhtNodes:Long?=null,val incoming:Boolean?=null,val receivedBytes:Long?=null
) {
    fun encode()=JSONObject().put("phase",phase).put("downBps",downBps).put("upBps",upBps)
        .put("peers",peers).put("seeds",seeds).put("knownPeers",knownPeers).put("knownSeeds",knownSeeds)
        .put("candidates",candidates).put("swarmSeeds",swarmSeeds).put("swarmLeechers",swarmLeechers).put("eta",eta)
        .put("dhtNodes",dhtNodes).put("incoming",incoming).put("receivedBytes",receivedBytes)
    companion object {
        fun decode(j:JSONObject?):GoTorrentStats?=j?.let {
            runCatching {
                GoTorrentStats(it.getString("phase"),it.getLong("downBps").coerceAtLeast(0),
                    it.getLong("upBps").coerceAtLeast(0),it.getInt("peers").coerceAtLeast(0),
                    it.getInt("seeds").coerceAtLeast(0),it.optInt("knownPeers",0).coerceAtLeast(0),
                    it.optInt("knownSeeds",0).coerceAtLeast(0),it.optInt("candidates",0).coerceAtLeast(0),
                    it.optInt("swarmSeeds",-1).takeIf{n->n>=0},it.optInt("swarmLeechers",-1).takeIf{n->n>=0},
                    it.optLong("eta",-1).takeIf{n->n>=0},it.optLong("dhtNodes",-1).takeIf{n->n>=0},
                    if(it.has("incoming") && !it.isNull("incoming"))it.getBoolean("incoming") else null,
                    it.optLong("receivedBytes",-1).takeIf{n->n>=0})
            }.getOrNull()
        }
        fun rate(bytes:Long):String=when {
            bytes>=1024*1024->String.format(Locale.ROOT,"%.2f MiB/s",bytes/1048576.0)
            bytes>=1024->String.format(Locale.ROOT,"%.1f KiB/s",bytes/1024.0)
            else->bytes.coerceAtLeast(0).toString()+" B/s"
        }
        fun percent(done:Long,total:Long):String {
            if(total<=0 || done<=0)return "0%"
            if(done>=total)return "100%"
            val ratio=100.0*done/total
            return if(ratio<0.1)"<0.1%" else if(ratio<1)String.format(Locale.ROOT,"%.1f%%",ratio) else ratio.toInt().toString()+"%"
        }
    }
}

/** Display-only ETA smoothing; never changes native payload rate or the user's limit. */
internal class GoTorrentEta {
    private var average=0.0
    private var last=0L
    fun update(rate:Long,now:Long,total:Long,done:Long):Long? {
        if(rate<=0 || done>=total){reset();return null}
        val dt=(now-last).coerceIn(1L,30000L)
        average=if(last==0L)rate.toDouble() else average+(rate-average)*dt/(8000.0+dt)
        last=now
        return GoTorrentPolicy.etaSeconds(total,done,average.toLong().coerceAtLeast(1))
    }
    fun reset(){last=0;average=0.0}
}
