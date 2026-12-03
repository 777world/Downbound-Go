package com.downbound.mobile

import java.net.InetAddress
import java.net.URI

internal class AVUnsafeUrl:IllegalArgumentException("Unsafe or non-public HTTPS destination.")
/** Structural validation is cheap and safe for the UI; DNS checks run only at IO boundaries.
 * DNS preflight reduces private-address access, but is not a DNS-pinning transport. */
internal object AVNetworkPolicy {
    fun valid(raw:String):Boolean = runCatching {
        if(raw.length !in 8..32768 || raw.any{it.isISOControl() || it.isWhitespace()})return false
        val u=URI(raw)
        u.scheme.equals("https",true) && !u.host.isNullOrBlank() && u.userInfo==null && u.port in listOf(-1,443)
    }.getOrDefault(false)
    fun publicAddress(a:InetAddress):Boolean {
        if(a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress)return false
        val b=a.address.map{it.toInt() and 255}
        if(b.size==4) {
            if(b[0]==0 || b[0]>=224 || b[0]==100 && b[1] in 64..127 || b[0]==198 && b[1] in 18..19)return false
        } else if(b.size==16) {
            if((b[0] and 254)==252 || b[0]==0 && b.take(12).all{it==0})return false
        }
        return true
    }
    fun requirePublic(raw:String) {
        if(!valid(raw))throw AVUnsafeUrl()
        val host=URI(raw).host
        if(host.equals("localhost",true) || host.endsWith(".localhost",true) || host.endsWith(".local",true))throw AVUnsafeUrl()
        val addresses=InetAddress.getAllByName(host)
        if(addresses.isEmpty() || !addresses.all(::publicAddress))throw AVUnsafeUrl()
    }
}
