package com.downbound.mobile

import android.content.Context
import android.os.SystemClock
import kotlin.math.max

/** Small local online learner: exponential estimates of success and latency, with periodic re-probing. */
object AVRouteLearner {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("av_route_learning",0)
    @Synchronized
    fun nativeFirst(c: Context, provider: String): Boolean {
        val p=prefs(c)
        val n=p.getInt("$provider.native.count",0)
        val last=p.getLong("$provider.native.last",0)
        if(n<2 || System.currentTimeMillis()-last>15*60*1000) return true
        val native=p.getFloat("$provider.native.score",0.5f)
        val fallback=p.getFloat("$provider.ytdlp.score",0.5f)
        return native>=fallback
    }
    @Synchronized
    fun record(c:Context,provider:String,engine:String,success:Boolean,elapsed:Long) {
        val p=prefs(c)
        val key="$provider.$engine"
        val count=p.getInt("$key.count",0)
        val reward=if(success) (1f/(1f+elapsed.coerceAtLeast(0)/4000f)) else 0f
        val prior=p.getFloat("$key.score",0.5f)
        p.edit().putInt("$key.count",max(0,count+1)).putFloat("$key.score",prior*0.65f+reward*0.35f)
            .putLong("$key.last",System.currentTimeMillis()).apply()
    }
}
