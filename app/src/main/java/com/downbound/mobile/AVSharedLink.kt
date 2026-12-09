package com.downbound.mobile

import java.net.URI

/** Extract a shared HTTPS post link without touching content URIs or opening a browser. */
internal object AVSharedLink {
    private val links = Regex("https://[^\\s<>\"\\u200B]+", RegexOption.IGNORE_CASE)
    fun select(payloads: List<String>): String? {
        payloads.firstNotNullOfOrNull { TorrentInput.findMagnet(it) }?.let { return it }
        val candidates = payloads.asSequence().flatMap { links.findAll(it.take(32768)).map { m ->
            m.value.trimEnd('.', ',', ')', ']', '}', '\'', '!', ';')
        } }.filter { raw ->
            runCatching { val u=URI(raw); u.scheme.equals("https",true) && !u.host.isNullOrBlank() && u.userInfo==null && u.port in listOf(-1,443) }.getOrDefault(false)
        }.distinct().take(64).toList()
        return candidates.firstOrNull { raw ->
            val u=URI(raw)
            when(classifyLink(raw)?.provider) {
                "Instagram" -> AVInstagramLink.isPost(raw)
                "X" -> AVXProvider.id(raw)!=null
                "TikTok" -> AVPostIdentity.tiktokId(raw)!=null ||
                    u.host.lowercase() in setOf("vm.tiktok.com","vt.tiktok.com") ||
                    u.path.orEmpty().startsWith("/t/")
                "YouTube" -> GoOutputOptions.videoKey(raw)!=null
                "Facebook" -> AVFacebookProvider.id(raw)!=null || AVPostIdentity.facebookGroupPost(raw)!=null ||
                    u.host.equals("fb.watch",true) || u.path.orEmpty().startsWith("/share/")
                else -> false
            }
        } ?: candidates.firstOrNull()
    }
}

/** Missing optional public views may fall through; access refusals and throttling may not. */
internal object AVOptionalPublicView {
    fun <T> read(onUnavailable:(Int)->Unit={},load: () -> T): T? = try { load() } catch(e: AVPublicHttpException) {
        if(e.status==404 || e.status==410 || e.status in 500..599){onUnavailable(e.status);null} else throw e
    }
}