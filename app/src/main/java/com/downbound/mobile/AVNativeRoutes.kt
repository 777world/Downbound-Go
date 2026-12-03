package com.downbound.mobile

import android.content.Context

/** Lightweight on-device online learning; only ranks known public routes, never invents URLs. */
internal object AVNativeRoutes {
    internal data class Observation(val count:Int=0,val score:Float=0.5f)
    internal fun update(prior:Observation,success:Boolean,elapsedMs:Long):Observation {
        val reward=if(success) 1f/(1f+elapsedMs.coerceAtLeast(0)/1500f) else 0f
        return Observation((prior.count+1).coerceAtMost(100000),prior.score*0.75f+reward*0.25f)
    }
    internal fun rank(routes:List<String>,observations:Map<String,Observation>):List<String> {
        return routes.sortedByDescending { route ->
            val o=observations[route] ?: Observation()
            // Keep established default order until there is enough comparative evidence.
            if(o.count<3) 0.5f else o.score
        }
    }
    @Synchronized fun order(context:Context?,provider:String,routes:List<String>):List<String> {
        val prefs=context?.applicationContext?.getSharedPreferences("av_native_route_learning",0) ?: return routes
        return rank(routes,routes.associateWith { route ->
            val key="$provider.$route"
            val age=System.currentTimeMillis()-prefs.getLong("$key.last",0)
            if(age>15*60*1000) Observation() else Observation(prefs.getInt("$key.count",0),prefs.getFloat("$key.score",0.5f))
        })
    }
    @Synchronized fun record(context:Context?,provider:String,route:String,success:Boolean,elapsedMs:Long) {
        val prefs=context?.applicationContext?.getSharedPreferences("av_native_route_learning",0) ?: return
        val key="$provider.$route"
        val now=System.currentTimeMillis()
        val prior=if(now-prefs.getLong("$key.last",0)>15*60*1000) Observation()
            else Observation(prefs.getInt("$key.count",0),prefs.getFloat("$key.score",0.5f))
        val next=update(prior,success,elapsedMs)
        prefs.edit().putInt("$key.count",next.count).putFloat("$key.score",next.score).putLong("$key.last",now).apply()
    }
}