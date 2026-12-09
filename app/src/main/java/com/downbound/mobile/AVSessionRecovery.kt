package com.downbound.mobile

/** Only known, exact post identities are eligible for unattended native-session refresh. */
internal object AVSessionRecovery {
    fun identity(source:String,canonical:String):String? {
        val provider=classifyLink(source)?.provider
        val verified=AVShareHandoff.canonical(source,canonical)
        // If a provider supplies a canonical target, a contradictory identity is terminal.
        if(canonical.isNotBlank() && provider in setOf("Facebook","Instagram","TikTok","X","YouTube") && verified.isBlank())return null
        return when(provider) {
            "Facebook" -> AVPostIdentity.facebookGroupPost(source)?.let{"facebook-group:"+it}
                ?: (AVFacebookProvider.id(source)?:AVFacebookProvider.id(verified))?.let{"facebook:"+it}
            "Instagram" -> (AVInstagramLink.id(source)?:AVInstagramLink.id(verified))?.let{"instagram:"+it}
            "X" -> AVXProvider.id(source)?.let{"x:"+it}
            "TikTok" -> (AVPostIdentity.tiktokId(source)?:AVPostIdentity.tiktokId(verified))?.let{"tiktok:"+it}
            "YouTube" -> GoOutputOptions.videoKey(source)?.substringAfter("v=")?.let{"youtube:"+it}
            else -> null
        }
    }

    /** A YouTube refresh must preserve the selected media topology and quality. */
    fun youtubeCompatible(previousQuality:Int,previousDuration:Long,previousFormat:String,
                          previousPair:Boolean,audioOnly:Boolean,item:AVMedia):Boolean =
        !item.extractor && item.kind=="Video" && previousFormat=="mp4" && item.format=="mp4" &&
            previousDuration>0 && item.durationMs>0 &&
            GoMediaIntegrity.durationMatches(previousDuration,item.durationMs) &&
            (audioOnly || previousQuality>0 && previousQuality==item.quality) &&
            previousPair==(item.audioUrl!=null) && !item.sessionId.isNullOrBlank() &&
            AVYouTubeProvider.validStreamUrl(item.url) &&
            (item.audioUrl==null || item.audioUrl!=item.url && AVYouTubeProvider.validStreamUrl(item.audioUrl))
}
