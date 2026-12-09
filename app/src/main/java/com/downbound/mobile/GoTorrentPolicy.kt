package com.downbound.mobile

internal object GoTorrentPolicy {
    // A quiet swarm is not a failure. Never discard discovery state for inactivity alone.
    fun phase(finished:Boolean,checking:Boolean,rate:Int,peers:Int,stalledMillis:Long):String=when {
        finished -> "Finishing download"
        checking -> "Checking pieces"
        rate>0 -> "Downloading"
        peers==0 && stalledMillis>=90000L -> "No peers yet; retrying"
        peers==0 -> "Finding peers"
        stalledMillis>=90000L -> "Waiting for available pieces; retrying"
        else -> "Waiting for pieces"
    }
    fun shouldRefreshDiscovery(stalledMillis:Long,sinceAnnounceMillis:Long,attempt:Int,rate:Int,checking:Boolean,finished:Boolean):Boolean =
        !checking && !finished && rate<=0 && stalledMillis>=60000L && sinceAnnounceMillis>=discoveryRetryMillis(attempt)
    fun networkChanged(previous:Long?,current:Long?,sinceReconnectMillis:Long):Boolean =
        previous!=null && current!=null && previous!=current && sinceReconnectMillis>=5000L
    fun etaSeconds(total:Long,done:Long,rate:Long):Long? {
        if(total<=0 || done<0 || rate<=0 || done>=total)return null
        val remaining=total-done
        return remaining/rate+if(remaining%rate>0)1 else 0
    }
    fun etaLabel(seconds:Long):String=when {
        seconds<60->seconds.toString()+"s"
        seconds<3600->(seconds/60).toString()+"m"
        seconds<86400->(seconds/3600).toString()+"h "+(seconds%3600/60)+"m"
        else->(seconds/86400).toString()+"d "+(seconds%86400/3600)+"h"
    }
    // Preserve the existing normal budget. Reduce it only for concurrent work or resource pressure.
    fun peerBudget(active:Int,lowRam:Boolean,pressure:Boolean,thermalSevere:Boolean):Int=when {
        thermalSevere || pressure -> 48
        lowRam -> 64
        active>1 -> 100
        else -> 160
    }
    // Bound extra tracker traffic to small, verified public tracker lists.
    fun parallelTrackerTiers(publicTorrent:Boolean,trackerCount:Int):Boolean = publicTorrent && trackerCount in 2..16
    // Large pieces tie up more unfinished blocks; prefer finishing them on public, non-sequential jobs.
    fun preferPartialPieces(publicTorrent:Boolean,sequential:Boolean,pieceBytes:Int):Boolean =
        publicTorrent && !sequential && pieceBytes>=1024*1024
    fun receivedProgress(verified:Long,received:Long,total:Long):Long {
        if(total<=0)return 0L
        return maxOf(verified,received).coerceIn(0L,total)
    }
    fun discoveryRetryMillis(attempt:Int):Long=60000L*(1L shl attempt.coerceIn(0,3))
    fun safeExportName(cleaned:String,original:String):String {
        val ext=original.substringAfterLast('.',"").takeIf{it.length in 1..12 && it.all(Char::isLetterOrDigit)}
        return if(ext!=null && !cleaned.endsWith("."+ext,true))cleaned.take(119-ext.length).trimEnd('.',' ')+"."+ext else cleaned
    }
}
