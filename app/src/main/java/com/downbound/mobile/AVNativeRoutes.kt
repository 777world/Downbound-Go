package com.downbound.mobile

import android.content.Context
import com.downbound.mobile.core.media.MediaRouteProfile
import com.downbound.mobile.core.media.NativeRouteDecision
import java.net.URI

/** Store only anonymous, bounded route statistics. Never store post IDs, URLs or cookies. */
internal object AVNativeRoutes {
    private fun profile(provider:String,url:String):String {
        val u=URI(url)
        return MediaRouteProfile.bucket(provider,u.host.orEmpty(),u.path.orEmpty())
    }
    private fun read(p:android.content.SharedPreferences,key:String)=NativeRouteDecision.Observation(
        p.getInt("$key.count",0),p.getFloat("$key.score",0.5f),p.getLong("$key.last",0))
    private fun prefs(context:Context?)=context?.applicationContext?.getSharedPreferences("av_native_route_learning_v2",0)

    @Synchronized fun order(context:Context?,provider:String,url:String,routes:List<String>):List<String> {
        val p=prefs(context)?:return routes
        val prefix=profile(provider,url)
        return NativeRouteDecision.rank(routes,routes.associateWith{read(p,"$prefix.$it")},System.currentTimeMillis())
    }

    @Synchronized fun record(context:Context?,provider:String,url:String,route:String,success:Boolean,elapsedMs:Long) {
        val p=prefs(context)?:return
        val key=profile(provider,url)+"."+route
        val next=NativeRouteDecision.update(read(p,key),success,elapsedMs,System.currentTimeMillis())
        p.edit().putInt("$key.count",next.count).putFloat("$key.score",next.score).putLong("$key.last",next.at).apply()
    }
}
