package com.downbound.mobile

import java.net.URI

/** Exact public post identity; share tokens are opaque and must be resolved by Instagram. */
internal object AVInstagramLink {
    private val post=Regex("^/(?:[A-Za-z0-9_.]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{1,40})/?$")
    private val alias=Regex("^/share/(?:reel/|p/)?[A-Za-z0-9_-]{1,100}/?$")
    private fun uri(raw:String):URI?=runCatching { URI(raw) }.getOrNull()?.takeIf {
        it.scheme.equals("https",true) && it.userInfo==null && it.port in listOf(-1,443) &&
            it.host?.lowercase() in setOf("instagram.com","www.instagram.com","m.instagram.com")
    }
    fun id(raw:String):String? {
        val path=uri(raw)?.path?:return null
        if(alias.matches(path))return null
        return post.matchEntire(path)?.groupValues?.get(2)
    }
    fun isAlias(raw:String):Boolean=uri(raw)?.path?.let(alias::matches)==true
    fun isPost(raw:String)=id(raw)!=null || isAlias(raw)
    fun normalize(raw:String):String {
        val u=uri(raw)?:return raw
        if(isAlias(raw))return raw
        val m=post.matchEntire(u.path.orEmpty())?:return raw
        val type=if(m.groupValues[1]=="reels") "reel" else m.groupValues[1]
        return "https://www.instagram.com/$type/"+m.groupValues[2]+"/"
    }
    fun samePost(first:String,second:String):Boolean=id(first)?.let { it==id(second) }==true
    fun isReel(raw:String):Boolean {
        val u=uri(normalize(raw))?:return false
        return u.path.orEmpty().startsWith("/reel/") && id(raw)!=null
    }
}
