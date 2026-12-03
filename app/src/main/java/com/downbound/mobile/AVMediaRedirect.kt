package com.downbound.mobile

import java.net.URI

/** Follow ordinary redirects only within the already approved HTTPS origin.
 * DNS and address checks still run before each actual connection. */
internal object AVMediaRedirect {
    fun next(source:String,location:String?):String {
        require(!location.isNullOrBlank()){"Media redirect has no destination."}
        val a=URI(source)
        val b=runCatching{a.resolve(location)}.getOrElse{throw AVUnsafeUrl()}
        if(!AVNetworkPolicy.valid(b.toString()) || !a.host.equals(b.host,true) || b.fragment!=null)
            throw AVUnsafeUrl()
        return b.toString()
    }
}
