package com.downbound.mobile

/** Public embed-widget data, not an account API. No credentials or guest authentication. */
internal object AVXSyndication {
    private const val digits="0123456789abcdefghijklmnopqrstuvwxyz"
    // Radix-36 representation of the embed widget's public numeric request parameter.
    fun token(id:String):String {
        require(id.matches(Regex("[0-9]{1,20}")))
        val value=id.toDouble()/1e15*Math.PI
        var whole=kotlin.math.floor(value).toLong()
        var fraction=value-whole
        var delta=Math.ulp(value)/2
        val tail=mutableListOf<Int>()
        while(fraction>=delta && tail.size<32) {
            fraction*=36;delta*=36
            val digit=fraction.toInt()
            tail.add(digit);fraction-=digit
            if((fraction>0.5 || (fraction==0.5 && digit%2==1)) && fraction+delta>1) {
                var i=tail.lastIndex
                while(i>=0 && tail[i]==35) {tail[i]=0;i--}
                if(i<0) whole++ else tail[i]++
                break
            }
        }
        return (whole.toString(36)+tail.joinToString("") { digits[it].toString() }).replace("0","")
    }
    fun url(id:String):String="https://cdn.syndication.twimg.com/tweet-result?id=$id&lang=en&token="+token(id)
}