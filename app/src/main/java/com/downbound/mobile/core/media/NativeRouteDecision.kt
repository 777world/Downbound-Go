package com.downbound.mobile.core.media

/** Rank observed public routes only. Success is rewarded independently of speed. */
internal object NativeRouteDecision {
    const val HISTORY_MS=24L*60*60*1000
    const val FRESH_MS=15L*60*1000
    data class Observation(val count:Int=0,val score:Float=0.5f,val at:Long=0)
    private fun valid(o:Observation,now:Long):Boolean =
        o.count in 0..100000 && o.score.isFinite() && o.score in 0f..1f &&
            o.at>0 && o.at<=now && now-o.at<=HISTORY_MS
    fun update(prior:Observation,success:Boolean,elapsedMs:Long,now:Long):Observation {
        val base=if(!valid(prior,now))Observation()
            else if(now-prior.at>FRESH_MS)prior.copy(count=prior.count.coerceAtMost(8),
                score=0.5f+(prior.score-0.5f)*0.75f)
            else prior
        val reward=if(success)0.6f+0.4f/(1f+elapsedMs.coerceAtLeast(0)/1500f) else 0f
        return Observation((base.count+1).coerceAtMost(100000),base.score*0.75f+reward*0.25f,now)
    }
    fun rank(routes:List<String>,observations:Map<String,Observation>,now:Long):List<String> =
        routes.distinct().sortedByDescending { route ->
            val o=observations[route]
            if(o==null || !valid(o,now) || o.count<3)0.5f
            else if(now-o.at>FRESH_MS)0.5f+(o.score-0.5f)*0.5f
            else o.score
        }
}
