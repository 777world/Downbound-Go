package com.downbound.mobile

import java.net.URI
import org.jsoup.nodes.Document

/** Distinguish actual access gates from empty public documents. No cookie import or login automation. */
internal object AVPublicAccess {
    fun isLoginDestination(url:String):Boolean {
        val u=runCatching { URI(url) }.getOrNull() ?: return false
        val path=u.path.orEmpty().trimEnd('/').lowercase()
        val h=u.host?.lowercase().orEmpty()
        return when {
            h=="instagram.com" || h.endsWith(".instagram.com") ->
                path=="/accounts/login" || path.startsWith("/challenge/") || path=="/challenge"
            h=="facebook.com" || h.endsWith(".facebook.com") ->
                path=="/login" || path=="/login.php" || path=="/checkpoint" || path.startsWith("/checkpoint/")
            h=="x.com" || h=="twitter.com" || h=="www.x.com" || h=="www.twitter.com" ->
                path=="/login" || path=="/i/flow/login"
            h=="accounts.google.com" -> true
            h=="youtube.com" || h.endsWith(".youtube.com") -> path=="/signin" || path=="/login"
            else -> false
        }
    }
    fun facebookAlias(url:String):Boolean {
        val u=runCatching { URI(url) }.getOrNull() ?: return false
        return classifyLink(url)?.provider=="Facebook" &&
            (u.host.equals("fb.watch",true) || u.path.orEmpty().startsWith("/share/"))
    }
    fun canonicalFacebookAlias(doc:Document,url:String):String? {
        if(!facebookAlias(url)) return null
        val aliases=listOfNotNull(doc.selectFirst("link[rel=canonical]")?.absUrl("href"),
            doc.selectFirst("meta[property=og:url]")?.absUrl("content"))
            .filter { it.isNotBlank() }.distinct()
        val ids=aliases.mapNotNull { AVFacebookProvider.id(it) }.distinct()
        if(ids.size!=1) return null
        return aliases.firstOrNull { AVEngine.valid(it) && AVFacebookProvider.id(it)==ids.first() &&
            runCatching { URI(it).port in listOf(-1,443) }.getOrDefault(false) }
    }
    fun facebookAliasLogin(doc:Document,url:String):Boolean =
        facebookAlias(url) && canonicalFacebookAlias(doc,url)==null &&
            doc.selectFirst("form#login_form input[type=password]")!=null
}