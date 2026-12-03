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
                AVFacebookProvider.id(source)?.let{it==AVFacebookProvider.id(resolved)}==true) resolved else ""
            else -> ""
        }
    }
    fun extractorInput(original:String,prior:AVAnalysis?):String {
        if(prior==null || prior.engine!="AV Engine" || prior.source!=original)return original
        return canonical(original,prior.canonicalSource).ifBlank{original}
    }
}
