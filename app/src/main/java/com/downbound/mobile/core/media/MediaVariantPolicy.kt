package com.downbound.mobile.core.media

/** Pure, bounded interpretation of published media hints. */
internal object MediaVariantPolicy {
    fun area(width:Int,height:Int):Long =
        if(width in 1..16384 && height in 1..16384) width.toLong()*height else 0L
    fun durationMs(seconds:Double):Long =
        if(seconds.isFinite() && seconds>0 && seconds<=86400) (seconds*1000).toLong() else 0L
}
