package com.downbound.mobile

import java.net.URI

data class LinkInfo(
    val host: String,
    val provider: String,
    val requiresExtractor: Boolean
)

fun classifyLink(raw: String): LinkInfo? {
    if (TorrentInput.isLink(raw)) return LinkInfo("","Torrent",false)
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null

    val provider = when {
        host == "tiktok.com" || host.endsWith(".tiktok.com") -> "TikTok"
        host == "instagram.com" || host.endsWith(".instagram.com") -> "Instagram"
        host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> "YouTube"
        host == "facebook.com" || host.endsWith(".facebook.com") || host == "fb.watch" -> "Facebook"
        host == "x.com" || host.endsWith(".x.com") || host == "twitter.com" || host.endsWith(".twitter.com") -> "X"
        host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it" -> "Reddit"
        host == "pinterest.com" || host.endsWith(".pinterest.com") || host == "pin.it" -> "Pinterest"
        host == "threads.net" || host.endsWith(".threads.net") -> "Threads"
        host == "snapchat.com" || host.endsWith(".snapchat.com") -> "Snapchat"
        host == "linkedin.com" || host.endsWith(".linkedin.com") -> "LinkedIn"
        host == "quora.com" || host.endsWith(".quora.com") -> "Quora"
        else -> "Direct link"
    }
    return LinkInfo(host, provider, provider != "Direct link")
}
