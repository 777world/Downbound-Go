package com.downbound.mobile.core.media

/** Finite buckets: never retain video IDs, group IDs, query tokens or complete URLs. */
internal object MediaRouteProfile {
    fun bucket(provider: String, host: String, path: String): String {
        val p = path.lowercase(java.util.Locale.ROOT)
        val h = host.lowercase(java.util.Locale.ROOT)
        return when(provider) {
            "Facebook" -> when {
                p.startsWith("/groups/") -> "facebook.group"
                p.startsWith("/reel/") || p.startsWith("/reels/") -> "facebook.reel"
                h == "fb.watch" || p.startsWith("/share/") -> "facebook.share"
                else -> "facebook.video"
            }
            "Instagram" -> when {
                p.startsWith("/reel/") || p.startsWith("/reels/") -> "instagram.reel"
                p.startsWith("/share/") -> "instagram.share"
                else -> "instagram.post"
            }
            "TikTok" -> if(h in setOf("vm.tiktok.com","vt.tiktok.com") || p.startsWith("/t/")) "tiktok.share" else "tiktok.post"
            "X" -> "x.post"
            "YouTube" -> if(p.startsWith("/shorts/")) "youtube.short" else "youtube.video"
            else -> "other"
        }
    }
}
