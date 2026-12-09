package com.downbound.mobile

import android.content.Context
import android.content.SharedPreferences
import com.downbound.mobile.core.media.MediaRouteProfile
import com.downbound.mobile.core.media.RouteDecision
import java.net.URI

/** Persist only bounded, anonymous route statistics; reset on extractor revision changes. */
internal object AVRouteLearner {
    private fun prefs(c: Context, version:String): SharedPreferences {
        val p=c.applicationContext.getSharedPreferences("av_route_learning_v2",0)
        if(p.getString("version",null)!=version) p.edit().clear().putString("version",version).apply()
        return p
    }
    private fun bucket(provider:String,url:String):String {
        val u=URI(url)
        return MediaRouteProfile.bucket(provider,u.host.orEmpty(),u.path.orEmpty())
    }
    private fun read(p: SharedPreferences, key: String): RouteDecision.Observation =
        RouteDecision.Observation(p.getInt("$key.count",0),
            p.getFloat("$key.score",0.5f),p.getLong("$key.last",0L))

    @Synchronized fun nativeFirst(c:Context,provider:String,url:String,version:String):Boolean {
        if(version!=AVYtdlpUpdates.version(c))return true
        val p=prefs(c,version)
        val k=bucket(provider,url)
        return RouteDecision.nativeFirst(read(p,"$k.native"),read(p,"$k.ytdlp"),System.currentTimeMillis())
    }

    @Synchronized fun record(c:Context,provider:String,url:String,version:String,engine:String,success:Boolean,elapsed:Long) {
        require(engine=="native" || engine=="ytdlp")
        if(version!=AVYtdlpUpdates.version(c))return
        val p=prefs(c,version)
        val key=bucket(provider,url)+"."+engine
        val next=RouteDecision.update(read(p,key),success,elapsed,System.currentTimeMillis())
        p.edit().putInt("$key.count",next.count).putFloat("$key.score",next.score)
            .putLong("$key.last",next.at).apply()
    }
}
