package com.downbound.mobile

import java.net.URI

/** Exact requested post identity; aliases may only be resolved by the original public page. */
internal object AVPostIdentity {
    fun tiktokId(raw:String):String? {
        if(!AVNetworkPolicy.valid(raw) || classifyLink(raw)?.provider!="TikTok")return null
        val path=runCatching{URI(raw).path}.getOrNull()?:return null
        return Regex("/(?:video|photo)/([0-9]{1,20})(?:/|$)").find(path)?.groupValues?.get(1)
    }
    fun facebookGroupPost(raw:String):String? {
        if(!AVNetworkPolicy.valid(raw) || classifyLink(raw)?.provider!="Facebook")return null
        val path=URI(raw).path.orEmpty()
        val m=Regex("^/groups/([A-Za-z0-9_.-]{1,128})/(?:posts|permalink)/([0-9]{1,20})/?$").matchEntire(path)?:return null
        return m.groupValues[1]+":"+m.groupValues[2]
    }
    fun isTikTokAlias(raw:String):Boolean {
        if(!AVNetworkPolicy.valid(raw) || classifyLink(raw)?.provider!="TikTok")return false
        val u=URI(raw)
        return u.host.lowercase() in setOf("vm.tiktok.com","vt.tiktok.com") ||
            Regex("^/t/[A-Za-z0-9_-]{1,128}/?$").matches(u.path.orEmpty())
    }
    private fun id(raw:String):String?=when(classifyLink(raw)?.provider){
        "Facebook"->facebookGroupPost(raw)?.let{"group:"+it}?:AVFacebookProvider.id(raw)?.let{"video:"+it}
        "X"->AVXProvider.id(raw)
        "Instagram"->AVInstagramLink.id(raw)
        "TikTok"->tiktokId(raw)
        "YouTube"->GoOutputOptions.videoKey(raw)?.substringAfter("v=")
        else->null
    }
    fun requireConsistent(source:String,resolved:String) {
        val expected=id(source)?:return
        if(classifyLink(source)?.provider!=classifyLink(resolved)?.provider || expected!=id(resolved))throw AVSourceUnavailable()
    }
    fun samePage(source:String,canonical:String):Boolean {
        if(!AVNetworkPolicy.valid(source) || !AVNetworkPolicy.valid(canonical))return false
        val provider=classifyLink(source)?.provider
        if(provider!=classifyLink(canonical)?.provider)return false
        val expected=id(source)
        val actual=id(canonical)
        if(expected!=null || actual!=null)return expected!=null && expected==actual
        val a=URI(source);val b=URI(canonical)
        return a.host.equals(b.host,true) && a.path.trimEnd('/')==b.path.trimEnd('/') && a.rawQuery==b.rawQuery
    }
}
