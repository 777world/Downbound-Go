package com.downbound.mobile

/** Only use a verified same-provider public permalink returned by the native resolver. */
internal object AVShareHandoff {
    fun canonical(source:String, resolved:String):String {
        if(!AVEngine.valid(resolved))return ""
        val s=classifyLink(source)?.provider
        if(s!=classifyLink(resolved)?.provider)return ""
        return when(s) {
            "Instagram" -> if(AVInstagramLink.isAlias(source) && AVInstagramLink.id(resolved)!=null ||
                AVInstagramLink.samePost(source,resolved)) AVInstagramLink.normalize(resolved) else ""
            "Facebook" -> if(AVPublicAccess.facebookAlias(source) && AVFacebookProvider.id(resolved)!=null ||
                AVFacebookProvider.id(source)?.let{it==AVFacebookProvider.id(resolved)}==true ||
                AVPostIdentity.facebookGroupPost(source)?.let{it==AVPostIdentity.facebookGroupPost(resolved)}==true) resolved else ""
            "TikTok" -> if(AVPostIdentity.tiktokId(resolved)!=null &&
                (AVPostIdentity.isTikTokAlias(source) || AVPostIdentity.tiktokId(source)==AVPostIdentity.tiktokId(resolved))) resolved else ""
            "X" -> if(AVXProvider.id(source)?.let{it==AVXProvider.id(resolved)}==true)resolved else ""
            "YouTube" -> GoOutputOptions.videoKey(source)?.takeIf{it==GoOutputOptions.videoKey(resolved)}?:""
            else -> ""
        }
    }
    fun extractorInput(original:String,prior:AVAnalysis?):String {
        if(prior==null || prior.engine!="AV Engine" || prior.source!=original)return original
        return canonical(original,prior.canonicalSource).ifBlank{original}
    }
}
