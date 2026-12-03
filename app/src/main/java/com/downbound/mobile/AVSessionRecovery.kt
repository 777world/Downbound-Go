package com.downbound.mobile

/** Only known, exact post identities are eligible for unattended native-session refresh. */
internal object AVSessionRecovery {
    fun identity(source:String,canonical:String):String? {
        val provider=classifyLink(source)?.provider
        val verified=AVShareHandoff.canonical(source,canonical)
        // If a provider supplies a canonical target, a contradictory identity is terminal.
        if(canonical.isNotBlank() && provider in setOf("Facebook","Instagram") && verified.isBlank())return null
        return when(provider) {
            "Facebook" -> (AVFacebookProvider.id(source)?:AVFacebookProvider.id(verified))?.let{"facebook:"+it}
            "Instagram" -> (AVInstagramLink.id(source)?:AVInstagramLink.id(verified))?.let{"instagram:"+it}
            "X" -> AVXProvider.id(source)?.let{"x:"+it}
            else -> null
        }
    }
}
