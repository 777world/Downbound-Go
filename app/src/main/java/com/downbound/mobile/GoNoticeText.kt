package com.downbound.mobile
internal object GoNoticeText {
    fun title(title:String,file:String,provider:String):String =
        listOf(title,file,provider,"Download").map{it.trim().replace(Regex("\\s+")," ")}
            .first{it.isNotBlank() && it.any(Char::isLetterOrDigit)}.take(180)
}
