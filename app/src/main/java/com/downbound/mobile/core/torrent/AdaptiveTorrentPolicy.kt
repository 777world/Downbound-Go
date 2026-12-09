package com.downbound.mobile.core.torrent

/**
 * Bounded online learning from local payload observations.
 * Only a native overhead warning can authorize a higher cap. Compare smoothed
 * rates before/after a trial; roll back a clearly worse trial once warnings stop.
 * Manual limits, metered networks and resource pressure always take precedence.
 */
internal class AdaptiveTorrentPolicy(private val baseKib: Int = 256) {
    private data class Trial(val previous: Int,val baseline: Double,val started: Long,var samples: Int=0)
    private var cap = baseKib
    private var average = 0.0
    private var observations = 0
    private var trial: Trial? = null
    private var nextIncrease = 0L
    private var lastDiscovery: Long? = null
    private var slowIntervals = 0

    fun uploadLimit(now: Long, auto: Boolean, unmetered: Boolean, constrained: Boolean,
                    overheadWarnings: Int, payloadBps: Int): Int {
        if (!auto || !unmetered || constrained) {
            cap = baseKib
            average = 0.0
            observations = 0
            trial = null
            nextIncrease = now + 30_000L
            return cap
        }
        val rate = payloadBps.coerceAtLeast(0).toDouble()
        average = if(observations==0) rate else 0.5*rate+0.5*average
        observations = (observations+1).coerceAtMost(3)
        trial?.let { t ->
            t.samples++
            if(t.samples<3 || now-t.started<45_000L)return cap
            if(overheadWarnings<=0 && t.baseline>=256*1024 && average<t.baseline*0.75){
                cap=t.previous
                nextIncrease=now+120_000L
                average=0.0
                observations=0
            }
            trial=null
            return cap
        }
        if (overheadWarnings > 0 && cap in 1 until MAX_KIB && now>=nextIncrease && observations>=2) {
            trial=Trial(cap,average,now)
            cap=(cap*2).coerceAtMost(MAX_KIB)
            average=0.0
            observations=0
            nextIncrease=now+45_000L
        }
        return cap
    }

    /** Respect tracker intervals; never restart a productive native session for low speed alone. */
    fun discoveryDue(now: Long, public: Boolean, checking: Boolean, finished: Boolean,
                     rateBps: Int, connected: Int): Boolean {
        // Zero peers already has its own exponential discovery backoff.
        if (!public || checking || finished || rateBps >= 256 * 1024 || connected !in 1..7) {
            slowIntervals = 0
            return false
        }
        slowIntervals = (slowIntervals + 1).coerceAtMost(4)
        if (slowIntervals < 4 || (lastDiscovery != null && now - lastDiscovery!! < 300_000L)) return false
        lastDiscovery = now
        slowIntervals = 0
        return true
    }

    companion object {
        const val MAX_KIB = 1024
    }
}
