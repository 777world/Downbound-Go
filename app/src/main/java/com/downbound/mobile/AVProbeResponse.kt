package com.downbound.mobile

/** Validate the response framing before trusting a short media prefix. */
internal object AVProbeResponse {
    fun expectedBytes(status:Int,range:String?,encoding:String?,length:Long):Int? {
        if(!encoding.isNullOrBlank() && !encoding.equals("identity",true))return null
        if(status==200) {
            if(!range.isNullOrBlank() || length in 0..7)return null
            return if(length>=0)minOf(length,32).toInt() else 32
        }
        if(status!=206)return null
        val r=GoHttpResume.parseContentRange(range)?:return null
        if(r.start!=0L || r.end !in 7L..31L)return null
        val count=r.end+1
        if(length>=0 && length!=count)return null
        return count.toInt()
    }
}
